import json
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from pathlib import Path

from server import PATH, create_server, merge_state, validate_state

TOKEN = "test-token-" + "x" * 40
STATE = {
    "day": "2026-12-01", "sunlightSeconds": 720, "goalMinutes": 30,
    "thresholdLux": 1800, "latestLux": 2050.5, "uvi": 3.2,
    "sunrise": "06:20", "sunset": "17:10", "updatedAt": 100,
    "sunlightAt": 80, "luxAt": 90, "weatherAt": 95, "settingsAt": 70,
    "samplingIntervalMinutes": 15, "screenOffWakeEnabled": False, "uvReminderEnabled": True,
    "samplingLogs": [{"timestamp": 90, "source": "自动", "interactive": True, "lux": 2050.5, "timedOut": False, "sensorAvailable": True, "wakeRetried": False}],
    "effectiveDaylightSeconds": 0, "brightSeconds": 0, "effectiveAt": 100, "daylightMode": "ADULT",
}


class RelayTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.server = create_server(TOKEN, str(Path(self.tmp.name) / "test.sqlite3"), "127.0.0.1", 0)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.base = f"http://127.0.0.1:{self.server.server_port}"

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=2)
        self.tmp.cleanup()

    def request(self, method, path=PATH, payload=None, token=TOKEN):
        data = None if payload is None else json.dumps(payload).encode()
        headers = {} if token is None else {"Authorization": "Bearer " + token}
        if data is not None:
            headers["Content-Type"] = "application/json"
        req = urllib.request.Request(self.base + path, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=3) as response:
                return response.status, json.loads(response.read())
        except urllib.error.HTTPError as exc:
            with exc:
                return exc.code, json.loads(exc.read())

    def test_client_contract_put_get_round_trip_and_response_fields(self):
        status, written = self.request("PUT", payload=STATE)
        self.assertEqual(status, 200)
        self.assertEqual(set(written), set(STATE))
        status, fetched = self.request("GET")
        self.assertEqual(status, 200)
        self.assertEqual(fetched, STATE)

    def test_newer_state_wins_and_old_put_cannot_regress(self):
        self.request("PUT", payload=STATE)
        newer = dict(STATE, sunlightSeconds=900, updatedAt=200)
        self.request("PUT", payload=newer)
        status, old_put_result = self.request("PUT", payload=dict(STATE, sunlightSeconds=100, updatedAt=150))
        self.assertEqual(status, 200)
        self.assertEqual(old_put_result["sunlightSeconds"], 900)
        self.assertEqual(self.request("GET")[1]["updatedAt"], 200)

    def test_authentication_and_single_instance_access(self):
        self.assertEqual(self.request("GET", token=None)[0], 401)
        self.assertEqual(self.request("GET", token="wrong-" + "y" * 40)[0], 401)
        other = "other-" + "z" * 40
        self.request("PUT", payload=STATE, token=other)
        self.assertEqual(self.request("GET")[0], 404)
        own = dict(STATE, sunlightSeconds=12)
        self.assertEqual(self.request("PUT", payload=own)[0], 200)
        self.assertEqual(self.request("GET")[1], own)
        self.assertEqual(self.request("GET", token=other)[0], 401)

    def test_empty_state_and_bad_payload(self):
        self.assertEqual(self.request("GET")[0], 404)
        self.assertEqual(self.request("PUT", payload=dict(STATE, sunlightSeconds=-1))[0], 400)
        self.assertEqual(self.request("PUT", path="/wrong", payload=STATE)[0], 404)

    def test_merge_and_token_length_validation(self):
        self.assertEqual(merge_state(None, STATE), validate_state(STATE))
        self.assertEqual(merge_state(dict(STATE, updatedAt=101), STATE)["updatedAt"], 101)
        with self.assertRaises(ValueError):
            create_server("short", str(Path(self.tmp.name) / "bad.sqlite3"))

    def test_watch_put_preserves_existing_weather_settings_and_monotonic_sunlight(self):
        first = dict(STATE, sunlightSeconds=900, latestLux=2200.0, updatedAt=200,
                     sunlightAt=200, luxAt=200, weatherAt=95, settingsAt=180)
        self.request("PUT", payload=first)
        watch = dict(STATE, sunlightSeconds=0, latestLux=100.0, uvi=None, sunrise=None, sunset=None,
                     updatedAt=300, sunlightAt=250, luxAt=250, weatherAt=300, settingsAt=100, source="WATCH")
        status, merged = self.request("PUT", payload=watch)
        self.assertEqual(status, 200)
        self.assertEqual(merged["sunlightSeconds"], 900)
        self.assertEqual(merged["latestLux"], 100.0)
        self.assertEqual((merged["uvi"], merged["sunrise"], merged["sunset"]), (3.2, "06:20", "17:10"))
        self.assertEqual((merged["goalMinutes"], merged["thresholdLux"]), (30, 1800))

    def test_mobile_put_updates_weather_without_erasing_watch_light(self):
        first = dict(STATE, sunlightSeconds=1200, latestLux=2400.0, updatedAt=200,
                     sunlightAt=190, luxAt=200, weatherAt=95, settingsAt=70)
        self.request("PUT", payload=first)
        mobile = dict(STATE, sunlightSeconds=0, latestLux=0.0, uvi=6.1, sunrise="06:30", sunset="17:20",
                     updatedAt=300, sunlightAt=100, luxAt=100, weatherAt=300, settingsAt=250,
                     goalMinutes=45, thresholdLux=2000, samplingIntervalMinutes=3,
                     screenOffWakeEnabled=True, source="MOBILE")
        merged = self.request("PUT", payload=mobile)[1]
        self.assertEqual(merged["sunlightSeconds"], 1200)
        self.assertEqual(merged["latestLux"], 2400.0)
        self.assertEqual((merged["uvi"], merged["sunrise"], merged["sunset"]), (6.1, "06:30", "17:20"))
        self.assertEqual((merged["goalMinutes"], merged["thresholdLux"]), (45, 2000))
        self.assertEqual((merged["samplingIntervalMinutes"], merged["screenOffWakeEnabled"]), (3, True))

    def test_sampling_logs_union_dedups_and_old_payload_defaults_empty(self):
        old = dict(STATE)
        del old["samplingLogs"]
        status, written = self.request("PUT", payload=old)
        self.assertEqual(status, 200)
        self.assertEqual(written["samplingLogs"], [])
        first = dict(STATE, samplingLogs=[
            {"timestamp": 200, "source": "自动", "interactive": False, "lux": 100.0, "timedOut": False, "sensorAvailable": True},
            {"timestamp": 100, "source": "自动", "interactive": True, "lux": 50.0, "timedOut": False, "sensorAvailable": True},
        ])
        self.request("PUT", payload=first)
        second = dict(STATE, samplingLogs=[
            {"timestamp": 200, "source": "远程", "interactive": True, "lux": 999.0, "timedOut": False, "sensorAvailable": True},
            {"timestamp": 300, "source": "手动", "interactive": True, "lux": 300.0, "timedOut": False, "sensorAvailable": True},
        ])
        merged = self.request("PUT", payload=second)[1]
        stamps = [e["timestamp"] for e in merged["samplingLogs"]]
        self.assertEqual(stamps, [300, 200, 100])
        self.assertEqual(merged["samplingLogs"][1]["lux"], 999.0)
        big = dict(STATE, samplingLogs=[{"timestamp": i, "source": "自动", "interactive": True, "lux": 1.0, "timedOut": False, "sensorAvailable": True} for i in range(1, 31)])
        merged_big = self.request("PUT", payload=big)[1]
        self.assertLessEqual(len(merged_big["samplingLogs"]), 20)

    def test_day_rollover_replaces_daily_sunlight_without_duplicate_day_keys(self):
        tomorrow = dict(STATE, day="2026-12-02", sunlightSeconds=60, updatedAt=200,
                        sunlightAt=200, luxAt=200, weatherAt=200, settingsAt=100, source="WATCH")
        old = dict(STATE, sunlightSeconds=800, updatedAt=100)
        merged = merge_state(old, tomorrow, "WATCH")
        self.assertEqual(merged["day"], "2026-12-02")
        self.assertEqual(merged["sunlightSeconds"], 60)


if __name__ == "__main__":
    unittest.main()
