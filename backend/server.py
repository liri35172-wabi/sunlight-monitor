#!/usr/bin/env python3
"""Minimal self-hosted, single-tenant-per-bearer-token sunlight state relay."""
from __future__ import annotations

from datetime import date
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import hashlib
from contextlib import contextmanager
import hmac
import json
import math
import os
from pathlib import Path
import sqlite3

PATH = "/v1/sunlight/state"
MAX_BODY = 16 * 1024


def merge_sampling_logs(local: list, incoming: list) -> list:
    """Union by timestamp (incoming wins), newest first, capped at 20."""
    by_time = {}
    for entry in list(local) + list(incoming):
        if isinstance(entry, dict) and isinstance(entry.get("timestamp"), int):
            by_time[entry["timestamp"]] = entry
    return sorted(by_time.values(), key=lambda e: e["timestamp"], reverse=True)[:20]


def parse_sampling_logs(value: object) -> list:
    if value is None:
        return []
    if not isinstance(value, list):
        raise ValueError("samplingLogs must be an array")
    logs = []
    for item in value[:20]:
        if not isinstance(item, dict):
            raise ValueError("samplingLogs entries must be objects")
        timestamp = item.get("timestamp")
        if isinstance(timestamp, bool) or not isinstance(timestamp, int) or timestamp <= 0:
            raise ValueError("samplingLogs timestamp must be a positive integer")
        source = item.get("source", "自动")
        if not isinstance(source, str) or not source or len(source) > 20:
            raise ValueError("samplingLogs source must be a short string")
        for flag in ("interactive", "timedOut", "sensorAvailable", "wakeRetried"):
            if flag in item and not isinstance(item[flag], bool):
                raise ValueError(f"samplingLogs {flag} must be boolean")
        lux = item.get("lux")
        if lux is not None:
            if isinstance(lux, bool) or not isinstance(lux, (int, float)):
                raise ValueError("samplingLogs lux must be a number or null")
            try:
                lux = float(lux)
            except (OverflowError, ValueError):
                raise ValueError("samplingLogs lux must be finite") from None
            if not math.isfinite(lux) or lux < 0:
                raise ValueError("samplingLogs lux must be finite")
        logs.append({
            "timestamp": timestamp,
            "source": source,
            "interactive": bool(item.get("interactive", False)),
            "lux": lux,
            "timedOut": bool(item.get("timedOut", False)),
            "sensorAvailable": bool(item.get("sensorAvailable", True)),
            "wakeRetried": bool(item.get("wakeRetried", False)),
        })
    return merge_sampling_logs([], logs)


def validate_state(value: object) -> dict:
    if not isinstance(value, dict):
        raise ValueError("JSON body must be an object")
    required = ("day", "sunlightSeconds", "goalMinutes", "thresholdLux", "latestLux", "updatedAt")
    if any(key not in value for key in required):
        raise ValueError("missing required state field")
    try:
        day = date.fromisoformat(value["day"])
    except (TypeError, ValueError):
        raise ValueError("day must be an ISO-8601 date") from None
    if day.isoformat() != value["day"]:
        raise ValueError("day must be an ISO-8601 date")

    def integer(name: str, minimum: int = 0, maximum: int = (1 << 63) - 1) -> int:
        item = value[name]
        if isinstance(item, bool) or not isinstance(item, int) or item < minimum or item > maximum:
            raise ValueError(f"{name} must be an integer between {minimum} and {maximum}")
        return item

    def number(name: str, optional: bool = False):
        item = value.get(name)
        if item is None and optional:
            return None
        if isinstance(item, bool) or not isinstance(item, (int, float)):
            raise ValueError(f"{name} must be a finite non-negative number" + (" or null" if optional else ""))
        try:
            result = float(item)
        except (OverflowError, ValueError):
            result = math.inf
        if not math.isfinite(result) or result < 0:
            raise ValueError(f"{name} must be a finite non-negative number" + (" or null" if optional else ""))
        return result

    uvi = number("uvi", optional=True)
    sunrise = value.get("sunrise")
    sunset = value.get("sunset")
    if sunrise is not None and not isinstance(sunrise, str):
        raise ValueError("sunrise must be a string or null")
    if sunset is not None and not isinstance(sunset, str):
        raise ValueError("sunset must be a string or null")
    sample_interval = value.get("samplingIntervalMinutes", 15)
    if isinstance(sample_interval, bool) or sample_interval not in (3, 5, 15):
        raise ValueError("samplingIntervalMinutes must be 3, 5, or 15")
    screen_off_wake = value.get("screenOffWakeEnabled", False)
    if not isinstance(screen_off_wake, bool):
        raise ValueError("screenOffWakeEnabled must be boolean")
    uv_reminder = value.get("uvReminderEnabled", True)
    if not isinstance(uv_reminder, bool):
        raise ValueError("uvReminderEnabled must be boolean")
    daylight_mode = value.get("daylightMode", "ADULT")
    if not isinstance(daylight_mode, str) or daylight_mode not in ("ADULT", "CHILD"):
        raise ValueError("daylightMode must be ADULT or CHILD")
    sampling_logs = parse_sampling_logs(value.get("samplingLogs", []))
    return {
        "day": day.isoformat(),
        "sunlightSeconds": integer("sunlightSeconds"),
        "goalMinutes": integer("goalMinutes", 1, (1 << 31) - 1),
        "thresholdLux": integer("thresholdLux", 0, (1 << 31) - 1),
        "latestLux": number("latestLux"),
        "uvi": uvi,
        "sunrise": sunrise,
        "sunset": sunset,
        "updatedAt": integer("updatedAt"),
        "sunlightAt": integer("sunlightAt") if "sunlightAt" in value else integer("updatedAt"),
        "luxAt": integer("luxAt") if "luxAt" in value else integer("updatedAt"),
        "weatherAt": integer("weatherAt") if "weatherAt" in value else integer("updatedAt"),
        "settingsAt": integer("settingsAt") if "settingsAt" in value else integer("updatedAt"),
        "samplingIntervalMinutes": sample_interval,
        "screenOffWakeEnabled": screen_off_wake,
        "uvReminderEnabled": uv_reminder,
        "samplingLogs": sampling_logs,
        "effectiveDaylightSeconds": integer("effectiveDaylightSeconds") if "effectiveDaylightSeconds" in value else 0,
        "brightSeconds": integer("brightSeconds") if "brightSeconds" in value else 0,
        "effectiveAt": integer("effectiveAt") if "effectiveAt" in value else integer("updatedAt"),
        "daylightMode": daylight_mode,
    }


