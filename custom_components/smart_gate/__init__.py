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
        self.settings = {"base": "", "gate": "", "zone": "zone.home", "zone_reset": "", "zone_home": "zone.home", "interval": 2}
        self.pending = {}
        self.pair_limiter = PairLimiter()
        self.reports = {}
        self.lock = asyncio.Lock()

    async def load(self):
        data = await self.store.async_load() or {}
        self.phones = data.get("phones", {})
        self.settings.update(data.get("settings", {}))
        self.pending = {k:v for k,v in data.get("pending", {}).items() if v["expires"] > time.time()}

    async def save(self):
        await self.store.async_save({"phones": self.phones, "settings": self.settings, "pending": self.pending})

    def changed(self):
        async_dispatcher_send(self.hass, SIGNAL)

    def public(self):
        return {"settings": self.settings, "pending": [dict(v) for v in self.pending.values() if v["expires"] > time.time()], "phones": [dict(id=i, name=p["name"], enabled=p["enabled"], online=self.fresh(i), report=self.reports.get(i, {}).get("data") if self.fresh(i) else None) for i,p in self.phones.items()]}

    def fresh(self, i):
        return bool(self.phones.get(i, {}).get("enabled") and i in self.reports and time.monotonic()-self.reports[i]["at"] <= 10)

    def geofence(self, key):
        zone_id = self.settings.get(key)
        zone = self.hass.states.get(zone_id) if zone_id else None
        if zone is not None and all(k in zone.attributes for k in ("latitude", "longitude", "radius")):
            return {k:zone.attributes[k] for k in ("latitude", "longitude", "radius")}
        return None

    @callback
    def tick(self, now):
        expired = [i for i, r in self.reports.items() if time.monotonic()-r["at"] > 10]
        for i in expired:
            self.reports.pop(i, None)
        if expired:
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
    await panel_custom.async_register_panel(hass, frontend_url_path="smart-gate", webcomponent_name="smart-gate-panel", sidebar_title="Smart Gate", sidebar_icon="mdi:gate", module_url="/smart_gate_panel.js?v=030", require_admin=True)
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
            m.phones[i] = {"name": item["name"], "enabled": True, "hash": digest(token)}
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
        if not p or not p["enabled"] or not secrets.compare_digest(p["hash"], digest(key)):
            return web.json_response({}, status=403)
        try:
            data = validate_report(await read_json(request))
        except (ValueError, UnicodeError, asyncio.IncompleteReadError, TimeoutError):
            return web.json_response({}, status=400)
        p = m.phones.get(i)
        if not p or not p["enabled"] or not secrets.compare_digest(p["hash"], digest(key)):
            return web.json_response({}, status=403)
        previous = m.reports.get(i)
        if previous and time.monotonic() - previous["at"] < 0.5:
            return web.json_response({}, status=429)
        m.reports[i] = {"data": data, "at": time.monotonic(), "wall": time.time()}
        m.changed()
        geofences = {"gate": m.geofence("zone"), "reset": m.geofence("zone_reset"), "home": m.geofence("zone_home")}
        return web.json_response({"interval": m.settings["interval"], "geofence": geofences["gate"], "geofences": geofences, "test_mode": True}, headers={"Cache-Control":"no-store"})

@websocket_api.websocket_command({vol.Required("type"): "smart_gate/manage", vol.Required("action"): vol.In(["list","settings","pair","revoke_pair","enable","remove"]), vol.Optional("name"): str, vol.Optional("enabled"): bool, vol.Optional("base"): str, vol.Optional("gate"): str, vol.Optional("zone"): str, vol.Optional("zone_reset"): str, vol.Optional("zone_home"): str, vol.Optional("interval"): vol.In([1,2,5]), vol.Optional("duration"): vol.In(DURATIONS)})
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
                m.settings = {"base":base,"gate":gate,**zones,"interval":msg.get("interval",2)}
                await m.save()
                result = m.public()
            elif action == "pair":
                name = msg.get("name", "").strip()
                if not 1 <= len(name) <= 80 or not m.settings["base"]:
                    raise ValueError("Ustaw adres HTTPS i nazwę telefonu")
                duration = msg.get("duration", 3600)
                code, item = issue(m.pending, name, duration)
                payload = json.dumps({"v":1,"url":m.settings["base"],"code":code}, separators=(",", ":"))
                def render():
                    out = io.BytesIO()
                    qrcode.make(payload, image_factory=qrcode.image.svg.SvgPathImage).save(out)
                    return base64.b64encode(out.getvalue()).decode()
                try:
                    qr = await hass.async_add_executor_job(render)
                    await m.save()
                except Exception:
                    revoke(m.pending, item["id"])
                    raise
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
                else:
                    m.phones.pop(phone_id)
                m.reports.pop(phone_id, None)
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
