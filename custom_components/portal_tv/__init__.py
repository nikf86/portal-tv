"""The Portal TV integration.

Drives a Facebook Portal TV over ADB: answer a call, hang up, call a contact,
add someone to a call. Nothing here touches the television.
"""

from __future__ import annotations

import logging
import os
from dataclasses import dataclass, field
from datetime import timedelta

import voluptuous as vol
from homeassistant.config_entries import ConfigEntry
from homeassistant.const import Platform
from homeassistant.core import (
    HomeAssistant,
    ServiceCall,
    ServiceResponse,
    SupportsResponse,
)
from homeassistant.exceptions import ConfigEntryNotReady, HomeAssistantError
from homeassistant.helpers import config_validation as cv
from homeassistant.helpers import device_registry as dr
from homeassistant.helpers.dispatcher import async_dispatcher_send
from homeassistant.helpers.typing import ConfigType
from homeassistant.helpers.update_coordinator import DataUpdateCoordinator
from homeassistant.util import dt as dt_util
from homeassistant.util import slugify

from .activity import ActivityLog
from .adb_client import PortalTVClient, PortalTVConnectionError
from .const import (
    ATTR_KEY,
    ATTR_NAME,
    ATTR_NICKNAME,
    CONF_ADBKEY,
    CONF_CONTACTS,
    CONF_DELAYS,
    CONF_HOST,
    CONF_PORT,
    CONF_SCAN_INTERVAL,
    CONTACT_NAME,
    CONTACT_NICKNAME,
    DEFAULT_PORT,
    DEFAULT_SCAN_INTERVAL,
    DOMAIN,
    REMOTE_KEYS,
    SERVICE_ADD_TO_CALL,
    SERVICE_ANSWER_CALL,
    SERVICE_CALL_CONTACT,
    SERVICE_DIAGNOSTICS,
    SERVICE_END_CALL,
    SERVICE_PRESS_KEY,
    SERVICE_RECONNECT,
    SERVICE_REMOVE_CONTACT,
    SERVICE_RESTART_CONTACTS,
    SERVICE_SAVE_CONTACT,
    SERVICE_SCREENSHOT,
    SIGNAL_CONTACTS_CHANGED,
    STATE_UNKNOWN,
    resolved_delays,
)
from .portal import PortalTV, sanitise

_LOGGER = logging.getLogger(__name__)

CONFIG_SCHEMA = cv.config_entry_only_config_schema(DOMAIN)

PLATFORMS: list[Platform] = [
    Platform.BUTTON,
    Platform.SENSOR,
    Platform.SWITCH,
    Platform.TEXT,
]

_NAME_SCHEMA = vol.Schema({vol.Required(ATTR_NAME): cv.string})
_SAVE_SCHEMA = vol.Schema(
    {
        vol.Required(ATTR_NAME): cv.string,
        vol.Optional(ATTR_NICKNAME, default=""): cv.string,
    }
)
_KEY_SCHEMA = vol.Schema(
    {vol.Required(ATTR_KEY): vol.In([k for k, _, _, _ in REMOTE_KEYS])}
)


@dataclass
class PortalTVData:
    """Everything one configured Portal needs at runtime."""

    client: PortalTVClient
    portal: PortalTV
    coordinator: DataUpdateCoordinator
    entry: ConfigEntry
    activity: ActivityLog
    # the Portal TV device; the Contacts and Remote devices hang off it
    main_device_id: str = ""
    # whatever is currently typed into the two Configuration text boxes
    pending_name: str = ""
    pending_nickname: str = ""
    # the text entities themselves, so Save contact can clear them
    name_inputs: list = field(default_factory=list)
    connection_key: tuple = field(default_factory=tuple)


def _connection_key(entry: ConfigEntry) -> tuple:
    opts = {**entry.data, **entry.options}
    return (
        opts.get(CONF_HOST),
        opts.get(CONF_PORT, DEFAULT_PORT),
        opts.get(CONF_ADBKEY),
        opts.get(CONF_SCAN_INTERVAL, DEFAULT_SCAN_INTERVAL),
    )


def get_contacts(entry: ConfigEntry) -> list[dict[str, str]]:
    """Saved contacts, sorted by the label shown on their buttons.

    A contact is {"name": <Facebook name>, "nickname": <optional short name>}.
    Entries saved by an older version were plain strings; they are read here as
    a contact with no nickname, so nothing is lost on upgrade.
    """
    raw = entry.options.get(CONF_CONTACTS, [])
    contacts: list[dict[str, str]] = []
    for item in raw:
        if isinstance(item, str):
            contacts.append({CONTACT_NAME: item, CONTACT_NICKNAME: ""})
        elif isinstance(item, dict) and item.get(CONTACT_NAME):
            contacts.append(
                {
                    CONTACT_NAME: item[CONTACT_NAME],
                    CONTACT_NICKNAME: item.get(CONTACT_NICKNAME, "") or "",
                }
            )
    return sorted(contacts, key=lambda c: contact_label(c).casefold())


def contact_label(contact: dict[str, str]) -> str:
    """What the buttons are called: the nickname if there is one."""
    return contact.get(CONTACT_NICKNAME) or contact[CONTACT_NAME]


