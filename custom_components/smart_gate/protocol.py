"""Pure protocol helpers; never accept raw location or remote gate commands."""
import hashlib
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
    allowed = required | {"near_reset", "near_home"}
    if not isinstance(data, dict) or set(data) - allowed or not required.issubset(data):
        raise ValueError("Nieobsługiwane pola lub brak wymaganych danych")
    if any(type(v) is not bool for v in data.values()):
        raise ValueError("Wymagane wartości logiczne")
    return dict(data)
