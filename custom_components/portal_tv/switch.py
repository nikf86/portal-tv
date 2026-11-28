"""One pair of switches per contact: Call X, and Add X to call.

These are switches rather than buttons because the flows behind them are not
instant. A call takes roughly twelve seconds on a good run and can take a
minute when the Portal is being difficult, and a button gives you nothing to
look at while that happens — it fires and forgets.

A switch shows the work:

    off  ->  you turn it on  ->  the flow runs, switch reads ON  ->  the flow
    finishes (or fails)      ->  the switch goes back to OFF by itself

So ON means "this flow is running right now". It is never a persistent state,
which is why nothing is restored after a restart — a switch left on by a
restart would be lying about work that is no longer happening.

Turning one OFF by hand does not cancel anything; ADB commands already sent to
the Portal cannot be recalled. It just clears the indicator.

Voice assistants like this shape too: "turn on Call John Doe" reads more
naturally than pressing a button, and the assistant sees the switch go off
again when the call is up.
"""

from __future__ import annotations

import logging
from typing import Any

from homeassistant.components.switch import SwitchEntity
from homeassistant.config_entries import ConfigEntry
from homeassistant.core import HomeAssistant, callback
from homeassistant.helpers import device_registry as dr
from homeassistant.helpers import entity_registry as er
from homeassistant.helpers.dispatcher import async_dispatcher_connect
from homeassistant.helpers.entity_platform import AddEntitiesCallback
from homeassistant.util import slugify

from . import PortalTVData, contact_label, get_contacts
from .const import CONTACT_NAME, DOMAIN, SIGNAL_CONTACTS_CHANGED
from .entity import DEVICE_CONTACTS, PortalTVEntity

_LOGGER = logging.getLogger(__name__)


async def async_setup_entry(
    hass: HomeAssistant,
    entry: ConfigEntry,
    async_add_entities: AddEntitiesCallback,
) -> None:
    """One Call switch and one Add-to-call switch per saved contact."""
    data: PortalTVData = hass.data[DOMAIN][entry.entry_id]
    known: dict[str, tuple[_FlowSwitch, _FlowSwitch]] = {}

    @callback
    def _sync_contacts() -> None:
        """Keep the switches matching the saved contacts, both ways.

        Runs on setup and again whenever the contact list changes, so saving
        someone creates their switches and removing someone deletes them —
        neither needs a restart.
        """
        wanted = {slugify(c[CONTACT_NAME]): c for c in get_contacts(entry)}

        # --- gone: delete the entities, or they linger forever -------------
        registry = er.async_get(hass)
        for slug in set(known) - set(wanted):
            for unique_id in (
                f"{entry.entry_id}_call_{slug}",
                f"{entry.entry_id}_add_{slug}",
            ):
                entity_id = registry.async_get_entity_id(
                    "switch", DOMAIN, unique_id
                )
                if entity_id:
                    registry.async_remove(entity_id)
            del known[slug]

        # --- new: build the pair -------------------------------------------
        new: list[SwitchEntity] = []
        for slug, contact in wanted.items():
            if slug in known:
                # Same person, maybe a new nickname: rename in place.
                for switch in known[slug]:
                    switch.relabel(contact)
                continue
            pair = (ContactCallSwitch(data, contact), ContactAddSwitch(data, contact))
            known[slug] = pair
            new.extend(pair)
        if new:
            async_add_entities(new)

        # --- with no contacts left, drop the now-empty Contacts device -----
        if not wanted:
            devices = dr.async_get(hass)
            device = devices.async_get_device(
                identifiers={(DOMAIN, f"{entry.entry_id}_{DEVICE_CONTACTS}")}
            )
            if device and not er.async_entries_for_device(
                registry, device.id, include_disabled_entities=True
            ):
                devices.async_remove_device(device.id)

    _sync_contacts()
    entry.async_on_unload(
        async_dispatcher_connect(
            hass, f"{SIGNAL_CONTACTS_CHANGED}_{entry.entry_id}", _sync_contacts
        )
    )


class _FlowSwitch(PortalTVEntity, SwitchEntity):
    """A switch that is ON only while its flow is running.

    Deliberately NOT a RestoreEntity. The ON state means "running now", so
    restoring it after a restart would show work that died with the old
    process.
    """

    _attr_assumed_state = False

    def __init__(self, data: PortalTVData, contact: dict[str, str]) -> None:
        super().__init__(data, DEVICE_CONTACTS)
        self._contact = contact[CONTACT_NAME]
        self._attr_is_on = False

    def _label(self, contact: dict[str, str]) -> str:
        """The switch name for this contact. Overridden below."""
        raise NotImplementedError

    @callback
    def relabel(self, contact: dict[str, str]) -> None:
        """Follow a nickname change."""
        label = self._label(contact)
        if label == self._attr_name:
            return
        self._attr_name = label
        if self.hass is not None:
            self.async_write_ha_state()

    async def _run(self) -> None:
        """The flow this switch drives. Overridden below."""
        raise NotImplementedError

    async def async_turn_on(self, **kwargs: Any) -> None:
        """Run the flow, showing ON for as long as it takes.

        The switch is written back to OFF in `finally`, so a failed flow leaves
        the switch off and the error on `sensor.portal_tv_last_activity` —
        never a switch stuck on.
        """
        if self._attr_is_on:
            _LOGGER.debug("%s is already running; ignoring", self._attr_name)
            return
        self._attr_is_on = True
        self.async_write_ha_state()
        try:
            await self._run()
        finally:
            self._attr_is_on = False
            self.async_write_ha_state()
            await self._data.coordinator.async_request_refresh()

    async def async_turn_off(self, **kwargs: Any) -> None:
        """Clear the indicator. This does NOT cancel anything.

        The commands are already on their way to the Portal over ADB and there
        is no un-sending them, so pretending to cancel would be a lie.
        """
        self._attr_is_on = False
        self.async_write_ha_state()


class ContactCallSwitch(_FlowSwitch):
    """Turn on to video-call this contact."""

    _attr_icon = "mdi:video-account"

    def __init__(self, data: PortalTVData, contact: dict[str, str]) -> None:
        super().__init__(data, contact)
        self._attr_name = self._label(contact)
        self._attr_unique_id = f"{data.entry.entry_id}_call_{slugify(self._contact)}"

    def _label(self, contact: dict[str, str]) -> str:
        return f"Call {contact_label(contact)}"

    async def _run(self) -> None:
        await self._data.portal.call_contact(self._contact)


class ContactAddSwitch(_FlowSwitch):
    """Turn on to bring this contact into the call already in progress."""

    _attr_icon = "mdi:account-plus"

    def __init__(self, data: PortalTVData, contact: dict[str, str]) -> None:
        super().__init__(data, contact)
        self._attr_name = self._label(contact)
        self._attr_unique_id = f"{data.entry.entry_id}_add_{slugify(self._contact)}"

    def _label(self, contact: dict[str, str]) -> str:
        return f"Add {contact_label(contact)} to call"

    async def _run(self) -> None:
        await self._data.portal.add_to_call(self._contact)
