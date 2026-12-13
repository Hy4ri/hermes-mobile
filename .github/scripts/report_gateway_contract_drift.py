#!/usr/bin/env python3
"""Open, deduplicate, update, and auto-close GitHub issues on gateway contract drift.

Reads JUnit XML reports produced by the 5 gateway contract suites in
`gateway-contract-sync.yml` and manages one GitHub issue per drift category:

- ws-schema:       GatewayContractTest, GatewayRouteContractTest
- ws-authority:    GatewayAuthoritySurfaceTest
- slash-commands:  GatewayCommandContractTest
- rest-routes:     GatewayRestContractTest

Idempotent across daily runs via hidden HTML markers and content fingerprints.
Fails closed (exit 1, no issue mutations) if any of the 5 test suites did not
produce a JUnit XML report (e.g. compilation failure).
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

CATEGORIES: dict[str, tuple[str, tuple[str, ...]]] = {
    "ws-schema": (
        "WebSocket RPC & param schema",
        (
            "com.m57.hermescontrol.data.ws.GatewayContractTest",
            "com.m57.hermescontrol.data.ws.GatewayRouteContractTest",
        ),
    ),
    "ws-authority": (
        "WebSocket authority surface & response DTOs",
        ("com.m57.hermescontrol.data.ws.GatewayAuthoritySurfaceTest",),
    ),
    "slash-commands": (
        "Slash commands & session mutations",
        ("com.m57.hermescontrol.data.ws.GatewayCommandContractTest",),
    ),
    "rest-routes": (
        "REST & HTTP endpoints",
        ("com.m57.hermescontrol.data.remote.GatewayRestContractTest",),
    ),
}

EXPECTED_CLASSES: set[str] = {
    cls for _, classes in CATEGORIES.values() for cls in classes
}

ISSUE_LABELS = ["bug", "ci", "networking"]
MARKER_PREFIX = "gateway-contract-drift:"
FINGERPRINT_RE = re.compile(r"<!--\s*gateway-contract-fingerprint:([0-9a-f]{16})\s*-->")
MAX_FAILURE_CHARS = 12000


@dataclass(frozen=True)
class TestFailure:
    class_name: str
    test_name: str
    message: str


@dataclass(frozen=True)
class Provenance:
    repo: str
    sha: str
    date: str

    @property
    def short_sha(self) -> str:
        return self.sha[:12] if self.sha else "unknown"


def parse_source_file(path: Path) -> Provenance:
    values: dict[str, str] = {}
    if path.is_file():
        for line in path.read_text(encoding="utf-8").splitlines():
            if ":" in line:
                k, v = line.split(":", 1)
                values[k.strip()] = v.strip()
    return Provenance(
        repo=values.get("repo", "NousResearch/hermes-agent"),
        sha=values.get("sha", ""),
        date=values.get("date", ""),
    )


def parse_junit_results(results_dir: Path) -> tuple[set[str], dict[str, list[TestFailure]]]:
    """Return (seen_class_names, failures_by_class) from Gradle JUnit XML files."""
    seen: set[str] = set()
    failures: dict[str, list[TestFailure]] = {}

    if not results_dir.is_dir():
        return seen, failures

    for xml_path in sorted(results_dir.glob("TEST-*.xml")):
        try:
            root = ET.parse(xml_path).getroot()
        except ET.ParseError:
            continue
        suite_name = root.attrib.get("name", "")
        if suite_name not in EXPECTED_CLASSES:
            continue
        seen.add(suite_name)
        suite_failures: list[TestFailure] = []
        for tc in root.findall("testcase"):
            test_name = tc.attrib.get("name", "unknown")
            for tag in ("failure", "error"):
                node = tc.find(tag)
                if node is None:
                    continue
                msg = (node.attrib.get("message") or "").strip()
                if not msg and node.text:
                    msg = node.text.strip().splitlines()[0]
                # Strip leading AssertionError class prefix for readability.
                msg = re.sub(r"^java\.lang\.AssertionError:\s*", "", msg)
                suite_failures.append(
                    TestFailure(
                        class_name=suite_name.rsplit(".", 1)[-1],
                        test_name=test_name,
                        message=msg or f"{tag} with no message",
                    )
                )
        if suite_failures:
            failures[suite_name] = suite_failures

    return seen, failures


def category_marker(key: str) -> str:
    return f"<!-- {MARKER_PREFIX}{key} -->"


def compute_fingerprint(items: list[TestFailure]) -> str:
    canonical = [
        (f.class_name, f.test_name, re.sub(r"\s+", " ", f.message).strip())
        for f in sorted(items, key=lambda x: (x.class_name, x.test_name, x.message))
    ]
    payload = json.dumps(canonical, sort_keys=True, separators=(",", ":")).encode("utf-8")
    return hashlib.sha256(payload).hexdigest()[:16]


def extract_fingerprint(body: str) -> str | None:
    match = FINGERPRINT_RE.search(body or "")
    return match.group(1) if match else None


def render_issue_title(label: str, prov: Provenance) -> str:
    return f"[Contract Drift] {label} mismatch ({prov.repo}@{prov.short_sha})"


def render_issue_body(
    key: str,
    label: str,
    items: list[TestFailure],
    prov: Provenance,
    run_url: str,
) -> str:
    fp = compute_fingerprint(items)
    commit_link = (
        f"[`{prov.repo}@{prov.short_sha}`](https://github.com/{prov.repo}/commit/{prov.sha})"
        if prov.sha
        else f"`{prov.repo}`"
    )
    sections: list[str] = []
    total_chars = 0
    for item in items:
        block = f"#### `{item.class_name}.{item.test_name}`\n\n```text\n{item.message}\n```"
        if total_chars + len(block) > MAX_FAILURE_CHARS:
            sections.append("*(Additional failure output truncated — see the workflow run log.)*")
            break
        sections.append(block)
        total_chars += len(block)

    classes_arg = " ".join(f"--tests '*{cls.rsplit('.', 1)[-1]}'" for cls in CATEGORIES[key][1])
    run_line = f"- **Workflow run:** {run_url}\n" if run_url else ""
    date_part = f" ({prov.date})" if prov.date else ""

    return (
        f"### Summary\n\n"
        f"Automated gateway contract check detected **{label}** drift against upstream "
        f"{commit_link}{date_part}.\n\n"
        f"- **Category:** `{key}`\n"
        f"- **Failing checks:** {len(items)}\n"
        f"{run_line}\n"
        f"### Failures\n\n"
        + "\n\n".join(sections)
        + "\n\n### How to reproduce locally\n\n"
        f"```bash\n"
        f"scripts/sync-gateway-contract.sh {prov.sha or 'main'}\n"
        f"./gradlew testDebugUnitTest {classes_arg}\n"
        f"```\n\n"
        f"{category_marker(key)}\n"
        f"<!-- gateway-contract-fingerprint:{fp} -->\n"
    )


class GitHubClient:
    """Thin wrapper around `gh api` so tests can inject a fake client cleanly."""

    def __init__(self, repo: str, dry_run: bool = False) -> None:
        self.repo = repo
        self.dry_run = dry_run

    def _run(self, args: list[str], body: dict | None = None) -> str:
        cmd = ["gh", "api", *args]
        stdin_text = None
        if body is not None:
            cmd.extend(["--input", "-"])
            stdin_text = json.dumps(body)
        proc = subprocess.run(cmd, input=stdin_text, text=True, capture_output=True)
        if proc.returncode != 0:
            raise RuntimeError(f"gh api failed ({proc.returncode}): {proc.stderr.strip()}")
        return proc.stdout

    def list_open_issues(self) -> list[dict]:
        raw = self._run([
            "--paginate",
            "--slurp",
            f"repos/{self.repo}/issues?state=open&per_page=100",
        ])
        pages = json.loads(raw or "[]")
        issues: list[dict] = []
        for page in pages:
            if isinstance(page, list):
                for item in page:
                    if isinstance(item, dict) and "pull_request" not in item:
                        issues.append(item)
        return issues

    def create_issue(self, title: str, body: str, labels: list[str]) -> dict:
        if self.dry_run:
            return {"number": 0, "html_url": "(dry-run)", "title": title}
        out = self._run(
            ["-X", "POST", f"repos/{self.repo}/issues"],
            body={"title": title, "body": body, "labels": labels},
        )
        return json.loads(out)

    def update_issue(self, number: int, title: str, body: str) -> dict:
        if self.dry_run:
            return {"number": number, "html_url": "(dry-run)", "title": title}
        out = self._run(
            ["-X", "PATCH", f"repos/{self.repo}/issues/{number}"],
            body={"title": title, "body": body},
        )
        return json.loads(out)

    def comment_issue(self, number: int, body: str) -> None:
        if self.dry_run:
            return
        self._run(
            ["-X", "POST", f"repos/{self.repo}/issues/{number}/comments"],
            body={"body": body},
        )

    def close_issue(self, number: int) -> None:
        if self.dry_run:
            return
        self._run(
            ["-X", "PATCH", f"repos/{self.repo}/issues/{number}"],
            body={"state": "closed", "state_reason": "completed"},
        )


def sync_drift_issues(
    results_dir: Path,
    source_file: Path,
    client: GitHubClient,
    run_url: str = "",
) -> tuple[int, list[str]]:
    """Reconcile JUnit XML results against open GitHub issues.

    Returns `(exit_code, summary_lines)`. Exits 1 without mutating issues if any
    expected contract test class did not produce a report.
    """
    seen, failures_by_class = parse_junit_results(results_dir)
    missing_classes = sorted(EXPECTED_CLASSES - seen)
    if missing_classes:
        msg = (
            "ERROR: Missing JUnit XML reports for expected gateway contract suites "
            f"(refusing to mutate issues): {', '.join(missing_classes)}"
        )
        return 1, [msg]

    prov = parse_source_file(source_file)
    open_issues = client.list_open_issues()

    by_category: dict[str, dict] = {}
    for issue in open_issues:
        body = issue.get("body") or ""
        for key in CATEGORIES:
            if category_marker(key) in body:
                by_category.setdefault(key, issue)

    summary: list[str] = []
    for key, (label, classes) in CATEGORIES.items():
        cat_failures = [
            failure
            for cls in classes
            for failure in failures_by_class.get(cls, [])
        ]
        existing = by_category.get(key)

        if cat_failures:
            title = render_issue_title(label, prov)
            body = render_issue_body(key, label, cat_failures, prov, run_url)
            new_fp = compute_fingerprint(cat_failures)
            if existing is None:
                created = client.create_issue(title=title, body=body, labels=ISSUE_LABELS)
                summary.append(
                    f"- Opened #{created.get('number')} for `{key}` ({len(cat_failures)} failing test(s)): "
                    f"{created.get('html_url', '')}"
                )
            else:
                number = int(existing["number"])
                old_fp = extract_fingerprint(existing.get("body") or "")
                if old_fp == new_fp:
                    summary.append(
                        f"- Unchanged #{number} for `{key}` ({len(cat_failures)} failing test(s), fingerprint `{new_fp}`)"
                    )
                else:
                    client.update_issue(number=number, title=title, body=body)
                    run_note = f" ([run]({run_url}))" if run_url else ""
                    client.comment_issue(
                        number=number,
                        body=(
                            f"Updated drift snapshot against `{prov.repo}@{prov.short_sha}`{run_note}: "
                            f"{len(cat_failures)} failing check(s) (fingerprint `{new_fp}`)."
                        ),
                    )
                    summary.append(
                        f"- Updated #{number} for `{key}` ({len(cat_failures)} failing test(s), fingerprint `{new_fp}`)"
                    )
        elif existing is not None:
            number = int(existing["number"])
            run_note = f" ([run]({run_url}))" if run_url else ""
            client.comment_issue(
                number=number,
                body=(
                    f"Resolved: all `{key}` gateway contract checks passed against "
                    f"`{prov.repo}@{prov.short_sha}`{run_note}. Closing automatically."
                ),
            )
            client.close_issue(number=number)
            summary.append(f"- Closed #{number} for `{key}` (now passing)")
        else:
            summary.append(f"- Clean `{key}` (0 failures)")

    return 0, summary


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--results-dir",
        type=Path,
        default=Path("app/build/test-results/testDebugUnitTest"),
        help="Directory containing Gradle JUnit TEST-*.xml files",
    )
    parser.add_argument(
        "--source-file",
        type=Path,
        default=Path("app/src/test/resources/gateway-contract/SOURCE"),
        help="Path to gateway-contract/SOURCE provenance file",
    )
    parser.add_argument(
        "--repo",
        default=os.environ.get("GH_REPO") or os.environ.get("GITHUB_REPOSITORY", ""),
        help="Target GitHub repository (owner/name)",
    )
    parser.add_argument(
        "--run-url",
        default="",
        help="Optional workflow run URL to include in issue bodies",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Do not create, update, or close issues on GitHub",
    )
    args = parser.parse_args(argv)

    if not args.repo:
        print("ERROR: --repo or GH_REPO/GITHUB_REPOSITORY is required", file=sys.stderr)
        return 2

    client = GitHubClient(repo=args.repo, dry_run=args.dry_run)
    code, lines = sync_drift_issues(
        results_dir=args.results_dir,
        source_file=args.source_file,
        client=client,
        run_url=args.run_url,
    )
    output = "\n".join(lines)
    print(output)

    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        with open(summary_path, "a", encoding="utf-8") as fh:
            fh.write("### Gateway Contract Drift Report\n\n")
            fh.write(output + "\n")

    return code


if __name__ == "__main__":
    raise SystemExit(main())
