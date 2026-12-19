#!/usr/bin/env python3
"""Check that git commits follow Conventional Commits.

Intended for pull-request CI: validates commits reachable from HEAD that
are not on the base branch. Merge commits and `Initial commit` on main
are skipped.
"""

from __future__ import annotations

import os
import re
import subprocess
import sys

TYPES = (
    "feat|fix|docs|style|refactor|perf|test|build|ci|chore|revert"
)
PATTERN = re.compile(
    rf"^(?P<type>{TYPES})(?P<scope>\([a-z0-9][a-z0-9/_.,-]*\))?(?P<breaking>!)?: "
    r"(?P<subject>.+)$"
)
MAX_SUBJECT = 100


def git(*args: str) -> str:
    return subprocess.check_output(["git", *args], text=True).strip()


def commit_range() -> str | None:
    event = os.environ.get("GITHUB_EVENT_NAME", "")
    sha = git("rev-parse", "HEAD")
    if event == "pull_request":
        base = os.environ.get("GITHUB_BASE_SHA") or os.environ.get("GITHUB_BASE_REF")
        if os.environ.get("GITHUB_BASE_SHA"):
            return f"{os.environ['GITHUB_BASE_SHA']}..{sha}"
        if base:
            # Local fallback when GITHUB_BASE_SHA is unset.
            try:
                git("rev-parse", "--verify", f"origin/{base}")
                return f"origin/{base}..{sha}"
            except subprocess.CalledProcessError:
                return f"{base}..{sha}"
        return "origin/main..HEAD"
    if event == "push":
        before = os.environ.get("GITHUB_EVENT_BEFORE") or os.environ.get("GITHUB_BEFORE")
        if before and before != "0" * 40:
            return f"{before}..{sha}"
        return None
    # Local: commits on this branch not in main.
    try:
        git("rev-parse", "--verify", "origin/main")
        return "origin/main..HEAD"
    except subprocess.CalledProcessError:
        return None


def subjects(rev_range: str) -> list[tuple[str, str]]:
    raw = git("log", "--format=%H%x00%s", rev_range)
    if not raw:
        return []
    rows = []
    for line in raw.splitlines():
        sha, _, subject = line.partition("\x00")
        rows.append((sha[:12], subject))
    return rows


def main() -> int:
    rev_range = commit_range()
    if not rev_range:
        print("commitlint: no commit range (nothing to check)")
        return 0

    failures: list[str] = []
    checked = 0
    for sha, subject in subjects(rev_range):
        if subject.startswith("Merge ") or subject == "Initial commit":
            print(f"  skip  {sha}  {subject}")
            continue
        checked += 1
        match = PATTERN.match(subject)
        if match is None:
            failures.append(f"{sha}: {subject!r} is not Conventional Commits")
            continue
        if len(match.group("subject")) > MAX_SUBJECT:
            failures.append(
                f"{sha}: subject longer than {MAX_SUBJECT} characters: {subject!r}"
            )
            continue
        print(f"  pass  {sha}  {subject}")

    print(f"commitlint: checked {checked} commit(s) in {rev_range}")
    if failures:
        print("failures:", file=sys.stderr)
        for item in failures:
            print(f"  - {item}", file=sys.stderr)
        print(
            "format: type(scope): description   e.g. feat(protocol): add clipboard.ack",
            file=sys.stderr,
        )
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
