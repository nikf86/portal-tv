"""Buttons, spread across three devices so nothing is crowded.

Portal TV
  Controls       Answer call, End call
  Configuration  Save contact
  Diagnostic     Restart Contacts app

Per-contact controls are SWITCHES, not buttons, and live in switch.py — a
call takes seconds to run and a switch can show that it is running.

Portal TV Remote
  Controls       Up, Down, Left, Right, Select, Home, Back

There is deliberately no generic "call contact" control. Every contact has
their own, which is the whole point of saving them.
"""

from __future__ import annotations

import logging

from homeassistant.components.button import ButtonEntity
from homeassistant.config_entries import ConfigEntry
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.entity import EntityCategory
from homeassistant.helpers.entity_platform import AddEntitiesCallback

from . import PortalTVData, async_save_contact, async_take_screenshot
from .const import DOMAIN, REMOTE_KEYS
from .entity import DEVICE_REMOTE, PortalTVEntity
from .portal import sanitise

_LOGGER = logging.getLogger(__name__)


async def async_setup_entry(
    hass: HomeAssistant,
    entry: ConfigEntry,
    async_add_entities: AddEntitiesCallback,
) -> None:
    """Call controls, the remote, the Save button, and one pair per contact."""
    data: PortalTVData = hass.data[DOMAIN][entry.entry_id]

    entities: list[ButtonEntity] = [
        AnswerCallButton(data),
        EndCallButton(data),
        SaveContactButton(data),
        RestartContactsAppButton(data),
        ScreenshotButton(data),
    ]
    entities += [RemoteKeyButton(data, *spec) for spec in REMOTE_KEYS]
    async_add_entities(entities)


class _BaseButton(PortalTVEntity, ButtonEntity):
    """A button belonging to this Portal."""


# ---------------------------------------------------------------- CONTROLS --


class AnswerCallButton(_BaseButton):
    _attr_name = "Answer call"
    _attr_icon = "mdi:phone-incoming"

    def __init__(self, data: PortalTVData) -> None:
        super().__init__(data)
        self._attr_unique_id = f"{data.entry.entry_id}_answer_call"

    async def async_press(self) -> None:
        await self._data.portal.answer_call()
        await self._data.coordinator.async_request_refresh()


class EndCallButton(_BaseButton):
    _attr_name = "End call"
    _attr_icon = "mdi:phone-hangup"

    def __init__(self, data: PortalTVData) -> None:
        super().__init__(data)
        self._attr_unique_id = f"{data.entry.entry_id}_end_call"

    async def async_press(self) -> None:
        await self._data.portal.end_call()
        await self._data.coordinator.async_request_refresh()


class RemoteKeyButton(_BaseButton):
    """A single remote-control key. No gate, no waiting — just the keypress."""

    def __init__(
        self, data: PortalTVData, key: str, label: str, icon: str, keycode: int
    ) -> None:
        super().__init__(data, DEVICE_REMOTE)
        self._key = key
        self._attr_name = label
        self._attr_icon = icon
        self._attr_unique_id = f"{data.entry.entry_id}_key_{key}"

    async def async_press(self) -> None:
        await self._data.portal.press_key(self._key)


# ----------------------------------------------------------- CONFIGURATION --


class SaveContactButton(_BaseButton):
    """Turn what is in the two text boxes into a contact with its own buttons."""

    _attr_name = "Save contact"
    _attr_icon = "mdi:content-save-plus"
    _attr_entity_category = EntityCategory.CONFIG

    def __init__(self, data: PortalTVData) -> None:
        super().__init__(data)
        self._attr_unique_id = f"{data.entry.entry_id}_save_contact"

    @property
    def available(self) -> bool:
        """Usable whether or not the Portal is reachable — this only saves."""
        return True

    async def async_press(self) -> None:
        name = (self._data.pending_name or "").strip()
        if not name:
            raise HomeAssistantError(
                "Fill in Facebook name first. Type the name exactly as it "
                "appears in the Portal's own Contacts list, optionally add a "
                "Nickname, then press Save contact."
            )
        name = sanitise(name)
        nickname = (self._data.pending_nickname or "").strip()

        created = await async_save_contact(
            self.hass, self._data.entry, name, nickname
        )

        # Clear the boxes so the next contact starts from empty.
        for entity in self._data.name_inputs:
            await entity.async_clear()

        label = nickname or name
        _LOGGER.info(
            "%s '%s' — buttons 'Call %s' and 'Add %s to call' are ready",
            "Saved" if created else "Updated",
            name,
            label,
            label,
        )


# -------------------------------------------------------------- DIAGNOSTIC --


class RestartContactsAppButton(_BaseButton):
    """Stop the Contacts app — the fix when the Portal feels sluggish.

    This is `am force-stop`, the same thing a call does automatically at its
    start and end. It kills the Contacts process and its refresh loop.

    It does NOT clear app data and does NOT sign anyone out. (Genuinely
    clearing the cache would be `pm clear`, which signs you out of Messenger,
    so it is deliberately not offered anywhere in this integration.)

    Guarded: if the in-call screen turns out to be hosted by the Contacts
    package, stopping it would drop a live call, so it checks first.
    """

    _attr_name = "Restart Contacts app"
    _attr_icon = "mdi:broom"
    _attr_entity_category = EntityCategory.DIAGNOSTIC

    def __init__(self, data: PortalTVData) -> None:
        super().__init__(data)
        self._attr_unique_id = f"{data.entry.entry_id}_restart_contacts"

    async def async_press(self) -> None:
        await self._data.portal.restart_contacts_app()


class ScreenshotButton(_BaseButton):
    """Save what the Portal shows right now to Media → portal_tv."""

    _attr_name = "Take screenshot"
    _attr_icon = "mdi:monitor-screenshot"
    _attr_entity_category = EntityCategory.DIAGNOSTIC

    def __init__(self, data: PortalTVData) -> None:
        super().__init__(data)
        self._attr_unique_id = f"{data.entry.entry_id}_screenshot"

    async def async_press(self) -> None:
        await async_take_screenshot(self.hass, self._data)
