"""Smart Gate: pairing and private telemetry prototype. No gate actuation."""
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
from .protocol import digest, new_secret, valid_base, validate_report
from .pairing import DURATIONS, PairLimiter, issue, consume, revoke, normalize_code
from .logic import number, in_zone, bluetooth_connected, evaluate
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
        self.store = Store(hass, 1, DOMAIN)
        self.phones = {}
        self.settings = {"base": "", "gate": "", "zone": "zone.home", "zone_reset": "", "zone_home": "zone.home", "interval": 2, "gate_state_entity": "", "closed_state": "closed", "min_speed": 3.0, "max_accuracy": 25.0, "max_age": 15.0}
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
        self.pending = {k:v for k,v in data.get("pending", {}).items() if v["expires"] > time.time()}

    async def save(self):
        await self.store.async_save({"phones": self.phones, "settings": self.settings, "pending": self.pending})

    def changed(self):
        async_dispatcher_send(self.hass, SIGNAL)

    def public(self):
        return {"settings": self.settings, "pending": [dict(v) for v in self.pending.values() if v["expires"] > time.time()], "phones": [dict(id=i, name=p["name"], enabled=p["enabled"], source=p.get("source","app"), locked=p.get("locked",True), last_simulated_open=p.get("last_simulated_open"), tracker=p.get("tracker"), bluetooth=p.get("bluetooth"), mac=p.get("mac"), diagnostics=self.diagnostics.get(i), online=self.fresh(i), report=self.reports.get(i, {}).get("data") if self.fresh(i) else None) for i,p in self.phones.items()]}

    def fresh(self, i):
        return bool(self.phones.get(i, {}).get("enabled") and i in self.reports and time.monotonic()-self.reports[i]["at"] <= self.settings["max_age"])

    def geofence(self, key):
        zone_id = self.settings.get(key)
        zone = self.hass.states.get(zone_id) if zone_id else None
        if zone is not None and all(k in zone.attributes for k in ("latitude", "longitude", "radius")):
            return {k:zone.attributes[k] for k in ("latitude", "longitude", "radius")}
        return None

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
        if age < 0 or age > self.settings["max_age"]:
            return None
        return {"data": data, "at": mono, "wall": stamp}

    async def tick(self, now):
        async with self.lock:
            mono, wall = time.monotonic(), time.time()
            state = self.hass.states.get(self.settings["gate_state_entity"]) if self.settings["gate_state_entity"] else None
            zones_valid = all(self.geofence(k) is not None for k in ("zone","zone_reset","zone_home")) and self.settings["zone"] != self.settings["zone_reset"]
            settings = dict(self.settings, zones_valid=zones_valid)
            dirty = False
            for i, p in list(self.phones.items()):
                if p.get("source") == "companion":
                    report = self.companion_report(p,wall,mono) if p.get("enabled") else None
                    if report is None:
                        self.reports.pop(i,None)
                    else:
                        self.reports[i] = report
                r = self.reports.get(i)
                elapsed = mono-r["at"] if r else 0
                if r and elapsed > self.settings["max_age"]:
                    self.reports.pop(i,None)
                    r = None
                locked, timer, diag = evaluate(p, r["data"] if r else None, elapsed, settings, state.state if state else None, mono, self.disconnect_timers.get(i))
                if timer is None:
                    self.disconnect_timers.pop(i,None)
                else:
                    self.disconnect_timers[i] = timer
                self.diagnostics[i] = diag
                if locked != p.get("locked",True):
                    p["locked"] = locked
                    dirty = True
                if diag["simulated_open"]:
                    p["last_simulated_open"] = wall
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
    websocket_api.async_register_command(hass, ws_manage)
    await hass.http.async_register_static_paths([StaticPathConfig("/smart_gate_panel.js", str(Path(__file__).parent / "frontend" / "panel.js"), False)])
    return True

async def async_setup_entry(hass, entry):
    m = Manager(hass, entry)
    await m.load()
    hass.data[DOMAIN]["manager"] = m
    await hass.config_entries.async_forward_entry_setups(entry, PLATFORMS)
    await panel_custom.async_register_panel(hass, frontend_url_path="smart-gate", webcomponent_name="smart-gate-panel", sidebar_title="Smart Gate", sidebar_icon="mdi:gate", module_url="/smart_gate_panel.js?v=042", require_admin=True)
    entry.async_on_unload(async_track_time_interval(hass, m.tick, timedelta(seconds=2)))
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
            return web.json_response({}, status=503)
        if not m.pair_limiter.allow(request.remote or "unknown"):
            return web.json_response({}, status=429, headers={"Retry-After": "60", "Cache-Control": "no-store"})
        try:
            data = await read_json(request)
            code = normalize_code(data.get("code"))
        except (ValueError, UnicodeError, asyncio.IncompleteReadError, TimeoutError):
            return web.json_response({}, status=400)
        async with m.lock:
            item = consume(m.pending, code)
            if not item:
                return web.json_response({}, status=403)
            i, token = secrets.token_hex(16), new_secret()
            m.phones[i] = {"name": item["name"], "enabled": True, "hash": digest(token), "source": "app", "locked": True}
            try:
                await m.save()
            except Exception:
                m.phones.pop(i, None)
                m.pending[digest(code)] = item
                raise
            m.changed()
        return web.json_response({"id": i, "token": token, "interval": m.settings["interval"], "privacy": "local_geofence", "test_mode": True}, headers={"Cache-Control":"no-store"})

