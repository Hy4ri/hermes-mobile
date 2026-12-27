#!/usr/bin/env python3
"""Unit tests for the self-hosted UnifiedPush relay bridge."""
from __future__ import annotations

import json
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer
from pathlib import Path

from relay import RegistrationStore, install_id_for_key, make_handler

TEST_INSTALL_KEY = "a" * 43


class RelayBridgeTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.state_path = Path(self.tmp.name) / "registrations.json"
        self.store = RegistrationStore(self.state_path)
        self.forwarded: list[tuple[str, bytes]] = []
        self.forward_responses: list[tuple[bool, int]] = []
        self.forward_response = (True, 200)
        self.sleeps: list[float] = []

        def fake_forwarder(endpoint: str, payload: bytes) -> tuple[bool, int]:
            self.forwarded.append((endpoint, payload))
            if self.forward_responses:
                return self.forward_responses.pop(0)
            return self.forward_response

        self.server = ThreadingHTTPServer(
            ("127.0.0.1", 0),
            make_handler(self.store, fake_forwarder, sleep_fn=self.sleeps.append),
        )
        self.port = self.server.server_address[1]
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()

    def tearDown(self) -> None:
        self.server.shutdown()
        self.server.server_close()
        self.tmp.cleanup()

    def _request(self, method: str, path: str, body: dict | None = None, key: str | None = TEST_INSTALL_KEY):
        headers = {"Content-Type": "application/json"}
        if key is not None:
            headers["Authorization"] = f"Bearer {key}"
        data = json.dumps(body).encode("utf-8") if body is not None else None
        req = urllib.request.Request(
            f"http://127.0.0.1:{self.port}{path}",
            data=data,
            headers=headers,
            method=method,
        )
        with urllib.request.urlopen(req, timeout=5) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8"))

    def test_register_notify_and_unregister(self) -> None:
        status, health = self._request("GET", "/health", key=None)
        self.assertEqual(status, 200)
        self.assertTrue(health["ok"])

        status, reg = self._request(
            "POST",
            "/register",
            {"device_id": "dev-1", "endpoint": "https://ntfy.example.com/up123?up=1"},
        )
        self.assertEqual(status, 200)
        self.assertEqual(reg["install_id"], install_id_for_key(TEST_INSTALL_KEY))

        # Raw install key must never be written to disk
        raw_disk = self.state_path.read_text(encoding="utf-8")
        self.assertNotIn(TEST_INSTALL_KEY, raw_disk)

        envelope = {"title": "Hermes Agent", "body": "New activity.", "kind": "reply", "hermes": {"event_id": "ev1"}}
        status, res = self._request("POST", "/notify", envelope)
        self.assertEqual(status, 200)
        self.assertEqual(res, {"status": "ok", "delivered": 1, "failed": 0})
        self.assertEqual(len(self.forwarded), 1)
        self.assertEqual(self.forwarded[0][0], "https://ntfy.example.com/up123?up=1")
        self.assertEqual(json.loads(self.forwarded[0][1].decode("utf-8")), envelope)

        status, unreg = self._request("DELETE", "/register", {"device_id": "dev-1"})
        self.assertEqual(status, 200)
        self.assertTrue(unreg["removed"])

        status, res_after = self._request("POST", "/notify", envelope)
        self.assertEqual(status, 200)
        self.assertEqual(res_after["delivered"], 0)
        self.assertEqual(len(self.forwarded), 1)

    def test_rejects_short_install_key_and_http_non_loopback_endpoint(self) -> None:
        with self.assertRaises(urllib.error.HTTPError) as ctx:
            self._request("POST", "/register", {"device_id": "dev-1", "endpoint": "https://ntfy.example.com/x"}, key="short")
        self.assertEqual(ctx.exception.code, 401)

        with self.assertRaises(urllib.error.HTTPError) as ctx:
            self._request("POST", "/register", {"device_id": "dev-1", "endpoint": "http://ntfy.example.com/x"})
        self.assertEqual(ctx.exception.code, 400)

    def test_retries_transient_5xx_and_network_errors_with_backoff(self) -> None:
        self._request(
            "POST",
            "/register",
            {"device_id": "dev-1", "endpoint": "https://ntfy.example.com/up-retry?up=1"},
        )
        self.forward_responses = [(False, 503), (False, 0), (True, 200)]
        envelope = {"title": "Hermes", "body": "Retry me", "kind": "reply", "hermes": {"event_id": "ev-retry"}}
        status, res = self._request("POST", "/notify", envelope)
        self.assertEqual(status, 200)
        self.assertEqual(res, {"status": "ok", "delivered": 1, "failed": 0})
        self.assertEqual(len(self.forwarded), 3)
        self.assertEqual(len(self.sleeps), 2)

    def test_does_not_retry_410_and_unregisters_stale_endpoint(self) -> None:
        self._request(
            "POST",
            "/register",
            {"device_id": "dev-gone", "endpoint": "https://ntfy.example.com/up-gone?up=1"},
        )
        self.forward_responses = [(False, 410)]
        envelope = {"title": "Hermes", "body": "Gone", "kind": "reply", "hermes": {"event_id": "ev-gone"}}
        status, res = self._request("POST", "/notify", envelope)
        self.assertEqual(status, 200)
        self.assertEqual(res, {"status": "failed", "delivered": 0, "failed": 1})
        self.assertEqual(len(self.forwarded), 1)
        self.assertEqual(self.sleeps, [])
        self.assertEqual(self.store.endpoints_for(install_id_for_key(TEST_INSTALL_KEY)), [])


if __name__ == "__main__":
    unittest.main()
