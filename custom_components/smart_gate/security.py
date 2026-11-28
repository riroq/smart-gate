"""Local invitation vault and authenticated report replay protection."""
import base64
import hashlib
import hmac
import json
import math
import secrets
from cryptography.fernet import Fernet, InvalidToken

class InviteVault:
    def __init__(self, key):
        self.cipher = Fernet(key)
        self.lookup_key = hmac.digest(base64.urlsafe_b64decode(key), b"smart-gate/invite-index/v1", "sha256")

    @staticmethod
    def generate_key():
        return Fernet.generate_key().decode("ascii")

    def index(self, code):
        return hmac.new(self.lookup_key, code.encode("ascii"), hashlib.sha256).hexdigest()

    def seal(self, code):
        return self.cipher.encrypt(code.encode("ascii")).decode("ascii")

    def reveal(self, index, sealed):
        try:
            code = self.cipher.decrypt(sealed.encode("ascii")).decode("ascii")
            if not hmac.compare_digest(self.index(code), index):
                raise ValueError("Kod nie odpowiada zaproszeniu")
            return code
        except (InvalidToken, UnicodeError, AttributeError, ValueError, TypeError):
            raise ValueError("Nie można odszyfrować kodu. Wymień zaproszenie.") from None

def revision(config):
    return hashlib.sha256(json.dumps(config, sort_keys=True, separators=(",", ":"), allow_nan=False).encode()).hexdigest()

class ReportSession:
    def __init__(self):
        self.id = secrets.token_urlsafe(32)
        self.last = 0
        self.last_at = None

    def check(self, envelope, expected_revision, now, mono, max_age):
        if not isinstance(envelope, dict):
            return "invalid"
        session = envelope.get("session")
        seq = envelope.get("sequence")
        stamp = envelope.get("sent_at")
        if not isinstance(session, str) or not session.isascii() or len(session) > 100 or not hmac.compare_digest(session, self.id):
            return "session_required"
        if type(seq) is not int or not 1 <= seq <= 2**53-1 or seq <= self.last:
            return "replay"
        if envelope.get("config_revision") != expected_revision:
            return "config_changed"
        if type(stamp) not in (int, float) or not 0 <= stamp <= 10**12 or not math.isfinite(stamp) or not -5 <= now-stamp <= max_age:
            return "stale"
        if self.last_at is not None and mono-self.last_at < 0.5:
            return "rate_limited"
        return None

    def accept(self, sequence, mono):
        self.last, self.last_at = sequence, mono
