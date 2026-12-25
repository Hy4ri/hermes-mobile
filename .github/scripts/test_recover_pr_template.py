"""Offline regression tests: all GitHub traffic is an explicit fake API boundary."""

import contextlib
import io
import json
import tempfile
import unittest
from copy import deepcopy
from pathlib import Path
from unittest.mock import patch

import check_pr_template as template
import recover_pr_template as recovery

REPO_ROOT = Path(__file__).resolve().parents[2]


class CommentTests(unittest.TestCase):
    def test_valid_description_does_not_claim_ci_was_restarted(self):
        report = template.render([], "owner/repo")
        self.assertNotIn("CI is unblocked", report)

    def test_incomplete_report_offers_ci_apk_and_android_cli_without_emulator(self):
        report = template.render([("problem", "fix")], "owner/repo")
        self.assertIn("hermescontrol-debug-apk", report)
        self.assertIn("Android CI/CD", report)
        self.assertIn("No emulator/device", report)
        self.assertIn("android-cli", report)
        self.assertIn("preview render app", report)
        self.assertIn("not a device test", report)

    def test_missing_screenshot_fix_offers_ci_apk_and_android_cli(self):
        ui_file = "app/src/main/java/com/m57/hermescontrol/ui/chat/Chat.kt"
        problems = template.validate(
            BODY, [ui_file], "ci: recover template gate", "main"
        )
        self.assertEqual(len(problems), 1)
        fix = problems[0][1]
        self.assertIn("hermescontrol-debug-apk", fix)
        self.assertIn("android-cli", fix)
        self.assertIn("preview render app", fix)
        self.assertIn("preview renders", fix)


BODY = """## Summary
Recover CI after a description fix.
## Description
Only restart CI blocked by its template validation.
## Type of Change
- [x] 🔧 CI / chore
## How to test
Run offline regression tests and inspect the actual restart request.
## Checklist
- [x] Tests executed
"""


class FakeGitHub:
    """Models API state, not fabricated evidence of a real Actions run."""

    def __init__(self):
        self.pr = {
            "number": 42,
            "state": "open",
            "body": BODY,
            "title": "ci: recover template gate",
            "user": {"type": "User"},
            "labels": [],
            "base": {"ref": "main"},
            "head": {
                "sha": "abc",
                "ref": "feature",
                "repo": {"full_name": "fork/repo"},
            },
        }
        self.runs = [
            {
                "id": 9,
                "run_attempt": 1,
                "event": "pull_request",
                "head_sha": "abc",
                "head_branch": "feature",
                "head_repository": {"full_name": "fork/repo"},
                "status": "completed",
                "conclusion": "failure",
                "pull_requests": [],
                "display_title": "Android CI PR #42",
            }
        ]
        self.jobs = [
            {
                "id": 11,
                "name": "PR Template",
                "conclusion": "failure",
                "steps": [{"name": "Validate PR description", "conclusion": "failure"}],
            },
            {"id": 12, "name": "Detect Changes", "conclusion": "success"},
            {"id": 13, "name": "Build Debug APK", "conclusion": "skipped"},
            {"id": 14, "name": "CI Summary", "conclusion": "failure"},
        ]
        self.files = []
        self.events = []
        self.comments = []
        self.posts = []

    def get(self, path):
        if path == "pulls/42":
            return deepcopy(self.pr)
        if path == "actions/runs/9":
            return deepcopy(self.runs[0])
        raise AssertionError(path)

    def pages(self, path, key=None):
        if path.startswith("actions/workflows/android.yml/runs?"):
            return deepcopy(self.runs)
        if path.startswith("actions/runs/9/attempts/"):
            return deepcopy(self.jobs)
        if path == "pulls/42/files":
            return deepcopy(self.files)
        if path == "issues/42/events":
            return deepcopy(self.events)
        if path == "issues/42/comments":
            return deepcopy(self.comments)
        if path == "pulls?state=open&base=main":
            return [deepcopy(self.pr)]
        raise AssertionError(path)

    def post(self, path, data):
        self.posts.append((path, data))
        if path == "issues/42/comments":
            comment = {
                "id": len(self.comments) + 1,
                "user": {"login": "github-actions[bot]"},
                **data,
            }
            self.comments.append(comment)
            return comment

    def update(self, path, data):
        self.comments[int(path.rsplit("/", 1)[1]) - 1].update(data)


