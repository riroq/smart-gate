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

def issue(pending, name, duration, now=None):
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
        key = digest(code)
        if key not in pending:
            break
    item = {'id': secrets.token_hex(16), 'name': name, 'expires': now + duration}
    pending[key] = item
    return '-'.join(code[i:i+4] for i in (0,4,8)), item

def consume(pending, code, now=None):
    now = time.time() if now is None else now
    item = pending.pop(digest(normalize_code(code)), None)
    return item if item and item['expires'] > now else None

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
