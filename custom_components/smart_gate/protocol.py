"""Pure protocol helpers; never accept raw location or remote gate commands."""
import hashlib
import math
import secrets
from urllib.parse import urlsplit

def digest(value):
    return hashlib.sha256(value.encode()).hexdigest()

def new_secret():
    return secrets.token_urlsafe(32)

def valid_base(value):
    p = urlsplit(value)
    if p.scheme != "https" or not p.hostname or p.username or p.password or p.query or p.fragment or p.path not in ("", "/"):
        raise ValueError("Podaj adres HTTPS Home Assistant, bez dodatkowej ścieżki.")
    return value.rstrip("/")

def validate_report(data):
    required = {"bluetooth_connected", "near_gate", "moving"}
    booleans = required | {"near_reset", "near_home"}
    numbers = {"speed_kmh": 500, "gps_accuracy": 100000, "gps_age_s": 86400}
    allowed = booleans | set(numbers)
    if not isinstance(data, dict) or set(data) - allowed or not required.issubset(data):
        raise ValueError("Nieobsługiwane pola lub brak wymaganych danych")
    for k, v in data.items():
        if k in booleans:
            if type(v) is not bool:
                raise ValueError("Wymagane wartości logiczne")
        elif type(v) not in (int, float) or not 0 <= v <= numbers[k] or not math.isfinite(v):
            raise ValueError("Nieprawidłowa wartość GPS/prędkości")
    return dict(data)


def pairing_status(phones, phone_id, key):
    """Do not expose whether an ID exists to callers without its token."""
    if not isinstance(phone_id, str) or len(phone_id) != 32 or not isinstance(key, str) or not 1 <= len(key) <= 100:
        return "invalid"
    p = phones.get(phone_id)
    if not p or p.get("source") != "app":
        return "invalid"
    saved = p.get("hash")
    if not isinstance(saved, str) or not saved.isascii() or not secrets.compare_digest(saved, digest(key)):
        return "invalid"
    return "active" if p.get("enabled") else "blocked"


def mobile_status_payload(phone, settings, gate, global_blocked, diagnostics, fresh, now):
    """Only the authenticated phone's diagnostic and gate state, no coordinates."""
    d = diagnostics or {}
    checks = d.get("checks", {}) if fresh else {}
    return {
        "pairing": "active", "api_version": 4, "server_time": now,
        "name": phone.get("name", ""), "car": phone.get("car", ""),
        "gate_status": gate if gate in ("closed", "open", "opening", "closing", "unknown", "unavailable") else "unknown",
        "automation_enabled": bool(settings.get("automation_enabled")),
        "test_mode": False,  # compatibility for old clients; no simulation mode
        "app_can_actuate": bool(settings.get("automation_enabled")), "locked": bool(phone.get("locked", True)),
        "global_blocked": bool(global_blocked), "report_fresh": bool(fresh),
        "checks": {k: bool(v) for k, v in checks.items() if k in (
            "gps_fresh", "gps_accurate", "bluetooth", "moving", "near_gate", "gate_closed", "unlocked", "zones_valid")},
        "reason": d.get("reason", "") if fresh else "Brak aktualnego raportu",
        "last_open_command": phone.get("last_open_command"),
        "interval": settings.get("interval", 5),
    }
