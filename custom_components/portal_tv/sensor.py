"""What is the Portal doing right now.

This is what makes automatic answering possible: trigger on this sensor
becoming 'ringing' and press the answer button.
"""

from __future__ import annotations

from typing import ClassVar

from homeassistant.components.sensor import SensorDeviceClass, SensorEntity
from homeassistant.config_entries import ConfigEntry
from homeassistant.core import HomeAssistant
from homeassistant.helpers.entity import EntityCategory
from homeassistant.helpers.entity_platform import AddEntitiesCallback
from homeassistant.helpers.update_coordinator import CoordinatorEntity

from . import PortalTVData
from .activity import RESULT_IDLE
from .const import ALL_STATES, DOMAIN, STATE_UNKNOWN
from .entity import PortalTVEntity


async def async_setup_entry(
    hass: HomeAssistant,
    entry: ConfigEntry,
    async_add_entities: AddEntitiesCallback,
) -> None:
    data: PortalTVData = hass.data[DOMAIN][entry.entry_id]
    async_add_entities([PortalStateSensor(data), LastActivitySensor(data)])


class PortalStateSensor(CoordinatorEntity, PortalTVEntity, SensorEntity):
    """ringing / in_call / idle, or unknown before the first read."""

    _attr_name = "State"
    _attr_translation_key = "portal_state"
    _attr_icon = "mdi:television-play"
    # Diagnostic: this reports on the Portal, it is not something you set.
    _attr_entity_category = EntityCategory.DIAGNOSTIC
    _attr_device_class = SensorDeviceClass.ENUM
    # 'unknown' is a reserved Home Assistant state and must NOT appear in an
    # enum sensor's options — we report None for it instead.
    _attr_options: ClassVar[list[str]] = [s for s in ALL_STATES if s != STATE_UNKNOWN]

    def __init__(self, data: PortalTVData) -> None:
        CoordinatorEntity.__init__(self, data.coordinator)
        PortalTVEntity.__init__(self, data)
        self._attr_unique_id = f"{data.entry.entry_id}_state"

    @property
    def native_value(self) -> str | None:
        payload = self.coordinator.data or {}
        state = payload.get("state", STATE_UNKNOWN)
        return None if state == STATE_UNKNOWN else state

    @property
    def extra_state_attributes(self) -> dict[str, str]:
        return (self.coordinator.data or {}).get("attrs", {})

    @property
    def available(self) -> bool:
        payload = self.coordinator.data or {}
        return bool(payload.get("available")) and self._data.client.available


class LastActivitySensor(PortalTVEntity, SensorEntity):
    """What the integration last did, and every step it took getting there.

    Open this entity to see the whole run: each gate, its criterion, and what
    every single attempt saw. The raw output the Portal sent back is in the
    Home Assistant log at debug level.
    """

    _attr_name = "Last activity"
    _attr_icon = "mdi:history"
    _attr_entity_category = EntityCategory.DIAGNOSTIC

    def __init__(self, data: PortalTVData) -> None:
        super().__init__(data)
        self._attr_unique_id = f"{data.entry.entry_id}_last_activity"
        self._unsub = None

    @property
    def available(self) -> bool:
        """Always readable — this is where you look when things go wrong."""
        return True

    async def async_added_to_hass(self) -> None:
        await super().async_added_to_hass()
        self._unsub = self._data.activity.add_listener(self.async_write_ha_state)

    async def async_will_remove_from_hass(self) -> None:
        if self._unsub is not None:
            self._unsub()
        await super().async_will_remove_from_hass()

    @property
    def native_value(self) -> str:
        current = self._data.activity.current
        if current.result == RESULT_IDLE:
            return "Nothing yet"
        # Home Assistant caps a state at 255 characters.
        return f"{current.action} — {current.result}"[:255]

    @property
    def extra_state_attributes(self) -> dict:
        activity = self._data.activity
        attrs = activity.current.as_attributes()
        attrs["action"] = activity.current.action
        attrs["recent"] = [
            f"{item.action} — {item.result}" for item in activity.history[:5]
        ]
        return attrs