async def async_save_contact(
    hass: HomeAssistant, entry: ConfigEntry, name: str, nickname: str = ""
) -> bool:
    """Save a contact so it gets its own Call and Add buttons.

    Returns True if this created a new contact, False if it updated one.
    """
    contacts = get_contacts(entry)
    target = slugify(name)
    updated = False
    for contact in contacts:
        if slugify(contact[CONTACT_NAME]) == target:
            contact[CONTACT_NICKNAME] = nickname
            updated = True
            break
    if not updated:
        contacts.append({CONTACT_NAME: name, CONTACT_NICKNAME: nickname})

    hass.config_entries.async_update_entry(
        entry, options={**entry.options, CONF_CONTACTS: contacts}
    )
    _LOGGER.info(
        "%s contact '%s'%s",
        "Updated" if updated else "Saved",
        name,
        f" (nickname '{nickname}')" if nickname else "",
    )
    return not updated


async def async_remove_contact(
    hass: HomeAssistant, entry: ConfigEntry, name: str
) -> bool:
    """Forget a contact and remove its buttons. Matches name OR nickname."""
    contacts = get_contacts(entry)
    target = slugify(name)
    remaining = [
        c
        for c in contacts
        if slugify(c[CONTACT_NAME]) != target
        and slugify(contact_label(c)) != target
    ]
    if len(remaining) == len(contacts):
        return False
    hass.config_entries.async_update_entry(
        entry, options={**entry.options, CONF_CONTACTS: remaining}
    )
    _LOGGER.info("Removed contact '%s'", name)
    return True


async def async_take_screenshot(hass: HomeAssistant, data: PortalTVData) -> str:
    """Save what the Portal shows to Media → portal_tv, and say where."""
    image = await data.portal.screenshot()
    media = hass.config.media_dirs.get("local") or hass.config.path("media")
    folder = os.path.join(media, DOMAIN)
    name = f"portal_tv_{dt_util.now().strftime('%Y%m%d_%H%M%S')}.png"
    path = os.path.join(folder, name)

    def _write() -> None:
        os.makedirs(folder, exist_ok=True)
        with open(path, "wb") as handle:
            handle.write(image)

    await hass.async_add_executor_job(_write)
    await hass.services.async_call(
        "persistent_notification",
        "create",
        {
            "notification_id": "portal_tv_screenshot",
            "title": "Portal TV screenshot",
            "message": f"Saved as **{name}** in **Media → My media → {DOMAIN}**.",
        },
        blocking=False,
    )
    return path


async def async_setup(hass: HomeAssistant, config: ConfigType) -> bool:
    """Register the services once; they act on whichever Portal is set up."""
    _async_register_services(hass)
    return True


async def async_setup_entry(hass: HomeAssistant, entry: ConfigEntry) -> bool:
    """Set up one Portal TV from a config entry."""
    opts = {**entry.data, **entry.options}
    client = PortalTVClient(
        host=opts[CONF_HOST],
        port=opts.get(CONF_PORT, DEFAULT_PORT),
        adbkey=opts[CONF_ADBKEY],
    )

    try:
        await client.async_connect()
    except PortalTVConnectionError as err:
        await client.async_close()
        raise ConfigEntryNotReady(str(err)) from err

    activity = ActivityLog()
    # Checking the right contact is on screen is always on: it is the only
    # thing standing between a mistyped name and calling the wrong person.
    portal = PortalTV(client, activity=activity,
                      delays=opts.get(CONF_DELAYS))

    interval = opts.get(CONF_SCAN_INTERVAL, DEFAULT_SCAN_INTERVAL)

    async def _poll() -> dict:
        try:
            state, attrs = await portal.get_state()
        except PortalTVConnectionError as err:
            _LOGGER.debug("Status poll failed: %s", err)
            return {"state": STATE_UNKNOWN, "attrs": {}, "available": False}
        return {"state": state, "attrs": attrs, "available": True}

    coordinator = DataUpdateCoordinator(
        hass,
        _LOGGER,
        config_entry=entry,
        name=f"{DOMAIN} status",
        update_method=_poll,
        update_interval=timedelta(seconds=interval) if interval else None,
    )
    await coordinator.async_config_entry_first_refresh()

    data = PortalTVData(
        client=client,
        portal=portal,
        coordinator=coordinator,
        entry=entry,
        activity=activity,
        connection_key=_connection_key(entry),
    )
    # Register the main device first: the Contacts and Remote devices point at
    # it by id, which only exists once it is in the device registry.
    data.main_device_id = (
        dr.async_get(hass)
        .async_get_or_create(
            config_entry_id=entry.entry_id,
            identifiers={(DOMAIN, entry.entry_id)},
            name="Portal TV",
            manufacturer="Facebook",
            model="Portal TV",
            # Clears the "Visit" link older versions set: the Portal has no web page.
            configuration_url=None,
        )
        .id
    )
    hass.data.setdefault(DOMAIN, {})[entry.entry_id] = data

    await hass.config_entries.async_forward_entry_setups(entry, PLATFORMS)
    entry.async_on_unload(entry.add_update_listener(_async_update_listener))
    return True


