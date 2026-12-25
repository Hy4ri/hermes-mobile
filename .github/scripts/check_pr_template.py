#!/usr/bin/env python3
"""Validate a pull request description against .github/PULL_REQUEST_TEMPLATE.md.

Usage: check_pr_template.py <event.json> [--comment]

UI PRs (changed files under ui/, theme/ or drawables) must show a screenshot or
recording in "## Screenshots"; other PRs do not need one.

Reads only the pull_request event payload (no PR code is executed). Exits 1 when
the description is incomplete. With --comment, also upserts a single bot comment
on the PR explaining what is missing (or marks it resolved once fixed).
Needs GITHUB_TOKEN (pull-requests: write) only for --comment. Stdlib only.
"""

import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request

MARKER = "<!-- pr-template-check -->"
BYPASS_LABEL = "skip-template"
BYPASS_ACTORS = frozenset({"Hy4ri"})
TEMPLATE = "https://github.com/{repo}/blob/main/.github/PULL_REQUEST_TEMPLATE.md"
REQUIRED = ["Summary", "Description", "Type of Change", "How to test", "Checklist"]
MIN_SUMMARY = 10
MIN_DESCRIPTION = 20
MIN_TEST = 20
# Conventional Commit prefix -> the Type of Change box (emoji-stripped label) it requires.
TYPE_FOR_PREFIX = {
    "fix": "Bug fix",
    "feat": "Feature",
    "refactor": "Refactor",
    "docs": "Docs",
    "test": "Tests",
    "ci": "CI / chore",
    "chore": "CI / chore",
    "build": "CI / chore",
}
TITLE = re.compile(r"^(feat|fix|refactor|docs|test|ci|chore|perf|i18n|build)(\([^)\n]+\))?!?: \S")
UI_PATHS = re.compile(
    r"^app/src/main/(java/com/m57/hermescontrol/(ui|theme)/.+\.kt|res/drawable[^/]*/.+)$"
)
MEDIA = re.compile(
    r"!\[[^\]]*\]\(\s*\S+|<img\b[^>]*\bsrc=|<video\b|"
    r"https://github\.com/(user-attachments|[^/\s]+/[^/\s]+/assets)/\S+|"
    r"https://user-images\.githubusercontent\.com/\S+",
    re.IGNORECASE,
)


def strip_comments(text):
    return re.sub(r"<!--.*?-->", "", text, flags=re.DOTALL)


def sections(body):
    parts = re.split(r"^##[ \t]+(.+?)[ \t]*$", strip_comments(body), flags=re.MULTILINE)
    return {parts[i].strip().lower(): parts[i + 1] for i in range(1, len(parts) - 1, 2)}


def prose_len(text):
    text = re.sub(r"^\s*(fixes|closes|resolves)\s*#?\s*$", "", text, flags=re.MULTILINE | re.IGNORECASE)
    text = re.sub(r"^\s*\d+\.\s*$", "", text, flags=re.MULTILINE)
    return len(text.strip())


