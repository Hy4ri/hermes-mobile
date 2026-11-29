#!/usr/bin/env bash
# Run the detached-turn contract against two disposable, authenticated gateway processes.
set -euo pipefail

if (( $# < 1 || $# > 2 )); then
    echo "Usage: $0 /path/to/hermes-agent [git revision]" >&2
    exit 2
fi

agent=$(cd "$1" && pwd)
requested=4b8866474c
if (( $# == 2 )); then requested=$2; fi
revision=$(git -C "$agent" rev-parse --verify "$requested^{commit}")
python=$agent/.venv/bin/python
if [[ -n $(printenv HERMES_PYTHON || true) ]]; then python=$HERMES_PYTHON; fi
test -x "$python" || { echo "Use HERMES_PYTHON or install hermes-agent's test dependencies." >&2; exit 2; }
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
mkdir -p "$scratch/source" "$scratch/isolated-home"
git -C "$agent" archive "$revision" | tar -x -C "$scratch/source"
cd "$scratch/source"
printf 'Gateway under test: %s\n' "$revision"
# Do not inherit API keys, proxy settings or Hermes profile configuration.
env -i "PATH=$PATH" "HOME=$scratch/isolated-home" "TMPDIR=$scratch" \
    PYTHONNOUSERSITE=1 PYTHONUNBUFFERED=1 "$python" - <<'PY'
import asyncio
from contextlib import ExitStack, asynccontextmanager
from http.server import ThreadingHTTPServer
import json
from pathlib import Path
import tempfile
import threading

from tests.gateway.fixtures.local_recovery_probe import Model, child_env, daemon, rpc
from urllib.parse import urlencode
import httpx
from websockets.asyncio.client import connect
import secrets

@asynccontextmanager
async def socket(http):
    # The watcher uses the saved login cookie to obtain a fresh single-use ticket.
    response = await http.post("/api/auth/ws-ticket", json={})
    assert response.status_code == 200, f"Ticket request: HTTP {response.status_code}"
    origin = str(http.base_url).rstrip("/").replace("http:", "ws:")
    query = urlencode({"ticket": response.json()["ticket"]})
    async with connect(f"{origin}/api/ws?{query}", proxy=None) as ws:
        yield ws


async def submit(ws, home, request_id, text):
    created = await rpc(ws, "session.create", request_id=request_id, source="gui", cwd=str(home), toolsets=[])
    assert "result" in created, created
    sid = created["result"]["session_id"]
    accepted = await rpc(ws, "prompt.submit", session_id=sid, submission_id=request_id, text=text)
    assert "result" in accepted, accepted
    ack = accepted["result"]
    assert ack["status"] in ("queued", "started"), ack
    assert ack["ref"]["session_id"] == sid, ack
    return {"session_id": sid, "admission_id": ack["admission_id"], "include_result": True}


async def read_receipt(ws, target):
    reply = await rpc(ws, "prompt.receipt", **target)
    assert "result" in reply, reply
    result = reply["result"]
    assert result["admission_id"] == target["admission_id"], result
    assert result["ref"]["session_id"] == target["session_id"], result
    return result


async def expect_completed(ws, target, text):
    async with asyncio.timeout(30):
        while True:
            result = await read_receipt(ws, target)
            if result["status"] == "terminal":
                assert result["outcome"] == "completed", result
                assert result["result"]["final_response"] == "RECOVERY_ACK_" + text, result
                return
            assert result["status"] in ("queued", "started"), result
            await asyncio.sleep(.2)


async def check(a, b, model_a, model_b):
    async with (
        httpx.AsyncClient(base_url=a[1]["api_origin"], trust_env=False) as http_a,
        httpx.AsyncClient(base_url=b[1]["api_origin"], trust_env=False) as http_b,
    ):
        for http in (http_a, http_b):
            signed_in = await http.post("/auth/password-login", json={
                "provider": "basic", "username": "fixture", "password": "loopback-probe-only",
            })
            assert signed_in.status_code == 200, f"Dashboard login: HTTP {signed_in.status_code}"
        async with socket(http_a) as primary:
            target = await submit(primary, a[0], "phone-turn", "BLOCK_STARTED")
            assert await asyncio.to_thread(model_a.blocked.wait, 30), "Gateway A never reached its model"
        # The original socket is closed. B now has the primary socket, while A's model is still held.
        async with socket(http_b) as selected, socket(http_a) as watcher:
            wrong = await rpc(selected, "prompt.receipt", **target)
            assert "error" in wrong, wrong
            # The watcher never resumes, attaches, submits or replays the turn.
            running = await read_receipt(watcher, target)
            assert running["status"] == "started", running
            b_target = await submit(selected, b[0], "selected-turn", "GATEWAY_B")
            await expect_completed(selected, b_target, "GATEWAY_B")
            model_a.release.set()
            await expect_completed(watcher, target, "BLOCK_STARTED")
    assert len(model_a.requests) == len(model_b.requests) == 1, "A turn was dispatched more than once"
    print("PASS: A survives disconnect; wrong gateway refuses its receipt; B completes normally.")
    print("A's unattached watcher sees started then terminal/completed; one model call on each gateway.")


with tempfile.TemporaryDirectory(prefix="hm-receipt-state-") as state, ExitStack() as stack:
    root = Path.cwd()
    peers, configs = [], []
    for name in ("a", "b"):
        home, user = Path(state) / name, Path(state) / ("user-" + name)
        home.mkdir(mode=0o700)
        user.mkdir()
        model = stack.enter_context(ThreadingHTTPServer(("127.0.0.1", 0), Model))
        model.requests, model.blocked, model.release = [], threading.Event(), threading.Event()
        threading.Thread(target=model.serve_forever, daemon=True).start()
        def close_model(peer=model):
            peer.release.set()
            peer.shutdown()
        stack.callback(close_model)
        url = f"http://127.0.0.1:{model.server_port}/v1"
        (home / "config.yaml").write_text(json.dumps({
            "gateway": {"multiplex_profiles": False},
            "dashboard": {"public_url": f"http://fixture-{name}.test",
                          "basic_auth": {"username": "fixture", "password": "loopback-probe-only",
                                         "secret": secrets.token_hex(32)}},
            "model": {"provider": "custom", "default": "fixture", "base_url": url},
            "auxiliary": {"title_generation": {"enabled": False}}, "platform_toolsets": {"cli": []},
        }))
        env = child_env()
        env.update(HOME=str(user), USERPROFILE=str(user), HERMES_HOME=str(home), PYTHONPATH=str(root),
                   OPENAI_API_KEY="loopback-only", OPENAI_BASE_URL=url, PYTHONUNBUFFERED="1")
        peers.append(model)
        configs.append((home, env))
    a, b = [(home, stack.enter_context(daemon(root, home, env, barrier=False))[1]) for home, env in configs]
    asyncio.run(check(a, b, *peers))
PY
