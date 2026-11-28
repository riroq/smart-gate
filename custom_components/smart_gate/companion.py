"""Discover Companion entities through HA's device/entity registries."""
import re

MAC = re.compile(r"^([0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5})(?: \((.*)\))?$")

def paired_options(attributes):
    """Parse Android Companion's paired_devices, not only connected devices."""
    raw = attributes.get("paired_devices")
    if not isinstance(raw, (list, tuple)):
        return []
    connected = attributes.get("connected_paired_devices")
    connected = connected if isinstance(connected, (list, tuple)) else []
    active = set()
    for item in connected:
        match = MAC.fullmatch(item.strip()) if isinstance(item, str) else None
        if match:
            active.add(match.group(1).upper())
    options = {}
    for item in raw:
        match = MAC.fullmatch(item.strip()) if isinstance(item, str) else None
        if match:
            mac = match.group(1).upper()
            name = match.group(2) or mac
            options[mac] = {"mac": mac, "name": name, "connected": mac in active}
    return sorted(options.values(), key=lambda x: (x["name"].casefold(), x["mac"]))

def discover(hass):
    from homeassistant.helpers import device_registry as dr, entity_registry as er
    devices = dr.async_get(hass)
    entities = er.async_get(hass)
    grouped = {}
    for entry in entities.entities.values():
        if entry.platform != "mobile_app" or not entry.device_id or entry.disabled_by is not None:
            continue
        device = devices.async_get(entry.device_id)
        if not device:
            continue
        state = hass.states.get(entry.entity_id)
        if state is None:
            continue
        attrs = state.attributes
        domain = entry.entity_id.split(".", 1)[0]
        is_bt = domain == "sensor" and ("paired_devices" in attrs or "connected_paired_devices" in attrs or entry.unique_id.endswith("bluetooth_connection"))
        if domain != "device_tracker" and not is_bt:
            continue
        item = grouped.setdefault(device.id, {"id": device.id, "name": device.name_by_user or device.name or device.model or "Companion", "trackers": [], "bluetooth": []})
        option = {"id": entry.entity_id, "name": state.name, "available": state.state not in ("unknown","unavailable")}
        if domain == "device_tracker":
            item["trackers"].append(option)
        else:
            option["paired"] = paired_options(attrs) if option["available"] else []
            item["bluetooth"].append(option)
    for item in grouped.values():
        item["trackers"].sort(key=lambda e:e["name"].casefold())
        item["bluetooth"].sort(key=lambda e:e["name"].casefold())
    return sorted(grouped.values(), key=lambda x:(x["name"].casefold(),x["id"]))

def validate_selection(catalog, device_id, tracker, bluetooth, mac):
    device = next((x for x in catalog if x["id"] == device_id), None)
    if device is None or not any(x["id"] == tracker for x in device["trackers"]):
        raise ValueError("Wybierz lokalizator należący do tego telefonu Companion.")
    sensor = next((x for x in device["bluetooth"] if x["id"] == bluetooth), None)
    if sensor is None:
        raise ValueError("Wybierz sensor Bluetooth należący do tego telefonu.")
    if not any(x["mac"] == mac for x in sensor["paired"]):
        raise ValueError("Urządzenie nie występuje na aktualnej liście sparowanych Bluetooth. Odśwież dane telefonu.")
    return device
