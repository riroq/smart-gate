"""Smart Gate: private telemetry, gate monitoring and guarded automation."""
from __future__ import annotations
import asyncio
import base64
import io
import json
import logging
import secrets
import time
from pathlib import Path
from aiohttp import web
import qrcode
import qrcode.image.svg
import voluptuous as vol
from homeassistant.components import frontend, panel_custom, websocket_api
from homeassistant.components.http import HomeAssistantView, StaticPathConfig
from homeassistant.helpers.storage import Store
from homeassistant.core import callback
from homeassistant.components.http import KEY_HASS
from homeassistant.helpers.dispatcher import async_dispatcher_send
from homeassistant.helpers import device_registry as dr, entity_registry as er
from homeassistant.helpers.event import async_track_time_interval
from datetime import timedelta
from .protocol import digest, new_secret, valid_base, validate_report, pairing_status, mobile_status_payload
from .pairing import DURATIONS, PairLimiter, issue, consume, revoke, normalize_code, reveal, prune, replace_code
from .security import InviteVault, ReportSession, revision
from .logic import number, in_zone, bluetooth_connected, evaluate, lock_reset_remaining
from .gate import DEFAULTS, PAIRS, GateState, position, valid_mapping, new_guard, guard_step, prune_history, migrate_live_settings, impulse_ready
from .companion import discover, validate_selection
from datetime import datetime, timezone
import re

DOMAIN = "smart_gate"
SIGNAL = "smart_gate_changed"
PLATFORMS = ["sensor", "binary_sensor"]
_LOGGER = logging.getLogger(__name__)

