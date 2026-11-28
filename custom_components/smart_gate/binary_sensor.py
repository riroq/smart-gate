from homeassistant.components.binary_sensor import BinarySensorEntity, BinarySensorDeviceClass
from .entities import PhoneEntity, setup_entities

class PhoneBinary(PhoneEntity, BinarySensorEntity):
    @property
    def is_on(self):
        if self.key == "online":
            return self.m.fresh(self.phone_id)
        if self.key == "locked":
            return bool(self.m.phones.get(self.phone_id, {}).get("locked", True))
        if self.key == "enabled":
            return bool(self.m.phones.get(self.phone_id, {}).get("enabled"))
        return self.report.get(self.key)

    @property
    def device_class(self):
        return BinarySensorDeviceClass.CONNECTIVITY if self.key in ("online", "bluetooth_connected") else None

async def async_setup_entry(hass, entry, async_add_entities):
    setup_entities(hass, entry, async_add_entities, lambda m,i: [PhoneBinary(m,i,k,n) for k,n in [("online","Łączność"),("enabled","Dostęp aktywny"),("locked","Blokada ponownego otwarcia (symulacja)"),("bluetooth_connected","Bluetooth samochodu"),("near_gate","W pobliżu bramy"),("moving","Pojazd w ruchu"),("near_reset","W strefie bezpieczeństwa"),("near_home","W strefie domu")]])
