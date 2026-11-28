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
