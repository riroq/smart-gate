"""Pure, non-actuating decision logic for Smart Gate."""
import math
import re

def number(value):
    if isinstance(value, bool):
        return None
    try:
        x = float(value)
        return x if math.isfinite(x) else None
    except (ValueError, TypeError, OverflowError):
        return None

def distance_m(lat, lon, zone):
    if zone is None:
        return None
    lat, lon, zlat, zlon, radius = map(number, (lat, lon, zone.get("latitude"), zone.get("longitude"), zone.get("radius")))
    if None in (lat, lon, zlat, zlon, radius) or not (-90 <= lat <= 90 and -90 <= zlat <= 90 and -180 <= lon <= 180 and -180 <= zlon <= 180 and radius > 0):
        return None
    a = math.sin(math.radians(zlat-lat)/2)**2 + math.cos(math.radians(lat))*math.cos(math.radians(zlat))*math.sin(math.radians(zlon-lon)/2)**2
    return 6371000 * 2 * math.asin(math.sqrt(min(1, max(0, a))))

def in_zone(lat, lon, zone):
    d = distance_m(lat, lon, zone)
    return d <= float(zone["radius"]) if d is not None else None

def bluetooth_connected(state, devices, address):
    if state in (None, "unknown", "unavailable") or not isinstance(devices, (list, tuple)):
        return None
    if not isinstance(address, str) or not re.fullmatch(r"[0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5}", address):
        return None
    pattern = r"(?<![0-9A-Fa-f:])" + re.escape(address) + r"(?![0-9A-Fa-f:])"
    return any(re.search(pattern, str(x), re.I) for x in devices)

def lock_reset_remaining(locked, fresh, zones_valid, data, timer, now, duration):
    """Informational countdown only; never changes the lock or the timer."""
    if not (locked and fresh and zones_valid and data and timer):
        return None
    if data.get("near_home") is not True or data.get("bluetooth_connected") is not False:
        return None
    if not (0 <= now - timer[1] <= 5 and timer[0] <= timer[1]):
        return None
    return max(0, math.ceil(duration - (now - timer[0])))

def evaluate(p, data, elapsed, settings, gate_state, now, timer):
    """Return updated lock, disconnect timer, and a diagnostic; NEVER actuate."""
    blocked = bool(p.get("locked", True))
    def result(reason, checks=None, event=False, next_timer=None):
        return blocked, next_timer, {"reason": reason, "checks": checks or {}, "open_requested": event}
    if not p.get("enabled"):
        return result("Dostęp zablokowany")
    if not data or elapsed < 0:
        return result("Brak aktualnych danych")
    accuracy, age, speed = (number(data.get(k)) for k in ("gps_accuracy", "gps_age_s", "speed_kmh"))
    fresh = age is not None and age >= 0 and age + elapsed <= settings["max_age"]
    accurate = accuracy is not None and 0 <= accuracy <= settings["max_accuracy"]
    bt = data.get("bluetooth_connected")
    checks = {"gps_fresh": fresh, "gps_accurate": accurate, "bluetooth": bt is True, "moving": speed is not None and speed >= settings["min_speed"], "near_gate": data.get("near_gate") is True, "gate_closed": gate_state == settings["closed_state"], "unlocked": not blocked, "zones_valid": settings.get("zones_valid", False)}
    # Parking reset uses known home + Bluetooth independently of fresh GPS.
    # Opening and reset outside the safety zone still require fresh, accurate GPS.
    if checks["zones_valid"] and bt is False and data.get("near_home") is True:
        if timer is None or now-timer[1] > 5:
            timer = (now, now)
        next_timer = (timer[0], now)
        if now-timer[0] >= settings.get("bt_reset_seconds", 120):
            blocked = False
            checks["unlocked"] = True
            return result("Bluetooth rozłączony w domu – reset", checks, next_timer=next_timer)
        return result("Oczekiwanie na reset Bluetooth w domu", checks, next_timer=next_timer)
    if not checks["zones_valid"] or not fresh or not accurate:
        return result("Niekompletne strefy lub nieaktualny/niedokładny GPS", checks)
    if data.get("near_reset") is False:
        blocked = False
        checks["unlocked"] = True
        return result("Poza strefą bezpieczeństwa – blokada zresetowana", checks)
    if data.get("near_reset") is not True:
        return result("Brak potwierdzenia strefy bezpieczeństwa", checks)
    if all(checks.values()):
        if not settings.get("automation_enabled", True):
            return result("Automatyka wyłączona", checks)
        if settings.get("global_blocked", False):
            return result("Blokada globalna aktywna", checks)
        blocked = True
        return result("Warunki spełnione – żądanie pojedynczego impulsu", checks, event=True)
    return result("Blokada ponownego otwarcia aktywna" if blocked else "Oczekiwanie na spełnienie warunków", checks)
