"""Offline regression tests for the scheduled gateway contract refresh."""

import importlib.util
import io
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tarfile
import tempfile
import textwrap
import unittest

ROOT = Path(__file__).resolve().parents[2]
WORKFLOW = ROOT / ".github/workflows/gateway-contract-sync.yml"
DEST = "app/src/test/resources/gateway-contract"


def workflow_block(name, next_step):
    text = WORKFLOW.read_text()
    match = re.search(rf"        {name}: \|\n(.*?)(?=\n      {next_step}|\Z)", text, re.DOTALL)
    if not match:
        raise AssertionError(f"missing {name} block")
    return textwrap.dedent(match.group(1))


def make_fake_upstream_tarball(dest_tar: Path, openrpc_text: str, parity_text: str) -> None:
    prefix = "NousResearch-hermes-agent-abcdef"
    routes_py = (
        "from fastapi import APIRouter\nrouter = APIRouter()\n"
        + "".join(f"@router.get('/api/item{i}')\ndef item{i}(): pass\n" for i in range(105))
    )
    controls_py = (
        "class AuthorityConnection:\n"
        "    def handlers(self):\n"
        "        return {\n"
        + "".join(f"            'svc.m{i}': None,\n" for i in range(45))
        + "        }\n"
    )
    fallback_py = (
        "_SESSION_NAMESPACES = ('session.', 'prompt.', 'message.')\n"
        "_SESSION_FALLBACK_ALLOWED = frozenset({'session.active_list'})\n"
        "_PROCESS_GLOBAL = frozenset({'process.stop'})\n"
    )
    files = {
        f"{prefix}/apps/shared/src/gateway-contract.openrpc.json": openrpc_text,
        f"{prefix}/apps/docs/content/en/developer-guide/gateway-command-parity.md": parity_text,
        f"{prefix}/hermes_cli/web_routers/sample.py": routes_py,
        f"{prefix}/gateway/session_controls.py": controls_py,
        f"{prefix}/tui_gateway/ws_legacy_fallback.py": fallback_py,
    }
    with tarfile.open(dest_tar, "w:gz") as tf:
        for rel, content in files.items():
            data = content.encode("utf-8")
            info = tarfile.TarInfo(name=rel)
            info.size = len(data)
            tf.addfile(info, io.BytesIO(data))


class GatewayContractSyncTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.repo = Path(self.temp.name)
        (self.repo / "scripts").mkdir()
        (self.repo / DEST).mkdir(parents=True)
        shutil.copy(ROOT / "scripts/sync-gateway-contract.sh", self.repo / "scripts")
        shutil.copy(ROOT / "scripts/extract-gateway-contract-surfaces.py", self.repo / "scripts")

        self.parity_text = (
            "55 registry commands: 0 control, 55 read, 0 refused.\n\n"
            "| Command | Gateway (`slash.exec`) | Classic CLI | Ink | Desktop | ACP | Notes |\n"
            "|---|---|---|---|---|---|---|\n"
            + "".join(f"| `/cmd{i}` | read | cli | slash.exec | slash.exec | slash.exec |  |\n" for i in range(55))
        )
        self.base_contract = '{"methods":[{"name":"old"}]}\n'
        self.tarball = self.repo / "upstream.tar.gz"
        make_fake_upstream_tarball(self.tarball, self.base_contract, self.parity_text)

        # Seed DEST with the exact output of a prior sync so unchanged refresh produces zero diff.
        (self.repo / DEST / "openrpc.json").write_text(self.base_contract)
        (self.repo / DEST / "command-parity.md").write_text(self.parity_text)
        rest_routes = [
            {
                "method": "GET",
                "path": f"/api/item{i}",
                "normalized_path": f"/api/item{i}",
                "source": "hermes_cli/web_routers/sample.py",
            }
            for i in range(105)
        ]
        rest_routes.sort(key=lambda r: (r["normalized_path"], r["method"], r["source"]))
        (self.repo / DEST / "rest-routes.json").write_text(json.dumps({"routes": rest_routes}, indent=2) + "\n")
        auth_methods = sorted(["profiles.list", *(f"svc.m{i}" for i in range(45))])
        (self.repo / DEST / "authority-ws-methods.json").write_text(
            json.dumps(
                {
                    "methods": auth_methods,
                    "legacy_fallback": {
                        "session_namespaces": ["message.", "prompt.", "session."],
                        "session_fallback_allowed": ["session.active_list"],
                        "process_global": ["process.stop"],
                    },
                },
                indent=2,
            )
            + "\n"
        )
        (self.repo / DEST / "SOURCE").write_text("old provenance\n")

        self.git("init", "-q")
        self.git("add", ".")
        self.git("-c", "user.name=Test", "-c", "user.email=test@example.com", "commit", "-qm", "base")
        bindir = self.repo / "bin"
        bindir.mkdir()
        gh = bindir / "gh"
        gh.write_text(textwrap.dedent('''\
            #!/usr/bin/env bash
            set -eu
            if [[ ${FAIL_SYNC:-} == 1 ]]; then exit 1; fi
            case "$*" in
              *tarball/*) cat "$TARBALL_PATH" ;;
              *commits/*--jq*.commit.committer.date*) echo 2026-11-11T00:00:00Z ;;
              *commits/*--jq*.sha*) echo abcdef ;;
              *) exit 1 ;;
            esac
        '''))
        gh.chmod(0o755)
        self.env = dict(os.environ, PATH=f"{bindir}:{os.environ['PATH']}", TARBALL_PATH=str(self.tarball))

    def git(self, *args):
        return subprocess.run(["git", *args], cwd=self.repo, check=True, text=True, capture_output=True).stdout

    def refresh(self, contract, fail=False):
        make_fake_upstream_tarball(self.tarball, contract + ("\n" if not contract.endswith("\n") else ""), self.parity_text)
        env = dict(self.env, FAIL_SYNC="1" if fail else "0")
        return subprocess.run(
            ["bash", "-eo", "pipefail", "-c", workflow_block("run", "#")],
            cwd=self.repo, env=env, text=True, capture_output=True,
        )

    def test_unchanged_contract_does_not_change_provenance(self):
        result = self.refresh('{"methods":[{"name":"old"}]}')
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.git("status", "--porcelain", "--", DEST), "")

    def test_changed_contract_keeps_matching_provenance(self):
        result = self.refresh('{"methods":[{"name":"new"}]}')
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('"new"', (self.repo / DEST / "openrpc.json").read_text())
        self.assertIn("sha: abcdef", (self.repo / DEST / "SOURCE").read_text())
        self.assertEqual(len(self.git("status", "--porcelain", "--", DEST).splitlines()), 2)

    def test_upstream_error_fails_the_refresh(self):
        result = self.refresh('{"methods":[{"name":"new"}]}', fail=True)
        self.assertNotEqual(result.returncode, 0)

    def test_invalid_contract_fails_the_refresh(self):
        result = self.refresh('{"methods":[]}')
        self.assertNotEqual(result.returncode, 0)

    def test_missing_token_fails_closed(self):
        section = WORKFLOW.read_text().split("- name: Require a token that can trigger PR CI", 1)[1]
        block = textwrap.dedent(section.split("        run: |\n", 1)[1].split("      - name:", 1)[0])
        result = subprocess.run(
            ["bash", "-eo", "pipefail", "-c", block],
            env=dict(os.environ, SYNC_TOKEN=""), text=True, capture_output=True,
        )
        self.assertNotEqual(result.returncode, 0)

    def test_generated_pr_body_passes_template_check(self):
        spec = importlib.util.spec_from_file_location("template", ROOT / ".github/scripts/check_pr_template.py")
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        body = workflow_block("body", r"\Z")
        self.assertEqual(module.validate(body, title="chore: update gateway contract snapshot", base="main"), [])

    def test_extracts_imperative_add_api_route_calls(self):
        spec = importlib.util.spec_from_file_location(
            "extract_surfaces", ROOT / "scripts/extract-gateway-contract-surfaces.py"
        )
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)

        source = textwrap.dedent("""\
            from fastapi import APIRouter
            router = APIRouter()
            prefixed = APIRouter(prefix="/api/chat")

            async def upload_chat_image(): pass
            async def upload_chat_media(): pass
            async def read_item(): pass
            async def dynamic(): pass

            router.add_api_route(
                "/api/chat/image-upload",
                upload_chat_image,
                methods=["POST"],
                route_class_override=object(),
            )
            prefixed.add_api_route(
                path="/media-upload",
                endpoint=upload_chat_media,
                methods=["POST", "PUT"],
            )
            router.add_api_route("/api/default-get", read_item)
            name = "x"
            router.add_api_route(f"/api/plugins/{name}", dynamic, methods=["GET"])
        """)
        py_file = self.repo / "files.py"
        py_file.write_text(source, encoding="utf-8")
        routes = module.extract_routes_from_file(py_file, self.repo)
        got = [(r["method"], r["normalized_path"]) for r in routes]
        self.assertEqual(
            got,
            [
                ("POST", "/api/chat/image-upload"),
                ("POST", "/api/chat/media-upload"),
                ("PUT", "/api/chat/media-upload"),
                ("GET", "/api/default-get"),
            ],
        )


if __name__ == "__main__":
    unittest.main()