class RecoveryTests(unittest.TestCase):
    def test_restarts_only_template_job_and_announces_after_acceptance(self):
        gh = FakeGitHub()
        self.assertEqual(recovery.recover(gh, 42), "requested")
        self.assertEqual(
            gh.posts[1], ("actions/jobs/11/rerun", {"enable_debug_logging": False})
        )
        self.assertEqual(gh.posts[0][0], "issues/42/comments")
        self.assertNotIn("CI restart requested", gh.posts[0][1]["body"])
        self.assertIn("CI restart requested", gh.comments[0]["body"])

    def test_label_job_failure_does_not_block_template_recovery(self):
        gh = FakeGitHub()
        gh.jobs.append({"name": "Update CI Label", "conclusion": "failure"})
        self.assertEqual(recovery.recover(gh, 42), "requested")

    def test_comment_failure_after_restart_does_not_allow_duplicate(self):
        gh = FakeGitHub()
        with (
            patch.object(
                gh, "update", side_effect=OSError("comment update unavailable")
            ),
            self.assertRaises(OSError),
        ):
            recovery.recover(gh, 42)
        self.assertEqual(recovery.recover(gh, 42), "already-requested")
        restarts = [path for path, _ in gh.posts if path.endswith("/rerun")]
        self.assertEqual(len(restarts), 1)

    def test_completed_run_recovers_after_edit_during_initial_run(self):
        gh = FakeGitHub()
        gh.runs[0]["status"] = "in_progress"
        self.assertEqual(recovery.recover(gh, 42), "not-blocked")
        self.assertFalse(gh.posts)
        gh.runs[0]["status"] = "completed"
        self.assertEqual(recovery.recover(gh, 42), "requested")

    def test_duplicate_event_and_repeated_failure_do_not_loop(self):
        gh = FakeGitHub()
        recovery.recover(gh, 42)
        self.assertEqual(recovery.recover(gh, 42), "already-requested")
        gh.runs[0]["run_attempt"] = 2
        gh.jobs[0]["id"] = 21
        self.assertEqual(recovery.recover(gh, 42), "already-requested")
        self.assertEqual(len(gh.posts), 2)

    def test_new_correction_can_recover_same_run_again(self):
        gh = FakeGitHub()
        recovery.recover(gh, 42)
        gh.pr["body"] += "\nAdditional verification evidence."
        self.assertEqual(recovery.recover(gh, 42), "requested")

    def test_user_cannot_spoof_duplicate_receipt(self):
        gh = FakeGitHub()
        recovery.recover(gh, 42)
        gh.comments[0]["user"]["login"] = "contributor"
        self.assertEqual(recovery.recover(gh, 42), "requested")

    def test_no_mutation_for_ineligible_or_unblocked_cases(self):
        cases = {
            "closed": lambda g: g.pr.update(state="closed"),
            "wrong_base": lambda g: g.pr["base"].update(ref="dev"),
            "bot": lambda g: g.pr["user"].update(type="Bot"),
            "invalid_body": lambda g: g.pr.update(body="not a template"),
            "invalid_title": lambda g: g.pr.update(title="not conventional"),
            "missing_screenshot": lambda g: g.files.append(
                {"filename": "app/src/main/java/com/m57/hermescontrol/ui/chat/Chat.kt"}
            ),
            "no_run": lambda g: g.runs.clear(),
            "stale_sha": lambda g: g.runs[0].update(head_sha="old"),
            "other_fork": lambda g: g.runs[0]["head_repository"].update(
                full_name="other/repo"
            ),
            "other_branch": lambda g: g.runs[0].update(head_branch="other"),
            "other_pr": lambda g: g.runs[0].update(pull_requests=[{"number": 43}]),
            "ambiguous_legacy_fork_run": lambda g: g.runs[0].pop("display_title"),
            "same_head_different_pr": lambda g: g.runs[0].update(
                display_title="Android CI PR #43"
            ),
            "push": lambda g: g.runs[0].update(event="push"),
            "green": lambda g: g.runs[0].update(conclusion="success"),
            "cancelled": lambda g: g.runs[0].update(conclusion="cancelled"),
            "awaiting_approval": lambda g: g.runs[0].update(status="action_required"),
            "queued": lambda g: g.runs[0].update(status="queued"),
            "missing_gate": lambda g: g.jobs.pop(0),
            "green_gate": lambda g: g.jobs[0].update(conclusion="success"),
            "checkout_failure": lambda g: g.jobs[0]["steps"][0].update(
                name="Checkout trusted script (base branch)"
            ),
            "test_failure": lambda g: g.jobs.append(
                {"name": "Unit & Integration Tests", "conclusion": "failure"}
            ),
            "changes_failure": lambda g: g.jobs[1].update(conclusion="failure"),
        }
        for name, mutate in cases.items():
            with self.subTest(name=name):
                gh = FakeGitHub()
                mutate(gh)
                recovery.recover(gh, 42)
                self.assertFalse(gh.posts)

    def test_only_latest_matching_run_matters(self):
        from copy import deepcopy

        gh = FakeGitHub()
        newer = deepcopy(gh.runs[0])
        newer.update(id=10, conclusion="success")
        gh.runs.append(newer)
        self.assertEqual(recovery.recover(gh, 42), "not-blocked")
        self.assertFalse(gh.posts)

    def test_pr_changes_before_write_are_fenced(self):
        for field, value in (
            ("body", "invalid"),
            ("state", "closed"),
            ("title", "changed"),
            ("sha", "new"),
        ):
            with self.subTest(field=field):
                gh = FakeGitHub()
                original = gh.get
                reads = 0

                def get(path, gh=gh, field=field, value=value, original=original):
                    nonlocal reads
                    if path == "pulls/42":
                        reads += 1
                        if reads == 2:
                            (gh.pr["head"] if field == "sha" else gh.pr)[field] = value
                    return original(path)

                gh.get = get
                self.assertEqual(recovery.recover(gh, 42), "changed")
                self.assertFalse(gh.posts)

    def test_concurrent_manual_rerun_is_fenced(self):
        gh = FakeGitHub()
        original = gh.pages
        reads = 0

        def pages(path, key=None):
            nonlocal reads
            if path.startswith("actions/workflows/"):
                reads += 1
                if reads == 2:
                    gh.runs[0].update(run_attempt=2, status="queued")
            return original(path, key)

        gh.pages = pages
        self.assertEqual(recovery.recover(gh, 42), "changed")
        self.assertFalse(gh.posts)

    def test_api_failure_fails_closed(self):
        for failing_path in ("pulls/42/files", "issues/42/comments"):
            with self.subTest(path=failing_path):
                gh = FakeGitHub()
                original = gh.pages

                def pages(path, key=None, failing_path=failing_path, original=original):
                    if path == failing_path:
                        raise OSError("API unavailable")
                    return original(path, key)

                gh.pages = pages
                with self.assertRaises(OSError):
                    recovery.recover(gh, 42)
                self.assertFalse(gh.posts)

    def test_rejected_restart_does_not_post_success(self):
        gh = FakeGitHub()
        original = gh.post

        def post(path, data):
            if path.endswith("/rerun"):
                raise OSError("Forbidden")
            return original(path, data)

        gh.post = post
        with self.assertRaises(OSError):
            recovery.recover(gh, 42)
        self.assertNotIn("CI restart requested", gh.comments[0]["body"])
        self.assertEqual(recovery.recover(gh, 42), "already-requested")