def merge_state(existing: dict | None, incoming: dict, source: str = "CLOUD") -> dict:
    """Merge light, weather and settings independently; sunlight never regresses within a day."""
    incoming = validate_state(incoming)
    if existing is None:
        return incoming
    existing = validate_state(existing)
    if source not in {"WATCH", "MOBILE", "CLOUD"}:
        source = "CLOUD"
    same_day = incoming["day"] == existing["day"]
    incoming_newer_day = incoming["day"] > existing["day"]
    chosen_day = incoming["day"] if incoming_newer_day else existing["day"]
    # Preserve older payload fields when they are not authoritative for the incoming source.
    result = dict(existing)
    result["day"] = chosen_day
    if same_day:
        result["sunlightSeconds"] = max(existing["sunlightSeconds"], incoming["sunlightSeconds"])
        result["effectiveDaylightSeconds"] = max(existing.get("effectiveDaylightSeconds", 0), incoming["effectiveDaylightSeconds"])
        result["brightSeconds"] = max(existing.get("brightSeconds", 0), incoming["brightSeconds"])
        if source == "WATCH" and incoming["luxAt"] >= existing["luxAt"]:
            result["latestLux"] = incoming["latestLux"]
            result["luxAt"] = incoming["luxAt"]
        elif source == "CLOUD" and incoming["luxAt"] > existing["luxAt"]:
            result["latestLux"] = incoming["latestLux"]
            result["luxAt"] = incoming["luxAt"]
        if source in {"MOBILE", "CLOUD"} and incoming["weatherAt"] >= existing["weatherAt"]:
            for key in ("uvi", "sunrise", "sunset"):
                result[key] = incoming[key]
            result["weatherAt"] = incoming["weatherAt"]
    elif incoming_newer_day:
        result["sunlightSeconds"] = incoming["sunlightSeconds"]
        result["effectiveDaylightSeconds"] = incoming["effectiveDaylightSeconds"]
        result["brightSeconds"] = incoming["brightSeconds"]
        if source == "WATCH":
            result["latestLux"] = incoming["latestLux"]
            result["luxAt"] = incoming["luxAt"]
        if source in {"MOBILE", "CLOUD"}:
            for key in ("uvi", "sunrise", "sunset"):
                result[key] = incoming[key]
            result["weatherAt"] = incoming["weatherAt"]
    if incoming["settingsAt"] > existing["settingsAt"]:
        result["goalMinutes"] = incoming["goalMinutes"]
        result["daylightMode"] = incoming["daylightMode"]
        result["thresholdLux"] = incoming["thresholdLux"]
        result["samplingIntervalMinutes"] = incoming["samplingIntervalMinutes"]
        result["screenOffWakeEnabled"] = incoming["screenOffWakeEnabled"]
        result["uvReminderEnabled"] = incoming["uvReminderEnabled"]
        result["settingsAt"] = incoming["settingsAt"]
    result["samplingLogs"] = merge_sampling_logs(existing["samplingLogs"], incoming["samplingLogs"])
    result["effectiveAt"] = max(existing.get("effectiveAt", existing["updatedAt"]), incoming["effectiveAt"])
    result["sunlightAt"] = max(existing["sunlightAt"], incoming["sunlightAt"])
    result["updatedAt"] = max(existing["updatedAt"], incoming["updatedAt"])
    return result


