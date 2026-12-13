"""Offline regression tests for automatic gateway contract drift issue filing."""

from __future__ import annotations

import importlib.util
from pathlib import Path
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / ".github/scripts/report_gateway_contract_drift.py"
WORKFLOW = ROOT / ".github/workflows/gateway-contract-sync.yml"


def load_module():
    spec = importlib.util.spec_from_file_location("report_gateway_contract_drift", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


def write_junit_xml(results_dir: Path, class_name: str, failures: list[tuple[str, str]] | None = None) -> None:
    failures = failures or []
    cases = []
    if not failures:
        cases.append(f'  <testcase name="passingTest" classname="{class_name}" time="0.01"/>')
    else:
        for test_name, message in failures:
            escaped = (
                message.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace('"', "&quot;")
            )
            cases.append(
                f'  <testcase name="{test_name}" classname="{class_name}" time="0.02">\n'
                f'    <failure message="java.lang.AssertionError: {escaped}" type="java.lang.AssertionError">'
                f"{escaped}</failure>\n"
                f"  </testcase>"
            )
    xml = (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        f'<testsuite name="{class_name}" tests="{max(1, len(failures))}" failures="{len(failures)}" errors="0">\n'
        + "\n".join(cases)
        + "\n</testsuite>\n"
    )
    (results_dir / f"TEST-{class_name}.xml").write_text(xml, encoding="utf-8")


class FakeGitHubClient:
    def __init__(self, initial_issues: list[dict] | None = None) -> None:
        self.issues: list[dict] = list(initial_issues or [])
        self.created: list[dict] = []
        self.updated: list[dict] = []
        self.comments: list[tuple[int, str]] = []
        self.closed: list[int] = []
        self._next_number = max((int(i["number"]) for i in self.issues), default=2099) + 1

    def list_open_issues(self) -> list[dict]:
        return [i for i in self.issues if i.get("state", "open") == "open"]

    def create_issue(self, title: str, body: str, labels: list[str]) -> dict:
        issue = {
            "number": self._next_number,
            "title": title,
            "body": body,
            "labels": labels,
            "state": "open",
            "html_url": f"https://github.com/Hy4ri/hermes-mobile/issues/{self._next_number}",
        }
        self._next_number += 1
        self.issues.append(issue)
        self.created.append(issue)
        return issue

    def update_issue(self, number: int, title: str, body: str) -> dict:
        for issue in self.issues:
            if int(issue["number"]) == number:
                issue["title"] = title
                issue["body"] = body
                self.updated.append(dict(issue))
                return issue
        raise AssertionError(f"issue #{number} not found")

    def comment_issue(self, number: int, body: str) -> None:
        self.comments.append((number, body))

    def close_issue(self, number: int) -> None:
        for issue in self.issues:
            if int(issue["number"]) == number:
                issue["state"] = "closed"
                self.closed.append(number)
                return
        raise AssertionError(f"issue #{number} not found")


class ReportGatewayContractDriftTest(unittest.TestCase):
    def setUp(self):
        self.mod = load_module()
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.results = self.root / "results"
        self.results.mkdir()
        self.source = self.root / "SOURCE"
        self.source.write_text(
            "repo: NousResearch/hermes-agent\n"
            "ref: main\n"
            "sha: 1234567890abcdef1234567890abcdef12345678\n"
            "date: 2026-12-13\n",
            encoding="utf-8",
        )

    def seed_all_passing(self):
        for cls in self.mod.EXPECTED_CLASSES:
            write_junit_xml(self.results, cls)

    def test_opens_one_issue_per_failing_category_and_deduplicates_repeat_runs(self):
        self.seed_all_passing()
        write_junit_xml(
            self.results,
            "com.m57.hermescontrol.data.ws.GatewayCommandContractTest",
            [("everyRefusedUpstreamCommandAndAliasIsHandledOrBlocked", "/newcmd -> RpcDispatch (4001)")],
        )
        write_junit_xml(
            self.results,
            "com.m57.hermescontrol.data.remote.GatewayRestContractTest",
            [("everyRetrofitEndpointMatchesBackendRestRoutes", "GET /api/foo missing")],
        )

        client = FakeGitHubClient()
        code, lines = self.mod.sync_drift_issues(
            self.results, self.source, client, run_url="https://github.com/Hy4ri/hermes-mobile/actions/runs/1"
        )
        self.assertEqual(code, 0, lines)
        self.assertEqual(len(client.created), 2)
        self.assertEqual(client.updated, [])
        self.assertEqual(client.closed, [])
        self.assertIn("<!-- gateway-contract-drift:slash-commands -->", client.created[0]["body"])
        self.assertIn("1234567890ab", client.created[0]["title"])
        self.assertEqual(client.created[0]["labels"], ["bug", "ci", "networking"])

        # Re-running with identical failures must be a no-op (no duplicate issues, no spam comments).
        code2, _ = self.mod.sync_drift_issues(
            self.results, self.source, client, run_url="https://github.com/Hy4ri/hermes-mobile/actions/runs/2"
        )
        self.assertEqual(code2, 0)
        self.assertEqual(len(client.created), 2)
        self.assertEqual(client.updated, [])
        self.assertEqual(client.comments, [])

    def test_updates_existing_issue_when_failures_change_and_closes_when_resolved(self):
        self.seed_all_passing()
        write_junit_xml(
            self.results,
            "com.m57.hermescontrol.data.ws.GatewayCommandContractTest",
            [("everyRefusedUpstreamCommandAndAliasIsHandledOrBlocked", "/cmd-a -> 4001")],
        )
        client = FakeGitHubClient()
        self.assertEqual(self.mod.sync_drift_issues(self.results, self.source, client)[0], 0)
        issue_num = client.created[0]["number"]

        # New failure added on next sync -> updates issue body and posts comment.
        write_junit_xml(
            self.results,
            "com.m57.hermescontrol.data.ws.GatewayCommandContractTest",
            [("everyRefusedUpstreamCommandAndAliasIsHandledOrBlocked", "/cmd-a -> 4001\n/cmd-b -> 4001")],
        )
        self.assertEqual(self.mod.sync_drift_issues(self.results, self.source, client)[0], 0)
        self.assertEqual(len(client.created), 1)
        self.assertEqual(len(client.updated), 1)
        self.assertIn("/cmd-b", client.updated[0]["body"])
        self.assertEqual(len(client.comments), 1)
        self.assertEqual(client.comments[0][0], issue_num)

        # Drift resolved -> comments and closes issue automatically.
        self.seed_all_passing()
        self.assertEqual(self.mod.sync_drift_issues(self.results, self.source, client)[0], 0)
        self.assertEqual(client.closed, [issue_num])
        self.assertEqual(len(client.comments), 2)
        self.assertIn("Resolved", client.comments[1][1])

    def test_fails_closed_without_mutating_issues_when_suite_report_is_missing(self):
        # Only write 4 of the 5 expected suites (simulating compile error or partial crash).
        for cls in sorted(self.mod.EXPECTED_CLASSES)[:-1]:
            write_junit_xml(self.results, cls)

        existing = [
            {
                "number": 2100,
                "state": "open",
                "title": "[Contract Drift] existing",
                "body": "<!-- gateway-contract-drift:rest-routes -->",
            }
        ]
        client = FakeGitHubClient(initial_issues=existing)
        code, lines = self.mod.sync_drift_issues(self.results, self.source, client)
        self.assertEqual(code, 1)
        self.assertIn("Missing JUnit XML reports", lines[0])
        self.assertEqual(client.created, [])
        self.assertEqual(client.updated, [])
        self.assertEqual(client.closed, [])

    def test_workflow_grants_issues_write_and_invokes_reporter(self):
        text = WORKFLOW.read_text(encoding="utf-8")
        self.assertIn("issues: write", text)
        self.assertIn("report_gateway_contract_drift.py", text)


if __name__ == "__main__":
    unittest.main()