class ResolutionTests(unittest.TestCase):
    def test_edit_routes_by_pr_number(self):
        gh = FakeGitHub()
        self.assertEqual(
            recovery.resolve(gh, {"pull_request": gh.pr}, "pull_request_target"), [42]
        )
        self.assertEqual(recovery.resolve(gh, {}, "push"), [])

    def test_stale_head_other_workflow_and_push_are_ignored(self):
        for change in (
            {"head_sha": "old"},
            {"path": ".github/workflows/other.yml"},
            {"event": "push"},
        ):
            with self.subTest(change=change):
                gh = FakeGitHub()
                gh.runs[0]["path"] = ".github/workflows/android.yml"
                gh.runs[0].update(change)
                self.assertEqual(
                    recovery.resolve(gh, {"workflow_run": {"id": 9}}, "workflow_run"),
                    [],
                )

    def test_fork_completion_without_pull_requests_uses_live_open_prs(self):
        gh = FakeGitHub()
        event = {"workflow_run": {"id": 9, "pull_requests": []}}
        gh.runs[0]["path"] = ".github/workflows/android.yml"
        self.assertEqual(recovery.resolve(gh, event, "workflow_run"), [42])


class TransportTests(unittest.TestCase):
    def client(self):
        with patch.dict(
            "os.environ",
            {"GITHUB_REPOSITORY": "owner/repo", "GITHUB_TOKEN": "test-only"},
        ):
            return recovery.GitHub()

    def test_empty_accepted_restart_response(self):
        from io import BytesIO

        with patch.object(
            recovery.urllib.request, "urlopen", return_value=BytesIO(b"")
        ) as request:
            result = self.client().post(
                "actions/jobs/11/rerun", {"enable_debug_logging": False}
            )
        self.assertIsNone(result)
        sent = request.call_args.args[0]
        self.assertEqual(
            sent.full_url,
            "https://api.github.com/repos/owner/repo/actions/jobs/11/rerun",
        )
        self.assertEqual(sent.method, "POST")

    def test_list_pagination_preserves_filter(self):
        gh = self.client()
        for key in (None, "jobs"):
            with self.subTest(key=key):
                pages = [list(range(100)), [100]]
                payloads = [{key: rows} for rows in pages] if key else pages
                with patch.object(gh, "get", side_effect=payloads) as get:
                    self.assertEqual(
                        gh.pages("path?filter=latest", key), list(range(101))
                    )
                self.assertEqual(
                    get.call_args_list[1].args[0],
                    "path?filter=latest&per_page=100&page=2",
                )

    def test_empty_list_response_fails_closed(self):
        gh = self.client()
        with patch.object(gh, "get", return_value=None), self.assertRaises(ValueError):
            gh.pages("path")


