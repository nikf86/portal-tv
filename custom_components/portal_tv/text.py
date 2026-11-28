"""The two Configuration text boxes used to save a contact.

  Facebook name  — required, spelled exactly as in the Portal's Contacts list
  Nickname       — optional, what the buttons get called instead

Both sit in the Configuration section next to the Save contact button. They are
not used to place calls; once a contact is saved, that contact's own buttons do
the calling.
"""

from __future__ import annotations

from homeassistant.components.text import TextEntity, TextMode
from homeassistant.config_entries import ConfigEntry
from homeassistant.core import HomeAssistant
from homeassistant.helpers.entity import EntityCategory
from homeassistant.helpers.entity_platform import AddEntitiesCallback
from homeassistant.helpers.restore_state import RestoreEntity

from . import PortalTVData
from .const import DOMAIN
from .entity import PortalTVEntity


async def async_setup_entry(
    hass: HomeAssistant,
    entry: ConfigEntry,
    async_add_entities: AddEntitiesCallback,
) -> None:
    data: PortalTVData = hass.data[DOMAIN][entry.entry_id]
    entities = [FacebookNameText(data), NicknameText(data)]
    # The Save button clears these once it has read them.
    data.name_inputs = entities
    async_add_entities(entities)


class _ContactText(PortalTVEntity, TextEntity, RestoreEntity):
    _attr_mode = TextMode.TEXT
    _attr_native_min = 0
    _attr_native_max = 80
    _attr_entity_category = EntityCategory.CONFIG

    def __init__(self, data: PortalTVData) -> None:
        super().__init__(data)
        self._attr_native_value = ""

    @property
    def available(self) -> bool:
        """Editable even while the Portal is unreachable."""
        return True

    async def async_added_to_hass(self) -> None:
        await super().async_added_to_hass()
        last = await self.async_get_last_state()
        if last is not None and last.state not in (None, "unknown", "unavailable"):
            self._attr_native_value = last.state
        self._store(self._attr_native_value or "")

    async def async_set_value(self, value: str) -> None:
        self._attr_native_value = value
        self._store(value)
        self.async_write_ha_state()

    async def async_clear(self) -> None:
        """Called by Save contact once the value has been used."""
        self._attr_native_value = ""
        self._store("")
        self.async_write_ha_state()

    def _store(self, value: str) -> None:
        raise NotImplementedError


class FacebookNameText(_ContactText):
    """The name to type into the Portal's own search box."""

    _attr_name = "Facebook name"
    _attr_icon = "mdi:account-search"

    def __init__(self, data: PortalTVData) -> None:
        super().__init__(data)
        self._attr_unique_id = f"{data.entry.entry_id}_facebook_name"

    def _store(self, value: str) -> None:
        self._data.pending_name = value


class NicknameText(_ContactText):
    """Optional short name. If set, the buttons are named after it."""

    _attr_name = "Nickname (optional)"
    _attr_icon = "mdi:card-account-details-outline"

    def __init__(self, data: PortalTVData) -> None:
        super().__init__(data)
        self._attr_unique_id = f"{data.entry.entry_id}_nickname"

    def _store(self, value: str) -> None:
        self._data.pending_nickname = value