def create_server(token: str, db_path: str, host: str = "127.0.0.1", port: int = 8080):
    if not token or len(token) < 32:
        raise ValueError("SUNLIGHT_BEARER_TOKEN must contain at least 32 characters")
    db = str(Path(db_path).expanduser())
    Path(db).parent.mkdir(parents=True, exist_ok=True)

    @contextmanager
    def database():
        conn = sqlite3.connect(db, timeout=5)
        try:
            with conn:
                yield conn
        finally:
            conn.close()

    with database() as conn:
        conn.execute("PRAGMA journal_mode=WAL")
        conn.execute("CREATE TABLE IF NOT EXISTS sunlight_state (tenant TEXT PRIMARY KEY, updated_at INTEGER NOT NULL, payload TEXT NOT NULL)")
    try:
        os.chmod(db, 0o600)
    except OSError:
        pass

    class Handler(BaseHTTPRequestHandler):
        server_version = "SunlightRelay/1.0"

        def log_message(self, fmt, *args):
            # Do not log headers, credentials, or state payloads.
            super().log_message(fmt, *args)

        def _reply(self, status: int, payload: dict):
            raw = json.dumps(payload, separators=(",", ":"), allow_nan=False).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(raw)

        def _authorized_tenant(self):
            supplied = self.headers.get("Authorization", "")
            prefix = "Bearer "
            if not supplied.startswith(prefix) or not hmac.compare_digest(supplied[len(prefix):], token):
                self._reply(401, {"error": "unauthorized"})
                return None
            return hashlib.sha256(token.encode("utf-8")).hexdigest()

        def do_GET(self):
            if self.path != PATH:
                self._reply(404, {"error": "not_found"})
                return
            tenant = self._authorized_tenant()
            if tenant is None:
                return
            with database() as conn:
                row = conn.execute("SELECT payload FROM sunlight_state WHERE tenant=?", (tenant,)).fetchone()
            if row is None:
                self._reply(404, {"error": "state_not_found"})
            else:
                self._reply(200, json.loads(row[0]))

        def do_PUT(self):
            if self.path != PATH:
                self._reply(404, {"error": "not_found"})
                return
            tenant = self._authorized_tenant()
            if tenant is None:
                return
            try:
                length = int(self.headers.get("Content-Length", "-1"))
                if length < 0 or length > MAX_BODY:
                    self._reply(413, {"error": "invalid_body_size"})
                    return
                raw = self.rfile.read(length)
                payload = json.loads(raw.decode("utf-8"))
                source = payload.get("source", "CLOUD") if isinstance(payload, dict) else "CLOUD"
                incoming = validate_state(payload)
            except (UnicodeDecodeError, json.JSONDecodeError, ValueError) as exc:
                self._reply(400, {"error": "invalid_state", "message": str(exc)[:160]})
                return
            with database() as conn:
                conn.execute("BEGIN IMMEDIATE")
                row = conn.execute("SELECT payload FROM sunlight_state WHERE tenant=?", (tenant,)).fetchone()
                existing = json.loads(row[0]) if row else None
                merged = merge_state(existing, incoming, source)
                payload = json.dumps(merged, separators=(",", ":"), allow_nan=False)
                conn.execute("INSERT INTO sunlight_state(tenant,updated_at,payload) VALUES(?,?,?) ON CONFLICT(tenant) DO UPDATE SET updated_at=excluded.updated_at,payload=excluded.payload",
                             (tenant, merged["updatedAt"], payload))
            self._reply(200, merged)

        def do_POST(self):
            self._reply(405, {"error": "method_not_allowed"})

        def do_DELETE(self):
            self._reply(405, {"error": "method_not_allowed"})

    return ThreadingHTTPServer((host, port), Handler)


def main():
    token = os.environ.get("SUNLIGHT_BEARER_TOKEN", "")
    host = os.environ.get("SUNLIGHT_HOST", "127.0.0.1")
    port = int(os.environ.get("SUNLIGHT_PORT", "8080"))
    db = os.environ.get("SUNLIGHT_DB_PATH", "./data/sunlight.sqlite3")
    server = create_server(token, db, host, port)
    print(f"Sunlight relay listening on {host}:{port}; database={db}", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