class Manager:
    def __init__(self, hass, entry):
        self.hass = hass
        self.entry = entry
        self.store = Store(hass, 1, DOMAIN, private=True, atomic_writes=True)
        self.key_store = Store(hass, 1, DOMAIN + "_key", private=True, atomic_writes=True)
        self.vault = None
        self.sessions = {}
        self.phones = {}
        self.settings = {"base": "", "gate": "", "zone": "zone.home", "zone_reset": "", "zone_home": "zone.home", "interval": 2, "gate_state_entity": "", "closed_state": "closed", "min_speed": 3.0, "max_accuracy": 25.0, "max_age": 15.0}
        self.settings.update(DEFAULTS)
        self.gate_state = GateState()
        self.guard = {}
        self.cycle_seen = False
        self.gate_samples = []
        self.history = []
        self.decision_times = {}
        self.pending = {}
        self.pair_limiter = PairLimiter()
        self.reports = {}
        self.diagnostics = {}
        self.disconnect_timers = {}
        self.lock = asyncio.Lock()

    async def load(self):
        data = await self.store.async_load() or {}
        self.phones = data.get("phones", {})
        for p in self.phones.values():
            p.setdefault("locked", True)
            p.setdefault("source", "app")
        self.settings.update(data.get("settings", {}))
        self.guard = data.get("guard", {})
        self.history = prune_history(data.get("history", []), time.time(), self.settings["history_days"])
        self.pending = data.get("pending", {})
        migrated = migrate_live_settings(self.settings, self.phones)
        dirty = prune(self.pending) or migrated
        if migrated:
            self.record("admin", "Aktualizacja 1.0.0 – automatyka wyłączona do ponownego zatwierdzenia sterowania")
        key_data = await self.key_store.async_load()
        if key_data is None:
            if any(v.get("sealed") for v in self.pending.values()):
                self.pending = {k:v for k,v in self.pending.items() if not v.get("sealed")}
                dirty = True
                _LOGGER.warning("Smart Gate: missing local invitation key; encrypted invitations revoked")
            key_data = {"key": InviteVault.generate_key()}
            await self.key_store.async_save(key_data)
        self.vault = InviteVault(key_data["key"])
        if dirty:
            await self.save()

    async def save(self):
        await self.store.async_save({"phones": self.phones, "settings": self.settings, "pending": self.pending, "guard": self.guard, "history": self.history})

    def record(self, kind, message, phone_id=None, name=None, actor=None):
        now = time.time()
        if kind == "decision":
            key = (phone_id, message)
            if now - self.decision_times.get(key, 0) < 60:
                return False
            self.decision_times[key] = now
        p = self.phones.get(phone_id, {})
        self.history.append({"time": now, "kind": kind, "message": message,
                             "phone_id": phone_id, "name": name or p.get("name") or "System",
                             "car": p.get("car", ""), "actor": actor})
        self.history = prune_history(self.history, now, self.settings["history_days"])
        return True

    def sample_gate(self):
        states = [self.hass.states.get(self.settings[k]) if self.settings[k] else None for k in ("sensor_1", "sensor_2")]
        return position(self.settings, *(s.state if s else None for s in states))

    @callback
    def gate_event(self, event):
        if event.data.get("entity_id") in (self.settings["sensor_1"], self.settings["sensor_2"]):
            self.gate_samples.append(self.sample_gate())
            self.hass.async_create_task(self.flush_gate())

    async def flush_gate(self):
        async with self.lock:
            if self.process_gate():
                await self.save()
                self.changed()

    def process_gate(self):
        dirty = False
        samples, self.gate_samples = self.gate_samples, []
        for pos in samples + [self.sample_gate()]:
            old_pos, old_state = self.gate_state.position, self.gate_state.state
            self.gate_state.observe(pos)
            if self.guard and pos in ("middle", "open"):
                self.cycle_seen = True
            # Only a closure transition after observing nonclosed in this process
            # releases the persisted guard. A restart snapshot is not an ACK.
            g, event = guard_step(self.guard, pos, time.time(), self.cycle_seen and old_pos != "closed")
            if old_state != self.gate_state.state or old_pos != pos:
                label = {"closed":"zamknięta", "open":"otwarta", "opening":"prawdopodobnie otwiera się",
                         "closing":"prawdopodobnie zamyka się", "unknown":"stan lub kierunek nieznany",
                         "unavailable":"czujnik niedostępny"}[self.gate_state.state]
                self.record("gate", "Brama – " + label)
                dirty = True
            if event:
                self.record("error" if event == "no_response" else "lock",
                            {"cycle_started":"Potwierdzono rozpoczęcie cyklu",
                             "cycle_finished":"Zwolniono blokadę globalną po zamknięciu",
                             "no_response":"Brak potwierdzenia reakcji po 10 s; blokada pozostaje aktywna"}[event],
                            self.guard.get("owner"), self.guard.get("name"))
                dirty = True
            if g != self.guard:
                self.guard = g
                dirty = True
                if not g:
                    self.cycle_seen = False
        return dirty

    def changed(self):
        async_dispatcher_send(self.hass, SIGNAL)

    def public(self):
        return {"settings": self.settings, "gate_position": self.gate_state.position, "gate_status": self.gate_state.state, "guard": self.guard, "pending": [{"id":v["id"],"name":v["name"],"expires":v["expires"],"recoverable":bool(v.get("sealed"))} for v in self.pending.values() if v["expires"] > time.time()], "phones": [dict(id=i, name=p["name"], car=p.get("car",""), enabled=p["enabled"], source=p.get("source","app"), locked=p.get("locked",True), last_open_command=p.get("last_open_command"), tracker=p.get("tracker"), bluetooth=p.get("bluetooth"), mac=p.get("mac"), diagnostics=self.diagnostics.get(i), online=self.fresh(i), report=self.reports.get(i, {}).get("data") if self.fresh(i) else None) for i,p in self.phones.items()]}

    def fresh(self, i):
        return bool(self.phones.get(i, {}).get("enabled") and i in self.reports and time.monotonic()-self.reports[i]["at"] <= self.settings["max_age"])

    def geofence(self, key):
        zone_id = self.settings.get(key)
        zone = self.hass.states.get(zone_id) if zone_id else None
        if zone is not None and all(k in zone.attributes for k in ("latitude", "longitude", "radius")):
            return {k:zone.attributes[k] for k in ("latitude", "longitude", "radius")}
        return None

    def mobile_config(self, session):
        geofences = {"gate": self.geofence("zone"), "reset": self.geofence("zone_reset"), "home": self.geofence("zone_home")}
        config = {"interval": self.settings["interval"], "geofences": geofences, "thresholds": {k:self.settings[k] for k in ("min_speed","max_accuracy","max_age")}}
        return {**config, "geofence": geofences["gate"], "config_revision": revision(config), "session": session.id, "protocol": 2, "server_time": time.time(), "privacy": "local_geofence", "test_mode": False, "gate_status": self.gate_state.state}

    def start_session(self, i):
        self.sessions[i] = ReportSession()
        self.reports.pop(i, None)
        self.disconnect_timers.pop(i, None)
        self.diagnostics.pop(i, None)
        return self.sessions[i]

    def companion_report(self, p, wall, mono):
        tracker = self.hass.states.get(p.get("tracker", ""))
        bt = self.hass.states.get(p.get("bluetooth", ""))
        if not tracker or tracker.state in ("unavailable", "unknown"):
            return None
        a = tracker.attributes
        speed = number(a.get("speed"))
        stamp = getattr(tracker, "last_reported", tracker.last_updated).timestamp()
        age = wall - stamp
        data = {"gps_age_s": age, "gps_accuracy": number(a.get("gps_accuracy")), "speed_kmh": speed*3.6 if speed is not None and speed >= 0 else None,
                "bluetooth_connected": bluetooth_connected(bt.state if bt else None, bt.attributes.get("connected_paired_devices") if bt else None, p.get("mac"))}
        for name, key in (("near_gate","zone"), ("near_reset","zone_reset"), ("near_home","zone_home")):
            data[name] = in_zone(a.get("latitude"), a.get("longitude"), self.geofence(key))
        data["moving"] = data["speed_kmh"] is not None and data["speed_kmh"] >= self.settings["min_speed"]
        if age < 0 or (age > self.settings["max_age"] and not (data["near_home"] is True and data["bluetooth_connected"] is False)):
            return None
        return {"data": data, "at": mono, "wall": stamp}

    async def tick(self, now):
        async with self.lock:
            mono, wall = time.monotonic(), time.time()
            dirty = self.process_gate()
            zones_valid = all(self.geofence(k) is not None for k in ("zone","zone_reset","zone_home")) and self.settings["zone"] != self.settings["zone_reset"]
            settings = dict(self.settings, zones_valid=zones_valid, closed_state="closed")
            dirty = prune(self.pending, wall) or dirty
            retained = prune_history(self.history, wall, self.settings["history_days"])
            if len(retained) != len(self.history):
                self.history = retained
                dirty = True
            for i, p in list(self.phones.items()):
                if p.get("source") == "companion":
                    report = self.companion_report(p,wall,mono) if p.get("enabled") else None
                    if report is None:
                        self.reports.pop(i,None)
                    else:
                        self.reports[i] = report
                r = self.reports.get(i)
                if p.get("source") == "app" and r:
                    session = self.sessions.get(i)
                    if session is None or r.get("revision") != self.mobile_config(session)["config_revision"]:
                        self.reports.pop(i, None)
                        r = None
                elapsed = mono-r["at"] if r else 0
                if r and elapsed > self.settings["max_age"]:
                    self.reports.pop(i,None)
                    r = None
                settings["global_blocked"] = bool(self.guard)
                settings["automation_enabled"] = self.settings["automation_enabled"]
                old_diag = self.diagnostics.get(i, {})
                locked, timer, diag = evaluate(p, r["data"] if r else None, elapsed, settings, self.gate_state.position, mono, self.disconnect_timers.get(i))
                bt = r["data"].get("bluetooth_connected") if r else None
                diag["bt"] = bt
                old_bt = old_diag.get("bt")
                if (old_bt is True and bt is False) or (old_bt is False and bt is True):
                    car = p.get("car") or "przypisany samochód"
                    message = "Połączono z samochodem" if bt else "Rozłączono z samochodem"
                    self.record("bluetooth", f"{message}: {car}", i)
                    dirty = True
                if r and r["data"].get("near_gate") is True and old_diag.get("reason") != diag["reason"] and not diag["open_requested"]:
                    dirty = self.record("decision", diag["reason"], i) or dirty
                if timer is None:
                    self.disconnect_timers.pop(i,None)
                else:
                    self.disconnect_timers[i] = timer
                self.diagnostics[i] = diag
                if locked != p.get("locked",True):
                    p["locked"] = locked
                    self.record("lock", "Aktywowano blokadę indywidualną" if locked else "Zresetowano blokadę indywidualną", i)
                    dirty = True
                if diag["open_requested"]:
                    target = self.settings["gate"]
                    button = self.hass.states.get(target)
                    if not impulse_ready(target, button.state if button else None, self.sample_gate(), self.gate_samples,
                                         number(r["data"].get("gps_age_s")), time.monotonic()-r["at"], self.settings["max_age"]):
                        self.record("error", "Impuls anulowany – nieaktualny raport, niepewny stan bramy lub niedostępny przycisk", i)
                        diag["reason"] = "Impuls anulowany – brak bezpiecznych warunków"
                        dirty = True
                        continue
                    self.guard = new_guard(i, p["name"], time.time())
                    self.cycle_seen = False
                    self.record("lock", "Zarezerwowano pojedynczy impuls", i)
                    # Persist both locks BEFORE any possible physical action.
                    await self.save()
                    button = self.hass.states.get(target)
                    if not impulse_ready(target, button.state if button else None, self.sample_gate(), self.gate_samples,
                                         number(r["data"].get("gps_age_s")), time.monotonic()-r["at"], self.settings["max_age"]):
                        self.guard = {}
                        self.record("error", "Impuls anulowany – warunki zmieniły się przed wysłaniem", i)
                        diag["reason"] = "Impuls anulowany – warunki zmieniły się"
                        await self.save()
                        continue
                    try:
                        await self.hass.services.async_call("button", "press", {"entity_id": target}, blocking=True)
                        p["last_open_command"] = time.time()
                        self.record("gate", "Wysłano impuls otwierający", i)
                        diag["reason"] = "Wysłano impuls – oczekiwanie na reakcję"
                    except Exception:
                        self.record("error", "Błąd wywołania przycisku; nie ponawiam impulsu", i)
                        diag["reason"] = "Błąd wywołania przycisku"
                    dirty = True
            if dirty:
                await self.save()
            self.changed()

