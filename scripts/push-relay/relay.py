#!/usr/bin/env python3
"""Self-hosted UnifiedPush relay bridge for hermes-mobile-app-connector.

Accepts `POST /notify` from `hermes-mobile-app-connector` (authenticated with
`Authorization: Bearer <install_key>`) and forwards the encrypted JSON envelope
verbatim to UnifiedPush endpoints registered by Hermes Mobile (`POST /register`).

Only SHA-256(install_key) is stored on disk; raw install keys and preview keys
are never persisted or logged.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import secrets
import sys
import threading
import time
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit

MAX_BODY_BYTES = 64 * 1024
FORWARD_TIMEOUT_SECS = 10.0
FORWARD_RETRY_DELAYS = (0.25, 0.75)
LOOPBACK_HOSTS = frozenset({"127.0.0.1", "localhost", "::1"})


class _NoRedirectHandler(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def install_id_for_key(install_key: str) -> str:
    return hashlib.sha256(install_key.encode("utf-8")).hexdigest()


def is_allowed_endpoint(url: str) -> bool:
    if not isinstance(url, str):
        return False
    cleaned = url.strip()
    if not cleaned or any(ch.isspace() or ord(ch) < 0x20 or ord(ch) == 0x7F for ch in cleaned):
        return False
    parts = urlsplit(cleaned)
    scheme = parts.scheme.lower()
    host = (parts.hostname or "").lower()
    if not host or parts.username or parts.password:
        return False
    if scheme == "https":
        return True
    return scheme == "http" and host in LOOPBACK_HOSTS


class RegistrationStore:
    """Thread-safe JSON file store mapping install_id -> {device_id: endpoint_url}."""

    def __init__(self, path: Path) -> None:
        self._path = path
        self._lock = threading.Lock()
        self._data: dict[str, dict[str, str]] = {}
        self._load()

    def _load(self) -> None:
        if not self._path.exists():
            return
        try:
            raw = json.loads(self._path.read_text(encoding="utf-8"))
            if isinstance(raw, dict):
                self._data = {
                    str(k): {str(dk): str(dv) for dk, dv in v.items() if isinstance(dv, str)}
                    for k, v in raw.items()
                    if isinstance(v, dict)
                }
        except (OSError, ValueError):
            self._data = {}

    def _save(self) -> None:
        self._path.parent.mkdir(parents=True, exist_ok=True)
        tmp = self._path.with_name(f".{self._path.name}.{os.getpid()}.{secrets.token_hex(4)}.tmp")
        fd = os.open(tmp, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as handle:
                json.dump(self._data, handle, sort_keys=True)
                handle.write("\n")
                handle.flush()
                os.fsync(handle.fileno())
            os.replace(tmp, self._path)
        except Exception:
            try:
                os.unlink(tmp)
            except OSError:
                pass
            raise

    def register(self, install_id: str, device_id: str, endpoint: str) -> None:
        with self._lock:
            devices = self._data.setdefault(install_id, {})
            devices[device_id] = endpoint
            self._save()

    def unregister(self, install_id: str, device_id: str) -> bool:
        with self._lock:
            devices = self._data.get(install_id)
            if not devices or device_id not in devices:
                return False
            del devices[device_id]
            if not devices:
                del self._data[install_id]
            self._save()
            return True

    def endpoints_for(self, install_id: str) -> list[tuple[str, str]]:
        with self._lock:
            return list(self._data.get(install_id, {}).items())


def forward_to_unifiedpush(endpoint: str, payload: bytes, timeout: float = FORWARD_TIMEOUT_SECS) -> tuple[bool, int]:
    req = urllib.request.Request(
        endpoint,
        data=payload,
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    opener = urllib.request.build_opener(_NoRedirectHandler())
    try:
        with opener.open(req, timeout=timeout) as resp:
            return 200 <= resp.status < 300, resp.status
    except urllib.error.HTTPError as exc:
        return False, exc.code
    except Exception:
        return False, 0


def _is_retryable_forward_failure(code: int) -> bool:
    return code == 0 or code == 429 or code >= 500


def forward_with_retry(
    forwarder,
    endpoint: str,
    payload: bytes,
    retry_delays: tuple[float, ...] = FORWARD_RETRY_DELAYS,
    sleep_fn=time.sleep,
) -> tuple[bool, int]:
    ok, code = forwarder(endpoint, payload)
    if ok or not _is_retryable_forward_failure(code):
        return ok, code
    for delay in retry_delays:
        sleep_fn(delay)
        ok, code = forwarder(endpoint, payload)
        if ok or not _is_retryable_forward_failure(code):
            return ok, code
    return ok, code


def make_handler(
    store: RegistrationStore,
    forwarder=forward_to_unifiedpush,
    retry_delays: tuple[float, ...] = FORWARD_RETRY_DELAYS,
    sleep_fn=time.sleep,
):
    class RelayHandler(BaseHTTPRequestHandler):
        def log_message(self, fmt: str, *args) -> None:
            sys.stderr.write(f"[push-relay] {self.address_string()} - {fmt % args}\n")

        def _send_json(self, status: int, body: dict) -> None:
            encoded = json.dumps(body).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(encoded)))
            self.end_headers()
            self.wfile.write(encoded)

        def _bearer_install_id(self) -> str | None:
            auth = self.headers.get("Authorization", "")
            if not auth.startswith("Bearer "):
                return None
            key = auth[len("Bearer "):].strip()
            if len(key) < 32 or len(key) > 256:
                return None
            return install_id_for_key(key)

        def _read_body(self) -> bytes | None:
            length_raw = self.headers.get("Content-Length")
            try:
                length = int(length_raw) if length_raw is not None else 0
            except ValueError:
                self._send_json(400, {"error": "invalid content-length"})
                return None
            if length < 0 or length > MAX_BODY_BYTES:
                self._send_json(413, {"error": "payload too large"})
                return None
            return self.rfile.read(length)

        def do_GET(self) -> None:
            if self.path == "/health":
                self._send_json(200, {"ok": True})
                return
            self._send_json(404, {"error": "not found"})

        def do_POST(self) -> None:
            install_id = self._bearer_install_id()
            if install_id is None:
                self._send_json(401, {"error": "missing or invalid install key"})
                return
            raw = self._read_body()
            if raw is None:
                return

            if self.path == "/register":
                try:
                    body = json.loads(raw.decode("utf-8"))
                except (UnicodeDecodeError, ValueError):
                    self._send_json(400, {"error": "invalid json"})
                    return
                if not isinstance(body, dict):
                    self._send_json(400, {"error": "json object required"})
                    return
                endpoint = body.get("endpoint")
                device_id = body.get("device_id")
                if not isinstance(device_id, str) or not device_id.strip():
                    self._send_json(400, {"error": "device_id required"})
                    return
                if not is_allowed_endpoint(endpoint):
                    self._send_json(400, {"error": "invalid endpoint url"})
                    return
                store.register(install_id, device_id.strip(), endpoint.strip())
                self._send_json(200, {"status": "registered", "install_id": install_id})
                return

            if self.path == "/notify":
                endpoints = store.endpoints_for(install_id)
                if not endpoints:
                    self._send_json(200, {"status": "ok", "delivered": 0, "failed": 0})
                    return
                delivered = 0
                failed = 0
                for device_id, endpoint in endpoints:
                    ok, code = forward_with_retry(
                        forwarder,
                        endpoint,
                        raw,
                        retry_delays=retry_delays,
                        sleep_fn=sleep_fn,
                    )
                    if ok:
                        delivered += 1
                    else:
                        failed += 1
                        if code in (404, 410):
                            store.unregister(install_id, device_id)
                status = "ok" if delivered > 0 else "failed"
                self._send_json(200, {"status": status, "delivered": delivered, "failed": failed})
                return

            self._send_json(404, {"error": "not found"})

        def do_DELETE(self) -> None:
            if self.path != "/register":
                self._send_json(404, {"error": "not found"})
                return
            install_id = self._bearer_install_id()
            if install_id is None:
                self._send_json(401, {"error": "missing or invalid install key"})
                return
            raw = self._read_body()
            if raw is None:
                return
            try:
                body = json.loads(raw.decode("utf-8")) if raw else {}
            except (UnicodeDecodeError, ValueError):
                self._send_json(400, {"error": "invalid json"})
                return
            device_id = body.get("device_id") if isinstance(body, dict) else None
            if not isinstance(device_id, str) or not device_id.strip():
                self._send_json(400, {"error": "device_id required"})
                return
            removed = store.unregister(install_id, device_id.strip())
            self._send_json(200, {"status": "unregistered", "removed": removed})

    return RelayHandler


def main() -> None:
    parser = argparse.ArgumentParser(description="Self-hosted UnifiedPush relay for Hermes Mobile.")
    parser.add_argument("--host", default="127.0.0.1", help="Bind host (default: 127.0.0.1)")
    parser.add_argument("--port", type=int, default=8787, help="Bind port (default: 8787)")
    parser.add_argument(
        "--state",
        type=Path,
        default=Path.home() / ".config" / "hermes-push-relay" / "registrations.json",
        help="Path to registrations JSON file (mode 0600)",
    )
    args = parser.parse_args()
    store = RegistrationStore(args.state)
    server = ThreadingHTTPServer((args.host, args.port), make_handler(store))
    sys.stderr.write(f"[push-relay] listening on http://{args.host}:{args.port} (state={args.state})\n")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