def _label_event(event_id, action, login, actor_type="User", label=template.BYPASS_LABEL):
    return {
        "id": event_id,
        "event": action,
        "actor": {"login": login, "type": actor_type},
        "label": {"name": label},
    }


class BypassTests(unittest.TestCase):
    def _run_main(self, pr, api_handler, comment=False, token="test-token"):
        payload = {"pull_request": pr, "repository": {"full_name": "Hy4ri/hermes-mobile"}}
        with tempfile.NamedTemporaryFile("w", suffix=".json") as fh:
            json.dump(payload, fh)
            fh.flush()
            argv = ["check_pr_template.py", fh.name] + (["--comment"] if comment else [])
            env = {"GITHUB_TOKEN": token} if token else {}
            with (
                patch.object(template.sys, "argv", argv),
                patch.dict("os.environ", env, clear=True),
                patch.object(template, "api", side_effect=api_handler),
                contextlib.redirect_stdout(io.StringIO()),
            ):
                return template.main()

    def _invalid_pr(self, label=template.BYPASS_LABEL):
        return {
            "number": 42,
            "title": "wip",
            "body": "",
            "user": {"login": "contributor", "type": "User"},
            "base": {"ref": "main"},
            "labels": [{"name": label}] if label else [],
        }

    def test_hy4ri_label_bypasses_validation_and_updates_existing_comment(self):
        calls = []

        def fake_api(method, url, token, data=None):
            calls.append((method, url, data))
            if method == "GET" and "/issues/42/events" in url:
                return [_label_event(10, "labeled", "Hy4ri")]
            if method == "GET" and "/issues/42/comments" in url:
                return [{"id": 7, "body": f"{template.MARKER}\nold failure"}]
            if method == "PATCH" and url.endswith("/issues/comments/7"):
                return {}
            raise AssertionError(f"Unexpected call: {method} {url}")

        rc = self._run_main(self._invalid_pr(), fake_api, comment=True)
        self.assertEqual(rc, 0)
        patches = [c for c in calls if c[0] == "PATCH"]
        self.assertEqual(len(patches), 1)
        body = patches[0][2]["body"]
        self.assertIn("bypassed by @Hy4ri", body)
        self.assertIn("`skip-template`", body)
        self.assertNotIn("CI is unblocked", body)

    def test_unauthorized_actor_or_bot_cannot_bypass_and_is_stripped_in_comment_mode(self):
        cases = (
            ("collaborator", [_label_event(10, "labeled", "someone-else")]),
            ("bot_account", [_label_event(10, "labeled", "github-actions[bot]", actor_type="Bot")]),
            ("spoofed_bot_type", [_label_event(10, "labeled", "Hy4ri", actor_type="Bot")]),
            (
                "readded_after_hy4ri",
                [
                    _label_event(10, "labeled", "Hy4ri"),
                    _label_event(11, "unlabeled", "someone-else"),
                    _label_event(12, "labeled", "someone-else"),
                ],
            ),
            ("unlabeled_last", [_label_event(10, "labeled", "Hy4ri"), _label_event(11, "unlabeled", "Hy4ri")]),
            ("no_matching_event", []),
        )
        for name, events in cases:
            with self.subTest(case=name):
                deletes = []

                def fake_api(method, url, token, data=None, events=events, deletes=deletes):
                    if method == "GET" and "/issues/42/events" in url:
                        return events
                    if method == "DELETE" and "/issues/42/labels/" in url:
                        deletes.append(url)
                        return None
                    if method == "GET" and "/pulls/42/files" in url:
                        return []
                    if method == "GET" and "/issues/42/comments" in url:
                        return []
                    if method == "POST" and url.endswith("/issues/42/comments"):
                        return {"id": 1}
                    raise AssertionError(f"Unexpected call: {method} {url}")

                rc = self._run_main(self._invalid_pr(label="SKIP-TEMPLATE"), fake_api, comment=True)
                self.assertEqual(rc, 1)
                self.assertEqual(len(deletes), 1)
                self.assertTrue(deletes[0].endswith("/issues/42/labels/SKIP-TEMPLATE"))

    def test_read_only_gate_rejects_unauthorized_label_without_deleting(self):
        calls = []

        def fake_api(method, url, token, data=None):
            calls.append((method, url))
            if method == "GET" and "/issues/42/events" in url:
                return [_label_event(10, "labeled", "collaborator")]
            if method == "GET" and "/pulls/42/files" in url:
                return []
            raise AssertionError(f"Unexpected call: {method} {url}")

        rc = self._run_main(self._invalid_pr(), fake_api, comment=False)
        self.assertEqual(rc, 1)
        self.assertFalse(any(method == "DELETE" for method, _ in calls))

    def test_events_api_error_or_missing_token_fails_closed_without_stripping(self):
        calls = []

        def failing_api(method, url, token, data=None):
            calls.append((method, url))
            if "/issues/42/events" in url:
                raise OSError("API unavailable")
            if "/pulls/42/files" in url:
                return []
            if method == "GET" and "/issues/42/comments" in url:
                return []
            if method == "POST" and url.endswith("/issues/42/comments"):
                return {"id": 1}
            raise AssertionError(f"Unexpected call: {method} {url}")

        rc = self._run_main(self._invalid_pr(), failing_api, comment=True)
        self.assertEqual(rc, 1)
        self.assertFalse(any(method == "DELETE" for method, _ in calls))

        rc_no_token = self._run_main(self._invalid_pr(), failing_api, comment=False, token=None)
        self.assertEqual(rc_no_token, 1)

    def test_recovery_restarts_ci_when_hy4ri_applies_bypass_label(self):
        gh = FakeGitHub()
        gh.pr["body"] = "incomplete"
        gh.pr["title"] = "wip"
        gh.pr["labels"] = [{"name": template.BYPASS_LABEL}]
        gh.files = [{"filename": "app/src/main/java/com/m57/hermescontrol/ui/chat/Chat.kt"}]
        gh.events = [_label_event(55, "labeled", "Hy4ri")]

        self.assertEqual(recovery.recover(gh, 42), "requested")
        self.assertEqual(gh.posts[1], ("actions/jobs/11/rerun", {"enable_debug_logging": False}))
        self.assertIn("bypassed by @Hy4ri", gh.comments[0]["body"])
        self.assertIn("`skip-template`", gh.comments[0]["body"])
        # Same bypass event does not loop, while a fresh re-label can recover again.
        self.assertEqual(recovery.recover(gh, 42), "already-requested")
        gh.events.extend(
            [
                _label_event(56, "unlabeled", "Hy4ri"),
                _label_event(57, "labeled", "Hy4ri"),
            ]
        )
        self.assertEqual(recovery.recover(gh, 42), "requested")

    def test_recovery_rejects_unauthorized_bypass_label(self):
        gh = FakeGitHub()
        gh.pr["body"] = "incomplete"
        gh.pr["labels"] = [{"name": template.BYPASS_LABEL}]
        gh.events = [_label_event(55, "labeled", "someone-else")]

        self.assertEqual(recovery.recover(gh, 42), "invalid")
        self.assertFalse(gh.posts)

    def test_recovery_fails_closed_when_events_api_errors(self):
        gh = FakeGitHub()
        gh.pr["body"] = "incomplete"
        gh.pr["labels"] = [{"name": template.BYPASS_LABEL}]
        original = gh.pages

        def pages(path, key=None):
            if path == "issues/42/events":
                raise OSError("API unavailable")
            return original(path, key)

        gh.pages = pages
        with self.assertRaises(OSError):
            recovery.recover(gh, 42)
        self.assertFalse(gh.posts)

    def test_recovery_fences_bypass_revocation_before_restart(self):
        gh = FakeGitHub()
        gh.pr["body"] = "incomplete"
        gh.pr["labels"] = [{"name": template.BYPASS_LABEL}]
        gh.events = [_label_event(55, "labeled", "Hy4ri")]
        original = gh.get
        reads = 0

        def get(path):
            nonlocal reads
            if path == "pulls/42":
                reads += 1
                if reads == 2:
                    gh.pr["labels"] = []
            return original(path)

        gh.get = get
        self.assertEqual(recovery.recover(gh, 42), "changed")
        self.assertFalse(gh.posts)

    def test_workflows_wire_bypass_label_and_permissions(self):
        android = (REPO_ROOT / ".github/workflows/android.yml").read_text()
        pr_template = (REPO_ROOT / ".github/workflows/pr-template.yml").read_text()
        pr_recovery = (REPO_ROOT / ".github/workflows/pr-template-recovery.yml").read_text()

        self.assertIn("issues: read", android)
        self.assertIn("labeled, unlabeled", pr_template)
        self.assertIn("github.event.label.name == 'skip-template'", pr_template)
        self.assertIn('gh api "repos/$GH_REPO/pulls/$PR_NUMBER"', pr_template)
        self.assertIn("types: [edited, ready_for_review, labeled]", pr_recovery)
        self.assertIn("github.event.label.name == 'skip-template'", pr_recovery)
        self.assertIn("issues: read", pr_recovery)


if __name__ == "__main__":
    unittest.main()