def manager(hass):
    return hass.data.get(DOMAIN, {}).get("manager")

async def async_setup(hass, config):
    hass.data.setdefault(DOMAIN, {})
    hass.http.register_view(PairView())
    hass.http.register_view(ReportView())
    hass.http.register_view(ConfigView())
    hass.http.register_view(StatusView())
    hass.http.register_view(UnpairView())
    websocket_api.async_register_command(hass, ws_manage)
    panel_file = Path(__file__).parent / "frontend" / "panel.js"
    version = await hass.async_add_executor_job(
        lambda: json.loads((Path(__file__).parent / "manifest.json").read_text(encoding="utf-8"))["version"])
    panel_url = "/smart_gate_panel_" + version.replace(".", "_") + ".js"
    await hass.http.async_register_static_paths([StaticPathConfig(panel_url, str(panel_file), False)])
    hass.data[DOMAIN]["panel_url"] = panel_url
    return True

async def async_setup_entry(hass, entry):
    m = Manager(hass, entry)
    await m.load()
    hass.data[DOMAIN]["manager"] = m
    await hass.config_entries.async_forward_entry_setups(entry, PLATFORMS)
    await panel_custom.async_register_panel(hass, frontend_url_path="smart-gate", webcomponent_name="smart-gate-panel", sidebar_title="Smart Gate", sidebar_icon="mdi:gate", module_url=hass.data[DOMAIN]["panel_url"], require_admin=True)
    entry.async_on_unload(hass.bus.async_listen("state_changed", m.gate_event))
    entry.async_on_unload(async_track_time_interval(hass, m.tick, timedelta(seconds=1)))
    return True

