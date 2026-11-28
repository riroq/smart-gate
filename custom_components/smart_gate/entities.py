from homeassistant.core import callback
from homeassistant.helpers.entity import Entity
from homeassistant.helpers.device_registry import DeviceInfo
from homeassistant.helpers.dispatcher import async_dispatcher_connect
from . import DOMAIN, SIGNAL, manager

class PhoneEntity(Entity):
    _attr_should_poll = False
    _attr_has_entity_name = True

    def __init__(self, m, phone_id, key, name):
        self.m, self.phone_id, self.key = m, phone_id, key
        self._attr_unique_id = f"{phone_id}_{key}"
        self._attr_name = name
        self._attr_device_info = DeviceInfo(identifiers={(DOMAIN, phone_id)}, name=m.phones[phone_id]["name"], manufacturer="Smart Gate", model="Android")

    @property
    def available(self):
        return self.phone_id in self.m.phones and (self.key in ("online", "enabled", "locked") or self.m.fresh(self.phone_id))

    @property
    def report(self):
        return self.m.reports.get(self.phone_id, {}).get("data", {})

    async def async_added_to_hass(self):
        await super().async_added_to_hass()
        self.async_on_remove(async_dispatcher_connect(self.hass, SIGNAL, self._changed))

    @callback
    def _changed(self):
        if self.phone_id in self.m.phones:
            self.async_write_ha_state()

def setup_entities(hass, entry, add, factory):
    m = manager(hass)
    known = set()
    @callback
    def sync():
        known.intersection_update(m.phones)
        new = set(m.phones) - known
        known.update(new)
        if new:
            add([entity for i in new for entity in factory(m, i)])
    entry.async_on_unload(async_dispatcher_connect(hass, SIGNAL, sync))
    sync()