def validate(body, ui_files=(), title=None, base=None):
    """Return a list of (problem, how_to_fix). ui_files: changed UI paths, if any."""
    secs = sections(body or "")
    problems = []

    if title is not None and not TITLE.match(title):
        problems.append(
            (
                f"PR title `{title}` is not a Conventional Commit.",
                "Rename it like `fix(#123): short description` or `feat: short description`. "
                "Types: feat, fix, refactor, docs, test, ci, chore, perf, i18n, build.",
            )
        )
    if base is not None and base != "main":
        problems.append(
            (
                f"PR targets `{base}`, but every change must target `main`.",
                "Change the base branch (Edit next to the title) to `main`.",
            )
        )

    missing = [name for name in REQUIRED if name.lower() not in secs]
    if missing:
        names = ", ".join(f"`## {m}`" for m in missing)
        problems.append(
            (f"Missing template section(s): {names}.", "Re-add the headings from the PR template and fill them in.")
        )
    present = lambda name: secs.get(name.lower())  # noqa: E731

    for name, minimum, hint in [
        ("Summary", MIN_SUMMARY, "One sentence: what changed and why."),
        ("Description", MIN_DESCRIPTION, "Explain what the PR does and how it works, in your own words."),
        (
            "How to test",
            MIN_TEST,
            "Write the steps AND what you observed (screen/device/API level for UI, RPC + response for WS). "
            "If something could not be verified, say so explicitly.",
        ),
    ]:
        text = present(name)
        if text is not None and prose_len(text) < minimum:
            problems.append((f"**{name}** is empty or only placeholder text.", hint))

    types = present("Type of Change")
    if types is not None:
        ticked = re.findall(r"^\s*[-*]\s*\[[xX]\]\s*(.+)$", types, flags=re.MULTILINE)
        if not ticked:
            problems.append(("**Type of Change** has no box ticked.", "Tick at least one `- [x]` that matches the PR."))
        else:
            prefix = re.match(r"^(\w+)", title or "")
            want = TYPE_FOR_PREFIX.get(prefix.group(1)) if prefix else None
            if want and not any(want.lower() in t.lower() for t in ticked):
                problems.append(
                    (
                        f"Title prefix `{prefix.group(1)}:` expects the **{want}** box under Type of Change, "
                        "but it is not ticked.",
                        f"Tick **{want}**, or rename the PR title if the prefix is wrong.",
                    )
                )

    if ui_files:
        shots = present("Screenshots")
        if shots is None or not MEDIA.search(shots):
            shown = ", ".join(f"`{f.rsplit('/', 1)[-1]}`" for f in ui_files[:3]) + (" …" if len(ui_files) > 3 else "")
            problems.append(
                (
                    f"This PR changes UI ({shown}) but **Screenshots** has no image or recording.",
                    "Add a `## Screenshots` section and drag in before/after screenshots or a screen recording. "
                    "No emulator/device? Download `hermescontrol-debug-apk` from the *Android CI/CD* run's Artifacts "
                    "and install it on a device to capture screenshots, or render stateless `@Preview` composables "
                    "with android-cli (`nix develop -c android --no-metrics preview render app "
                    "--fqn=com.m57.hermescontrol.ui.<pkg>.<File>Kt.<PreviewFn> -o /tmp/hm-preview-out`) and attach "
                    "the PNGs, labelled as preview renders. A link without an image does not count.",
                )
            )

    checklist = present("Checklist")
    if checklist is not None:
        unchecked = re.findall(r"^\s*[-*]\s*\[ \]\s*(.+)$", checklist, flags=re.MULTILINE)
        if unchecked:
            items = "\n".join(f"  - {u.strip()}" for u in unchecked)
            problems.append(
                (
                    f"**Checklist** has unticked items:\n{items}",
                    "Do the item and tick it. If it truly does not apply, tick it and add `N/A: <reason>` "
                    "to the end of the line.",
                )
            )
    return problems


def find_bypass_label(pr):
    """Return the exact bypass label name present on the PR, or None."""
    for label in pr.get("labels") or ():
        name = (label.get("name") or "") if isinstance(label, dict) else ""
        if name.lower() == BYPASS_LABEL.lower():
            return name
    return None


def latest_bypass_event(events):
    """Return the most recent labeled/unlabeled event for BYPASS_LABEL, or None."""
    latest = None
    for event in events:
        if not isinstance(event, dict):
            continue
        if event.get("event") not in ("labeled", "unlabeled"):
            continue
        label_name = (event.get("label") or {}).get("name") or ""
        if label_name.lower() == BYPASS_LABEL.lower():
            latest = event
    return latest


def bypass_authorized_event(events):
    """Return the authorizing labeled event if BYPASS_LABEL was applied by an allowed actor."""
    latest = latest_bypass_event(events)
    if not latest or latest.get("event") != "labeled":
        return None
    actor = latest.get("actor") or {}
    if actor.get("login") in BYPASS_ACTORS and actor.get("type") == "User":
        return latest
    return None


def render(problems, repo, bypassed_by=None):
    if bypassed_by:
        return (
            f"{MARKER}\n✅ PR template check bypassed by @{bypassed_by} "
            f"(`{BYPASS_LABEL}` label). See Actions for CI status."
        )
    if not problems:
        return f"{MARKER}\n✅ PR description now matches the template. See Actions for CI status."
    lines = [
        MARKER,
        "### 🚧 PR description is incomplete",
        "",
        "Lint and tests are **paused** until this is fixed, so no runner minutes are wasted on an unreviewable PR. "
        "The debug APK still builds: download `hermescontrol-debug-apk` from the *Android CI/CD* run's Artifacts "
        "and install it on a device to test and take your screenshots. No emulator/device to test from? That CI "
        "debug build is the way to get the app on a device. For stateless UI only, you can instead render "
        "`@Preview` composables headless with android-cli "
        "(`nix develop -c android --no-metrics preview render app "
        "--fqn=com.m57.hermescontrol.ui.<pkg>.<File>Kt.<PreviewFn> -o /tmp/hm-preview-out`) and attach those "
        "PNGs, labelled as preview renders (layout/theme check only, not a device test).",
        "",
    ]
    for i, (problem, fix) in enumerate(problems, 1):
        lines += [f"{i}. {problem}", f"   - **Fix:** {fix}", ""]
    lines += [
        "**What to do:** edit the PR description (the ••• menu → *Edit*, or the pencil on the first comment). "
        "Checks re-run automatically when you save, and this comment updates itself.",
        "",
        f"Template: {TEMPLATE.format(repo=repo)}",
    ]
    return "\n".join(lines)