async def _async_update_listener(hass: HomeAssistant, entry: ConfigEntry) -> None:
    """React to an options change.

    Adding a contact must NOT reload the integration — a reload in the middle of
    a call flow would be rude. Only a change to the connection itself reloads.
    """
    data: PortalTVData | None = hass.data.get(DOMAIN, {}).get(entry.entry_id)
    if data is None:
        return
    new_key = _connection_key(entry)
    if new_key != data.connection_key:
        _LOGGER.debug("Connection settings changed — reloading")
        await hass.config_entries.async_reload(entry.entry_id)
        return

    # Workflow timings apply to the NEXT call, live. Reloading to pick up a
    # delay change would be a heavier interruption than the change deserves.
    data.portal.delays = resolved_delays(entry.options.get(CONF_DELAYS))

    async_dispatcher_send(hass, f"{SIGNAL_CONTACTS_CHANGED}_{entry.entry_id}")


async def async_unload_entry(hass: HomeAssistant, entry: ConfigEntry) -> bool:
    """Tear one Portal down."""
    unloaded = await hass.config_entries.async_unload_platforms(entry, PLATFORMS)
    if unloaded:
        data: PortalTVData = hass.data[DOMAIN].pop(entry.entry_id)
        await data.client.async_close()
    return unloaded


def _first_entry(hass: HomeAssistant) -> PortalTVData:
    entries: dict[str, PortalTVData] = hass.data.get(DOMAIN, {})
    if not entries:
        raise HomeAssistantError("No Portal TV is set up.")
    if len(entries) > 1:
        _LOGGER.warning(
            "More than one Portal TV is configured; the service acted on the "
            "first one. Use the per-contact buttons to target a specific Portal."
        )
    return next(iter(entries.values()))


def _async_register_services(hass: HomeAssistant) -> None:
    """Register the domain services."""

    async def _call_contact(call: ServiceCall) -> None:
        data = _first_entry(hass)
        await data.portal.call_contact(sanitise(call.data[ATTR_NAME]))

    async def _add_to_call(call: ServiceCall) -> None:
        data = _first_entry(hass)
        await data.portal.add_to_call(sanitise(call.data[ATTR_NAME]))

    async def _answer(call: ServiceCall) -> None:
        await _first_entry(hass).portal.answer_call()

    async def _end(call: ServiceCall) -> None:
        await _first_entry(hass).portal.end_call()

    async def _save(call: ServiceCall) -> None:
        data = _first_entry(hass)
        await async_save_contact(
            hass,
            data.entry,
            sanitise(call.data[ATTR_NAME]),
            (call.data.get(ATTR_NICKNAME) or "").strip(),
        )

    async def _remove(call: ServiceCall) -> None:
        data = _first_entry(hass)
        if not await async_remove_contact(hass, data.entry, call.data[ATTR_NAME]):
            raise HomeAssistantError(
                f"'{call.data[ATTR_NAME]}' is not a saved contact."
            )

    async def _press_key(call: ServiceCall) -> None:
        await _first_entry(hass).portal.press_key(call.data[ATTR_KEY])

    async def _restart_contacts(call: ServiceCall) -> None:
        await _first_entry(hass).portal.restart_contacts_app()

    async def _reconnect(call: ServiceCall) -> None:
        data = _first_entry(hass)
        await data.client.async_close()
        await data.client.async_connect()
        await data.coordinator.async_request_refresh()

    async def _screenshot(call: ServiceCall) -> ServiceResponse:
        return {"path": await async_take_screenshot(hass, _first_entry(hass))}

    async def _diagnostics(call: ServiceCall) -> None:
        data = _first_entry(hass)
        report = await data.portal.diagnostics()
        _LOGGER.warning("[portal_tv diagnostics]\n%s", report)
        await hass.services.async_call(
            "persistent_notification",
            "create",
            {
                "notification_id": "portal_tv_diagnostics",
                "title": "Portal TV diagnostics",
                "message": f"```\n{report}\n```",
            },
            blocking=False,
        )

    for service, handler, schema in (
        (SERVICE_CALL_CONTACT, _call_contact, _NAME_SCHEMA),
        (SERVICE_ADD_TO_CALL, _add_to_call, _NAME_SCHEMA),
        (SERVICE_ANSWER_CALL, _answer, None),
        (SERVICE_END_CALL, _end, None),
        (SERVICE_SAVE_CONTACT, _save, _SAVE_SCHEMA),
        (SERVICE_REMOVE_CONTACT, _remove, _NAME_SCHEMA),
        (SERVICE_PRESS_KEY, _press_key, _KEY_SCHEMA),
        (SERVICE_RESTART_CONTACTS, _restart_contacts, None),
        (SERVICE_RECONNECT, _reconnect, None),
        (SERVICE_DIAGNOSTICS, _diagnostics, None),
    ):
        hass.services.async_register(DOMAIN, service, handler, schema)
    hass.services.async_register(
        DOMAIN,
        SERVICE_SCREENSHOT,
        _screenshot,
        supports_response=SupportsResponse.OPTIONAL,
    )