async def async_unload_entry(hass, entry):
    if not await hass.config_entries.async_unload_platforms(entry, PLATFORMS):
        return False
    frontend.async_remove_panel(hass, "smart-gate")
    hass.data[DOMAIN].pop("manager", None)
    return True

async def read_json(request):
    raw = await asyncio.wait_for(request.content.readexactly(request.content_length), timeout=5) if request.content_length is not None and 0 < request.content_length <= 4096 else None
    if raw is None:
        raise ValueError("Nieprawidłowy rozmiar")
    data = json.loads(raw)
    if not isinstance(data, dict):
        raise ValueError("Nieprawidłowy JSON")
    return data

class PairView(HomeAssistantView):
    url = "/api/smart_gate/pair"
    name = "api:smart_gate:pair"
    requires_auth = False

    async def post(self, request):
        m = manager(request.app[KEY_HASS])
        if m is None:
            return api_response({"error":"not_ready"}, 503)
        if not m.pair_limiter.allow(request.remote or "unknown"):
            return web.json_response({}, status=429, headers={"Retry-After": "60", "Cache-Control": "no-store"})
        try:
            data = await read_json(request)
            code = normalize_code(data.get("code"))
        except (ValueError, UnicodeError, asyncio.IncompleteReadError, TimeoutError):
            return api_response({"error":"invalid_code"}, 400)
        async with m.lock:
            old_pending = dict(m.pending)
            item = consume(m.pending, code, vault=m.vault)
            if not item:
                return api_response({"error":"invalid_code"}, 403)
            i, token = secrets.token_hex(16), new_secret()
            m.phones[i] = {"name": item["name"], "enabled": True, "hash": digest(token), "source": "app", "locked": True}
            m.record("admin", "Sparowano telefon", i)
            try:
                await m.save()
            except Exception:
                m.phones.pop(i, None)
                m.pending = old_pending
                return api_response({"error":"storage_failed"}, 503)
            session = m.start_session(i)
            result = {"id": i, "token": token, **m.mobile_config(session)}
            m.changed()
        return api_response(result)

def api_response(data, status=200):
    return web.json_response(data, status=status, headers={"Cache-Control":"no-store"})