class ReportView(HomeAssistantView):
    url = "/api/smart_gate/report"
    name = "api:smart_gate:report"
    requires_auth = False

    async def post(self, request):
        m = manager(request.app[KEY_HASS])
        if m is None:
            return web.json_response({}, status=503)
        i, key = request.headers.get("X-Smart-Gate-Id", ""), request.headers.get("X-Smart-Gate-Key", "")
        if len(i) != 32 or len(key) > 100:
            return web.json_response({}, status=403)
        p = m.phones.get(i)
        if not p or p.get("source") != "app" or not p["enabled"] or not secrets.compare_digest(p["hash"], digest(key)):
            return web.json_response({}, status=403)
        try:
            data = validate_report(await read_json(request))
        except (ValueError, UnicodeError, asyncio.IncompleteReadError, TimeoutError):
            return web.json_response({}, status=400)
        p = m.phones.get(i)
        if not p or p.get("source") != "app" or not p["enabled"] or not secrets.compare_digest(p["hash"], digest(key)):
            return web.json_response({}, status=403)
        previous = m.reports.get(i)
        if previous and time.monotonic() - previous["at"] < 0.5:
            return web.json_response({}, status=429)
        m.reports[i] = {"data": data, "at": time.monotonic(), "wall": time.time()}
        m.changed()
        geofences = {"gate": m.geofence("zone"), "reset": m.geofence("zone_reset"), "home": m.geofence("zone_home")}
        return web.json_response({"interval": m.settings["interval"], "geofence": geofences["gate"], "geofences": geofences, "thresholds": {k:m.settings[k] for k in ("min_speed","max_accuracy","max_age")}, "test_mode": True}, headers={"Cache-Control":"no-store"})

@websocket_api.websocket_command({vol.Required("type"): "smart_gate/manage", vol.Required("action"): vol.In(["list","settings","pair","revoke_pair","enable","remove","add_companion","reset_lock","companion_devices"]), vol.Optional("name"): str, vol.Optional("enabled"): bool, vol.Optional("base"): str, vol.Optional("gate"): str, vol.Optional("zone"): str, vol.Optional("zone_reset"): str, vol.Optional("zone_home"): str, vol.Optional("interval"): vol.In([1,2,5]), vol.Optional("duration"): vol.In(DURATIONS), vol.Optional("gate_state_entity"): str, vol.Optional("closed_state"): str, vol.Optional("min_speed"): vol.Coerce(float), vol.Optional("max_accuracy"): vol.Coerce(float), vol.Optional("max_age"): vol.Coerce(float), vol.Optional("tracker"): str, vol.Optional("bluetooth"): str, vol.Optional("mac"): str, vol.Optional("device_id"): str})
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
                new = {"base":base,"gate":gate,**zones,"interval":msg.get("interval",2),"gate_state_entity":state_entity,"closed_state":closed,**values}
                if new != m.settings:
                    for p in m.phones.values():
                        p["locked"] = True
                    m.disconnect_timers.clear()
                    m.reports.clear()
                    m.diagnostics.clear()
                m.settings = new
                await m.save()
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
                await m.save()
                m.changed()
                result = m.public()
            elif action == "pair":
                name = msg.get("name", "").strip()
                if not 1 <= len(name) <= 80:
                    raise ValueError("Wpisz nazwę telefonu (1–80 znaków).")
                if not m.settings["base"]:
                    raise ValueError("Najpierw zapisz zewnętrzny adres HTTPS w sekcji Konfiguracja.")
                valid_base(m.settings["base"])
                duration = msg.get("duration", 3600)
                code, item = issue(m.pending, name, duration)
                payload = json.dumps({"v":1,"url":m.settings["base"],"code":code}, separators=(",", ":"))
                def render():
                    out = io.BytesIO()
                    qrcode.make(payload, image_factory=qrcode.image.svg.SvgPathImage).save(out)
                    return base64.b64encode(out.getvalue()).decode()
                try:
                    await m.save()
                except Exception as exc:
                    revoke(m.pending, item["id"])
                    _LOGGER.error("Smart Gate: invitation storage failed (%s)", type(exc).__name__)
                    raise ValueError("Nie udało się zapisać zaproszenia. Sprawdź logi Home Assistant.") from None
                qr = None
                try:
                    qr = await hass.async_add_executor_job(render)
                except Exception as exc:
                    _LOGGER.warning("Smart Gate: QR rendering failed (%s); manual code is available", type(exc).__name__)
                result = {"qr":qr, "payload":payload, "code":code, "url":m.settings["base"], "invite_id":item["id"], "expires_at":item["expires"], "expires_in":duration}
            elif action == "revoke_pair":
                if not revoke(m.pending, msg.get("name", "")):
                    raise ValueError("Kod nie istnieje lub został wykorzystany")
                await m.save()
                result = m.public()
            else:
                phone_id = msg.get("name", "")
                p = m.phones.get(phone_id)
                if not p:
                    raise ValueError("Nieznany telefon")
                if action == "enable":
                    p["enabled"] = msg["enabled"]
                    p["locked"] = True
                elif action == "reset_lock":
                    if not p["enabled"]:
                        raise ValueError("Telefon jest zablokowany")
                    p["locked"] = False
                else:
                    m.phones.pop(phone_id)
                m.reports.pop(phone_id, None)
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
