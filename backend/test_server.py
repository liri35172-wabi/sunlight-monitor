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


if __name__ == "__main__":
    unittest.main()