def authenticated_phone(m, request):
    i = request.headers.get("X-Smart-Gate-Id", "")
    key = request.headers.get("X-Smart-Gate-Key", "")
    if len(i) != 32 or not 1 <= len(key) <= 100:
        return None
    p = m.phones.get(i)
    if p and p.get("source") == "app" and p["enabled"] and secrets.compare_digest(p["hash"], digest(key)):
        return i
    return None

class StatusView(HomeAssistantView):
    """Read-only credential check, independent of GPS and report sessions."""
    url = "/api/smart_gate/status"
    name = "api:smart_gate:status"
    requires_auth = False

    async def post(self, request):
        m = manager(request.app[KEY_HASS])
        if m is None:
            return api_response({"error": "not_ready"}, 503)
        i = request.headers.get("X-Smart-Gate-Id", "")
        key = request.headers.get("X-Smart-Gate-Key", "")
        async with m.lock:
            state = pairing_status(m.phones, i, key)
            if state == "invalid":
                return api_response({"error": "pairing_invalid"}, 403)
            if state == "blocked":
                return api_response({"pairing": state})
            payload = mobile_status_payload(
                m.phones[i], m.settings, m.gate_state.state, bool(m.guard),
                m.diagnostics.get(i), m.fresh(i), time.time())
            payload["zones_configured"] = all(m.geofence(k) is not None for k in ("zone", "zone_reset", "zone_home")) and m.settings["zone"] != m.settings["zone_reset"]
            remaining = lock_reset_remaining(
                payload["locked"], payload["report_fresh"], payload["zones_configured"],
                m.reports.get(i, {}).get("data"), m.disconnect_timers.get(i),
                time.monotonic(), m.settings.get("bt_reset_seconds", 120))
            if remaining is not None:
                payload["lock_reset_remaining_s"] = remaining
            return api_response(payload)


class UnpairView(HomeAssistantView):
    """A phone may revoke only its own credential, even while blocked."""
    url = "/api/smart_gate/unpair"
    name = "api:smart_gate:unpair"
    requires_auth = False

    async def post(self, request):
        hass = request.app[KEY_HASS]
        m = manager(hass)
        if m is None:
            return api_response({"error": "not_ready"}, 503)
        i = request.headers.get("X-Smart-Gate-Id", "")
        key = request.headers.get("X-Smart-Gate-Key", "")
        async with m.lock:
            if pairing_status(m.phones, i, key) == "invalid":
                return api_response({"error": "pairing_invalid"}, 403)
            p = m.phones.pop(i)
            old_history = list(m.history)
            m.record("admin", "Telefon sam unieważnił parowanie", i, p["name"])
            try:
                await m.save()
            except Exception:
                m.phones[i] = p
                m.history = old_history
                return api_response({"error": "storage_failed"}, 503)
            m.sessions.pop(i, None)
            m.reports.pop(i, None)
            m.disconnect_timers.pop(i, None)
            m.diagnostics.pop(i, None)
            m.decision_times = {k:v for k,v in m.decision_times.items() if k[0] != i}
            m.changed()
            registry = er.async_get(hass)
            devices = dr.async_get(hass)
            device = devices.async_get_device(identifiers={(DOMAIN, i)})
            if device:
                for entity in er.async_entries_for_device(registry, device.id, include_disabled_entities=True):
                    if entity.platform == DOMAIN:
                        registry.async_remove(entity.entity_id)
                devices.async_remove_device(device.id)
        return api_response({"pairing": "removed"})


class ConfigView(HomeAssistantView):
    url = "/api/smart_gate/config"
    name = "api:smart_gate:config"
    requires_auth = False

    async def post(self, request):
        m = manager(request.app[KEY_HASS])
        if m is None:
            return api_response({"error":"not_ready"}, 503)
        async with m.lock:
            i = authenticated_phone(m, request)
            if i is None:
                return api_response({"error":"access_denied"}, 403)
            old = m.sessions.get(i)
            if old and getattr(old, "started", 0) + 1 > time.monotonic():
                return api_response({"error":"rate_limited"}, 429)
            session = m.start_session(i)
            session.started = time.monotonic()
            m.changed()
            return api_response(m.mobile_config(session))

