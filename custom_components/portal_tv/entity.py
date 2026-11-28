"""Shared base entity, and the device split.

Home Assistant's device page has fixed sections — Controls, Sensors,
Configuration, Diagnostic — and there is no way to add a section of your own.
So to keep the per-contact buttons away from everything else, the integration
registers three linked devices instead:

    Portal TV            answer / end, save a contact, status, diagnostics
    Portal TV Contacts   Call X and Add X to call, one pair per contact
    Portal TV Remote     Up / Down / Left / Right / Select / Home / Back

They all nest under Portal TV via `via_device_id`, so the integration page
still shows one hub with its parts underneath. The main device is registered in
`async_setup_entry` before any platform loads, so its id is always known here.
"""

from __future__ import annotations

from typing import TYPE_CHECKING

from homeassistant.helpers.device_registry import DeviceInfo
from homeassistant.helpers.entity import Entity

from .const import DOMAIN

if TYPE_CHECKING:
    from . import PortalTVData

DEVICE_MAIN = None
DEVICE_CONTACTS = "contacts"
DEVICE_REMOTE = "remote"

_SUB_DEVICE_NAMES = {
    DEVICE_CONTACTS: "Portal TV Contacts",
    DEVICE_REMOTE: "Portal TV Remote",
}


class PortalTVEntity(Entity):
    """Common device identity and availability."""

    _attr_has_entity_name = True

    def __init__(self, data: PortalTVData, sub_device: str | None = None) -> None:
        self._data = data
        entry_id = data.entry.entry_id

        if sub_device is None:
            self._attr_device_info = DeviceInfo(
                identifiers={(DOMAIN, entry_id)},
                name="Portal TV",
                manufacturer="Facebook",
                model="Portal TV",
            )
        else:
            self._attr_device_info = DeviceInfo(
                identifiers={(DOMAIN, f"{entry_id}_{sub_device}")},
                name=_SUB_DEVICE_NAMES[sub_device],
                manufacturer="Facebook",
                model="Portal TV",
                via_device_id=data.main_device_id,
            )

    @property
    def available(self) -> bool:
        """Unavailable when ADB is down — usually a Portal reboot."""
        return self._data.client.available
