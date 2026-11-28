from datetime import datetime, timezone
from homeassistant.components.sensor import SensorEntity, SensorDeviceClass
from .entities import PhoneEntity, setup_entities

class LastReport(PhoneEntity, SensorEntity):
    _attr_device_class = SensorDeviceClass.TIMESTAMP
    @property
    def native_value(self):
        wall = self.m.reports.get(self.phone_id, {}).get("wall")
        return datetime.fromtimestamp(wall, timezone.utc) if wall else None

async def async_setup_entry(hass, entry, async_add_entities):
    setup_entities(hass, entry, async_add_entities, lambda m,i:[LastReport(m,i,"last_report","Ostatnia aktualizacja")])