class ReportView(HomeAssistantView):
    url = "/api/smart_gate/report"
    name = "api:smart_gate:report"
    requires_auth = False

    async def post(self, request):
        m = manager(request.app[KEY_HASS])
        if m is None:
            return api_response({"error":"not_ready"}, 503)
        if authenticated_phone(m, request) is None:
            return api_response({"error":"access_denied"}, 403)
        try:
            envelope = await read_json(request)
            if set(envelope) != {"session","sequence","sent_at","config_revision","data"}:
                raise ValueError("Nieprawidłowy format raportu v2")
            data = validate_report(envelope["data"])
        except (ValueError, UnicodeError, asyncio.IncompleteReadError, TimeoutError, OverflowError):
            return api_response({"error":"invalid_report"}, 400)
        async with m.lock:
            i = authenticated_phone(m, request)
            if i is None:
                return api_response({"error":"access_denied"}, 403)
            session = m.sessions.get(i)
            if session is None:
                return api_response({"error":"session_required"}, 409)
            config = m.mobile_config(session)
            wall, mono = time.time(), time.monotonic()
            problem = session.check(envelope, config["config_revision"], wall, mono, m.settings["max_age"])
            if problem:
                return api_response({"error":problem, **(config if problem == "config_changed" else {})}, 429 if problem == "rate_limited" else 409)
            if "gps_age_s" in data and data["gps_age_s"] is not None:
                data["gps_age_s"] += max(0, wall-envelope["sent_at"])
            session.accept(envelope["sequence"], mono)
            m.reports[i] = {"data":data, "at":mono, "wall":wall, "revision":config["config_revision"]}
            m.changed()
            return api_response(config)

async def invitation_response(m, code, item):
    payload = json.dumps({"v":1,"url":m.settings["base"],"code":code}, separators=(",", ":"))
    def render():
        out = io.BytesIO()
        qrcode.make(payload, image_factory=qrcode.image.svg.SvgPathImage).save(out)
        return base64.b64encode(out.getvalue()).decode()
    qr = None
    try:
        qr = await m.hass.async_add_executor_job(render)
    except Exception as exc:
        _LOGGER.warning("Smart Gate: QR rendering failed (%s); manual code is available", type(exc).__name__)
    return {"qr":qr,"code":code,"name":item["name"],"url":m.settings["base"],"invite_id":item["id"],"expires_at":item["expires"],"expires_in":max(0,item["expires"]-time.time())}