def api(method, url, token, data=None):
    req = urllib.request.Request(
        url,
        method=method,
        data=json.dumps(data).encode() if data is not None else None,
        headers={
            "Authorization": f"Bearer {token}",
            "Accept": "application/vnd.github+json",
            "Content-Type": "application/json",
        },
    )
    with urllib.request.urlopen(req, timeout=30) as resp:  # noqa: S310 - fixed https host
        raw = resp.read()
        return json.loads(raw) if raw else None


def issue_events(repo, number, token):
    """All issue events for a PR, or None if they could not be fetched (fail closed)."""
    if not token:
        return None
    events, page = [], 1
    try:
        while True:
            url = f"https://api.github.com/repos/{repo}/issues/{number}/events?per_page=100&page={page}"
            batch = api("GET", url, token)
            if not isinstance(batch, list):
                print("::warning::Unexpected issue events response; refusing template bypass.")
                return None
            events.extend(batch)
            if len(batch) < 100:
                return events
            page += 1
    except Exception as exc:
        print(f"::warning::Could not verify '{BYPASS_LABEL}' label actor; refusing template bypass: {exc}")
        return None


def remove_label(repo, number, label_name, token):
    encoded = urllib.parse.quote(label_name, safe="")
    url = f"https://api.github.com/repos/{repo}/issues/{number}/labels/{encoded}"
    try:
        api("DELETE", url, token)
        return True
    except urllib.error.HTTPError as exc:
        if exc.code == 404:
            return False
        print(f"::warning::Could not remove unauthorized '{label_name}' label: {exc}")
        return False
    except Exception as exc:
        print(f"::warning::Could not remove unauthorized '{label_name}' label: {exc}")
        return False


def check_bypass(repo, pr, token, strip_unauthorized=False):
    """Verify an active BYPASS_LABEL. Returns authorizing actor login or None (fail closed)."""
    label_name = find_bypass_label(pr)
    if not label_name:
        return None
    events = issue_events(repo, pr["number"], token)
    if events is None:
        return None
    authorized = bypass_authorized_event(events)
    if authorized is not None:
        return authorized["actor"]["login"]
    allowed = ", ".join(sorted(BYPASS_ACTORS))
    print(f"::warning::Ignoring unauthorized '{label_name}' label (only {allowed} may bypass the PR template check).")
    if strip_unauthorized and token:
        remove_label(repo, pr["number"], label_name, token)
    return None


def upsert_comment(repo, number, body, token, only_if_exists):
    base = f"https://api.github.com/repos/{repo}/issues"
    existing = None
    page = 1
    while existing is None:
        batch = api("GET", f"{base}/{number}/comments?per_page=100&page={page}", token)
        existing = next((c for c in batch if MARKER in c["body"]), None)
        if len(batch) < 100:
            break
        page += 1
    if existing:
        if existing["body"] != body:
            api("PATCH", f"{base}/comments/{existing['id']}", token, {"body": body})
    elif not only_if_exists:
        api("POST", f"{base}/{number}/comments", token, {"body": body})


def ui_changed_files(repo, number, token):
    """Changed UI files in the PR, or None if they could not be listed (fail open)."""
    found, page = [], 1
    try:
        while True:
            url = f"https://api.github.com/repos/{repo}/pulls/{number}/files?per_page=100&page={page}"
            batch = api("GET", url, token)
            found += [f["filename"] for f in batch if UI_PATHS.match(f["filename"])]
            if len(batch) < 100:
                return found
            page += 1
    except Exception as exc:
        print(f"::warning::Could not list changed files, skipping screenshot check: {exc}")
        return None


def main():
    with open(sys.argv[1]) as fh:
        event = json.load(fh)
    pr = event["pull_request"]
    repo = event["repository"]["full_name"]

    # Bots (dependabot) do not use the template.
    if pr["user"]["type"] == "Bot":
        print("PR exempt from template check.")
        return 0

    token = os.environ.get("GITHUB_TOKEN")
    comment_mode = "--comment" in sys.argv
    bypassed_by = check_bypass(repo, pr, token, strip_unauthorized=comment_mode)
    if bypassed_by:
        print(f"PR template check bypassed by {bypassed_by} ({BYPASS_LABEL} label).")
        problems = []
        report = render(problems, repo, bypassed_by=bypassed_by)
    else:
        ui_files = (ui_changed_files(repo, pr["number"], token) if token else None) or []
        problems = validate(pr.get("body"), ui_files, pr["title"], pr["base"]["ref"])
        report = render(problems, repo)

    if comment_mode and token:
        try:
            upsert_comment(repo, pr["number"], report, token, only_if_exists=not problems)
        except Exception as exc:  # commenting is best-effort; the verdict is the exit code
            print(f"::warning::Could not post comment: {exc}")

    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a") as fh:
            fh.write(report.replace(MARKER, "") + "\n")
    for problem, _ in problems:
        print("::error::" + problem.replace("\n", " ").replace("**", ""))
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
