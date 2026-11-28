"""One-time invitation primitives; no Home Assistant dependency."""
import re
import secrets
import time
from collections import deque
from .protocol import digest

DURATIONS = (300, 3600, 86400, 604800)

def normalize_code(code):
    if not isinstance(code, str) or len(code) > 40:
        raise ValueError('Nieprawidłowy kod')
    code = re.sub(r'[\s-]', '', code)
    if not re.fullmatch(r'[0-9]{12}', code):
        raise ValueError('Nieprawidłowy kod')
    return code

def issue(pending, name, duration, now=None, *, vault=None, excluded=()):
    now = time.time() if now is None else now
    if duration not in DURATIONS:
        raise ValueError('Nieprawidłowy czas ważności')
    for key in list(pending):
        if pending[key]['expires'] <= now:
            del pending[key]
    if len(pending) >= 20:
        raise ValueError('Za dużo oczekujących kodów')
    while True:
        code = f'{secrets.randbelow(10**12):012d}'
        key = vault.index(code) if vault else digest(code)
        if key not in pending and digest(code) not in pending and key not in excluded and digest(code) not in excluded:
            break
    item = {'id': secrets.token_hex(16), 'name': name, 'expires': now + duration}
    if vault:
        item["sealed"] = vault.seal(code)
    pending[key] = item
    return '-'.join(code[i:i+4] for i in (0,4,8)), item

def consume(pending, code, now=None, *, vault=None):
    now = time.time() if now is None else now
    code = normalize_code(code)
    key = vault.index(code) if vault else digest(code)
    item = pending.pop(key, None)
    if item is None and vault:
        item = pending.pop(digest(code), None)
    return item if item and item['expires'] > now else None

def reveal(pending, invite_id, vault, now=None):
    now = time.time() if now is None else now
    for key, item in pending.items():
        if item["id"] == invite_id and item["expires"] > now:
            if not item.get("sealed"):
                raise ValueError("Starszego kodu nie można odzyskać. Wymień kod.")
            code = vault.reveal(key, item["sealed"])
            return '-'.join(code[i:i+4] for i in (0,4,8)), item
    raise ValueError("Zaproszenie wygasło lub zostało wykorzystane")

def prune(pending, now=None):
    now = time.time() if now is None else now
    expired = [k for k,v in pending.items() if v["expires"] <= now]
    for key in expired:
        del pending[key]
    return bool(expired)

def replace_code(pending, invite_id, vault, now=None):
    now = time.time() if now is None else now
    for key, item in list(pending.items()):
        if item["id"] == invite_id and item["expires"] > now:
            old = pending.pop(key)
            try:
                code, new = issue(pending, old["name"], 300, now, vault=vault, excluded=(key,))
                new["expires"] = old["expires"]
                return code, new
            except Exception:
                pending[key] = old
                raise
    raise ValueError("Zaproszenie wygasło lub zostało wykorzystane")

def revoke(pending, invite_id):
    for key, item in list(pending.items()):
        if item['id'] == invite_id:
            del pending[key]
            return True
    return False

class PairLimiter:
    """Bounded sliding-window limiter: 5/source and 20 globally per minute."""
    def __init__(self):
        self.attempts = deque()

    def allow(self, source, now=None):
        now = time.monotonic() if now is None else now
        while self.attempts and self.attempts[0][0] <= now - 60:
            self.attempts.popleft()
        if len(self.attempts) >= 20 or sum(s == source for _, s in self.attempts) >= 5:
            return False
        self.attempts.append((now, source))
        return True