@websocket_api.websocket_command({vol.Required("type"): "smart_gate/manage", vol.Required("action"): vol.In(["list","settings","pair","revoke_pair","enable","remove","add_companion","reset_lock","companion_devices","show_pair","replace_pair","history","clear_history","reset_global","pause","phone_details"]), vol.Optional("name"): str, vol.Optional("enabled"): bool, vol.Optional("base"): str, vol.Optional("gate"): str, vol.Optional("zone"): str, vol.Optional("zone_reset"): str, vol.Optional("zone_home"): str, vol.Optional("interval"): vol.In([1,2,5]), vol.Optional("duration"): vol.In(DURATIONS), vol.Optional("gate_state_entity"): str, vol.Optional("closed_state"): str, vol.Optional("min_speed"): vol.Coerce(float), vol.Optional("max_accuracy"): vol.Coerce(float), vol.Optional("max_age"): vol.Coerce(float), vol.Optional("tracker"): str, vol.Optional("bluetooth"): str, vol.Optional("mac"): str, vol.Optional("device_id"): str, vol.Optional("sensor_1"): str, vol.Optional("sensor_2"): str, vol.Optional("position_closed"): vol.In(PAIRS), vol.Optional("position_middle"): vol.In(PAIRS), vol.Optional("position_open"): vol.In(PAIRS), vol.Optional("automation_enabled"): bool, vol.Optional("test_mode"): bool, vol.Optional("bt_reset_seconds"): vol.All(int, vol.Range(min=10,max=3600)), vol.Optional("history_days"): vol.In([7,14,30,90]), vol.Optional("confirmed"): bool, vol.Optional("display_name"): str, vol.Optional("car"): str})
@websocket_api.require_admin
@websocket_api.async_response
async def ws_manage(hass, connection, msg):
    m = manager(hass)
    if m is None:
        connection.send_error(msg["id"], "not_ready", "Smart Gate nie jest gotowy")
        return
    action = msg["action"]
    try:
        async with m.lock:
            if action == "list":
                result = m.public()
            elif action == "pause":
                m.settings["automation_enabled"] = False
                m.record("admin", "Wyłączono automatykę globalną", actor=connection.user.name)
                await m.save()
                m.changed()
                result = m.public()
            elif action == "history":
                result = prune_history(m.history, time.time(), m.settings["history_days"])
            elif action == "clear_history":
                m.history = []
                m.decision_times.clear()
                m.record("admin", "Wyczyszczono historię", actor=connection.user.name)
                await m.save()
                result = m.history
            elif action == "reset_global":
                if m.settings["automation_enabled"] or not msg.get("confirmed") or m.sample_gate() != "closed":
                    raise ValueError("Wyłącz automatykę i fizycznie potwierdź zamknięcie bramy.")
                m.guard = {}
                m.cycle_seen = False
                m.record("admin", "Ręcznie zwolniono blokadę globalną", actor=connection.user.name)
                await m.save()
                result = m.public()
            elif action == "companion_devices":
                result = discover(hass)
            elif action == "settings":
                base = valid_base(msg["base"])
                gate = msg.get("gate", "")
                if gate and (not gate.startswith(("cover.", "switch.", "button.", "script.")) or hass.states.get(gate) is None):
                    raise ValueError("Nieprawidłowa encja bramy")
                zones = {k:msg.get(k,m.settings[k]) for k in ("zone","zone_reset","zone_home")}
                for k, value in zones.items():
                    if not value.startswith("zone.") or hass.states.get(value) is None:
                        raise ValueError("Wybierz istniejącą strefę: " + k)
                if zones["zone"] == zones["zone_reset"]:
                    raise ValueError("Strefa bramy i bezpieczeństwa muszą być różne")
                state_entity = msg.get("gate_state_entity",m.settings["gate_state_entity"])
                if state_entity and hass.states.get(state_entity) is None:
                    raise ValueError("Nieprawidłowy czujnik stanu bramy")
                closed = msg.get("closed_state",m.settings["closed_state"]).strip()
                if not closed or closed in ("unknown","unavailable"):
                    raise ValueError("Nieprawidłowy stan zamknięcia")
                values = {k:msg.get(k,m.settings[k]) for k in ("min_speed","max_accuracy","max_age")}
                for k, low, high in (("min_speed",0.1,50),("max_accuracy",1,100),("max_age",1,60)):
                    if not low <= values[k] <= high:
                        raise ValueError("Nieprawidłowy próg: " + k)
                extra = {k:msg.get(k,m.settings[k]) for k in DEFAULTS}
                for k in ("sensor_1", "sensor_2"):
                    if not extra[k].startswith("binary_sensor.") or hass.states.get(extra[k]) is None:
                        raise ValueError("Wybierz istniejący czujnik: " + k)
                if not valid_mapping(extra):
                    raise ValueError("Wybierz dwa różne czujniki i trzy różne kombinacje ON/OFF")
                if msg.get("test_mode"):
                    raise ValueError("Tryb testowy został usunięty. Odśwież panel Smart Gate.")
                if extra["automation_enabled"] and (not gate.startswith("button.") or not msg.get("confirmed")):
                    raise ValueError("Włączenie automatyki wymaga przycisku impulsowego, sprawdzenia zabezpieczeń i potwierdzenia zaufania do telefonów")
                if extra["automation_enabled"]:
                    states = [hass.states.get(extra[k]) for k in ("sensor_1", "sensor_2")]
                    button = hass.states.get(gate)
                    if position(extra, *(s.state if s else None for s in states)) != "closed" or not button or button.state in ("unknown", "unavailable"):
                        raise ValueError("Przed włączeniem automatyki potwierdź całkowite zamknięcie bramy i dostępność przycisku")
                if m.guard and (any(extra[k] != m.settings[k] for k in ("sensor_1","sensor_2","position_closed","position_middle","position_open")) or gate != m.settings["gate"]):
                    raise ValueError("Najpierw bezpiecznie zwolnij blokadę globalną")
                new = {**m.settings,"base":base,"gate":gate,**zones,"interval":msg.get("interval",2),"gate_state_entity":state_entity,"closed_state":closed,**values,**extra}
                if any(new[k] != m.settings[k] for k in ("sensor_1","sensor_2","position_closed","position_middle","position_open")):
                    m.gate_state = GateState()
                    m.gate_samples.clear()
                    m.cycle_seen = False
                if any(new[k] != m.settings[k] for k in new if k != "history_days"):
                    for p in m.phones.values():
                        p["locked"] = True
                    m.disconnect_timers.clear()
                    m.reports.clear()
                    m.sessions.clear()
                    m.diagnostics.clear()
                if new != m.settings:
                    m.record("admin", "Zmieniono konfigurację Smart Gate", actor=connection.user.name)
                old_settings = m.settings
                m.settings = new
                try:
                    await m.save()
                except Exception:
                    m.settings = {**old_settings, "automation_enabled": False}
                    raise ValueError("Nie zapisano konfiguracji. Automatyka wyłączona w pamięci; sprawdź logi HA.") from None
                m.changed()
                result = m.public()
            elif action == "add_companion":
                tracker, bluetooth, mac = msg.get("tracker",""), msg.get("bluetooth",""), msg.get("mac","").strip().upper()
                device = validate_selection(discover(hass), msg.get("device_id",""), tracker, bluetooth, mac)
                name = (msg.get("name") or device["name"]).strip()[:80]
                if not name:
                    raise ValueError("Podaj nazwę telefonu")
                if any(p.get("tracker") == tracker for p in m.phones.values()):
                    raise ValueError("Ten lokalizator został już dodany")
                i = secrets.token_hex(16)
                m.phones[i] = {"name":name,"enabled":True,"source":"companion","locked":True,"tracker":tracker,"bluetooth":bluetooth,"mac":mac,"companion_device_id":device["id"]}
                m.record("admin", "Dodano telefon Companion", i, actor=connection.user.name)
                await m.save()
                m.changed()
                result = m.public()
            elif action in ("pair", "show_pair", "replace_pair"):
                if not m.settings["base"]:
                    raise ValueError("Najpierw zapisz zewnętrzny adres HTTPS w sekcji Konfiguracja.")
                valid_base(m.settings["base"])
                old_pending = dict(m.pending)
                if action == "show_pair":
                    code, item = reveal(m.pending, msg.get("name",""), m.vault)
                elif action == "replace_pair":
                    code, item = replace_code(m.pending, msg.get("name",""), m.vault)
                else:
                    name = msg.get("name","").strip()
                    if not 1 <= len(name) <= 80:
                        raise ValueError("Wpisz nazwę telefonu (1–80 znaków).")
                    code, item = issue(m.pending, name, msg.get("duration",3600), vault=m.vault)
                if action != "show_pair":
                    try:
                        await m.save()
                    except Exception as exc:
                        m.pending = old_pending
                        _LOGGER.error("Smart Gate: invitation storage failed (%s)", type(exc).__name__)
                        raise ValueError("Nie udało się zapisać zaproszenia. Sprawdź logi HA.") from None
                result = await invitation_response(m, code, item)
            elif action == "revoke_pair":
                old_pending = dict(m.pending)
                if not revoke(m.pending, msg.get("name", "")):
                    raise ValueError("Kod nie istnieje lub został wykorzystany")
                try:
                    await m.save()
                except Exception:
                    m.pending = old_pending
                    raise ValueError("Nie udało się zapisać unieważnienia. Sprawdź logi HA.") from None
                result = m.public()
            else:
                phone_id = msg.get("name", "")
                p = m.phones.get(phone_id)
                if not p:
                    raise ValueError("Nieznany telefon")
                if action == "phone_details":
                    name = msg.get("display_name", "").strip()
                    car = msg.get("car", "").strip()
                    if not 1 <= len(name) <= 80 or len(car) > 80:
                        raise ValueError("Nieprawidłowa nazwa użytkownika lub samochodu")
                    p.update(name=name, car=car)
                    m.record("admin", "Zmieniono dane użytkownika", phone_id, actor=connection.user.name)
                    await m.save()
                    m.changed()
                    connection.send_result(msg["id"], m.public())
                    return
                if action == "enable":
                    p["enabled"] = msg["enabled"]
                    p["locked"] = True
                elif action == "reset_lock":
                    if not p["enabled"]:
                        raise ValueError("Telefon jest zablokowany")
                    p["locked"] = False
                else:
                    m.phones.pop(phone_id)
                    m.decision_times = {k:v for k,v in m.decision_times.items() if k[0] != phone_id}
                m.record("admin", {"enable":"Włączono telefon" if p.get("enabled") else "Wyłączono telefon", "reset_lock":"Ręcznie zwolniono blokadę indywidualną", "remove":"Usunięto telefon"}[action], phone_id, p["name"], connection.user.name)
                m.reports.pop(phone_id, None)
                if action in ("enable","remove"):
                    m.sessions.pop(phone_id,None)
                m.disconnect_timers.pop(phone_id,None)
                m.diagnostics.pop(phone_id,None)
                await m.save()
                m.changed()
                if action == "remove":
                    registry = er.async_get(hass)
                    devices = dr.async_get(hass)
                    device = devices.async_get_device(identifiers={(DOMAIN, phone_id)})
                    if device:
                        for entity in er.async_entries_for_device(registry, device.id, include_disabled_entities=True):
                            if entity.platform == DOMAIN:
                                registry.async_remove(entity.entity_id)
                        devices.async_remove_device(device.id)
                result = m.public()
        connection.send_result(msg["id"], result)
    except (ValueError, KeyError) as exc:
        connection.send_error(msg["id"], "invalid", str(exc))
