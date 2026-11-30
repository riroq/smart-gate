"""Pure position inference and persistent single-impulse guard."""
DEFAULTS = {
    "sensor_1": "", "sensor_2": "", "position_closed": "off/off",
    "position_middle": "off/on", "position_open": "on/on",
    "automation_enabled": False,
    "bt_reset_seconds": 120, "history_days": 30,
}
PAIRS = {"off/off", "off/on", "on/off", "on/on"}

def migrate_live_settings(settings, phones):
    """Legacy simulation/Companion-only settings must never arm physical control."""
    if settings.pop("test_mode", None) is None:
        return False
    settings["automation_enabled"] = False
    for phone in phones.values():
        phone["locked"] = True
    return True

def impulse_ready(target, state, position, pending_samples, gps_age, elapsed, max_age):
    """Recheck immediately before dispatch, after the durable reservation."""
    return (isinstance(target, str) and target.startswith("button.")
            and state not in (None, "unknown", "unavailable")
            and position == "closed" and not pending_samples
            and gps_age is not None and 0 <= gps_age and 0 <= elapsed
            and gps_age + elapsed <= max_age)


def valid_mapping(settings):
    values = [settings.get("position_" + p) for p in ("closed", "middle", "open")]
    a, b = settings.get("sensor_1"), settings.get("sensor_2")
    return bool(a and b and a != b and all(v in PAIRS for v in values) and len(set(values)) == 3)

def position(settings, a, b):
    if not valid_mapping(settings):
        return "unknown"
    if "unavailable" in (a, b):
        return "unavailable"
    if a not in ("on", "off") or b not in ("on", "off"):
        return "unknown"
    pair = a + "/" + b
    for p in ("closed", "middle", "open"):
        if pair == settings["position_" + p]:
            return p
    return "unknown"

class GateState:
    def __init__(self):
        self.position = "unknown"
        self.last_valid = None
        self.state = "unknown"

    def observe(self, pos):
        old = self.position
        self.position = pos
        if pos == "middle":
            if old == "closed":
                self.state = "opening"
            elif old == "open":
                self.state = "closing"
            elif old != "middle":
                self.state = "unknown"
        else:
            self.state = pos
        if pos in ("closed", "middle", "open"):
            self.last_valid = pos
        return self.state

def new_guard(owner, name, now):
    return {"phase": "waiting", "owner": owner, "name": name, "since": now, "warned": False}

def guard_step(guard, pos, now, closed_event=False):
    """A closed snapshot alone cannot acknowledge a command or prove a cycle.
    A real observed nonclosed state followed by a closed transition can release.
    After restart without such a transition, administrator verifies manually.
    """
    if not guard:
        return {}, None
    g = dict(guard)
    if pos in ("middle", "open") and g["phase"] == "waiting":
        g["phase"] = "active"
        return g, "cycle_started"
    if pos == "closed" and closed_event and g["phase"] == "active":
        return {}, "cycle_finished"
    if g["phase"] == "waiting" and not g.get("warned") and now - g["since"] >= 10:
        g["warned"] = True
        return g, "no_response"
    return g, None

def prune_history(events, now, days):
    # A hard cap also protects storage from pathological event floods.
    return [e for e in events if e["time"] >= now - days*86400][-10000:]
