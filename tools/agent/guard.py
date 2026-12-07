"""A Claude Code PreToolUse hook that keeps agents within the usage budget (CLAUDE.md §8).

It refuses these tool calls, with a message that says what to do instead:

- **A whole read of a big text file** (more than MAX_WHOLE_READ_BYTES), by Read with no offset or limit, or
  by a `cat` whose output is neither piped nor redirected. Files such as the learnings log, the design plan
  or `app/README.md` cost tens of thousands of tokens, and every later call re-sends them. Read the lines
  you need (find them with `grep -n` or `graphify query`), or read `docs/learnings/DIGEST.md` (an index of
  topic files) instead of the learnings log. Images and PDFs are exempt.
- **A Gradle run that runs tests** (`check`, `test`, `test*UnitTest`, Roborazzi record, verify or compare),
  in the foreground or the background. Use `tools/agent/runner.py start`, which runs it detached with the
  `AppNotIdleException` retry, waits in one call and prints a short summary, so no agent watches a log.
- **Waiting with `sleep`** of 5 seconds or more in a foreground command: each check after it re-sends the
  whole context. Use `runner.py wait`, or run the command with run_in_background.
- **Writing a check stamp by hand** (`check-passed`): the pre-push hook skips `check` for a stamped tree,
  so only `runner.py` may write one.

Wiring: `.claude/settings.json` runs `python3 -I tools/agent/guard.py` for Read and Bash. The hook reads
the tool call as JSON on stdin; exit code 2 blocks the call and shows stderr to the agent, 0 allows it.
This is a usage guard, not a security control, so unreadable input **fails open** (allowed): a bug here
must never block every tool call. Python 3.9 compatible (the system python on the owner's Mac).
"""
import json
import re
import shlex
import sys
from pathlib import Path
from typing import Optional

MAX_WHOLE_READ_BYTES = 48_000
"""Bigger than this, a text file is read in parts. The largest docs an agent needs whole (CLAUDE.md,
TECHNICAL.md, code-structure.md) are 17-26 KB; the ones this stops are 74-400 KB."""

EXEMPT_SUFFIXES = {".png", ".jpg", ".jpeg", ".gif", ".webp", ".pdf"}

MIN_REFUSED_SLEEP_SECONDS = 5.0
"""A shorter pause (letting an emulator settle after a tap) is not a wait for a result."""

TEST_TASK = re.compile(
    r"^(?::?[\w-]+:)*(check|test|test\w*UnitTest|(?:record|verify|compare)Roborazzi\w*|connected\w*AndroidTest)$"
)
"""A Gradle task path that runs tests: `check`, `:app:check`, `test`, `:core:ledger:test`,
`testDebugUnitTest`, `recordRoborazziDebug`. Not `cleanTestDebugUnitTest` or `ktlintCheck`."""

GRADLE_CALL = re.compile(r"(?:^|[\s;&|(])(?:\./)?gradlew\b((?:[<>]&|&>|[^;&|\n])*)(&&|\|\||&|;|\||\n|$)")
"""One `gradlew` invocation and its arguments (redirections such as `2>&1` included)."""

SLEEP = re.compile(r"(?:^|[\s;&|(])sleep\s+(\d+(?:\.\d+)?)([smhd]?)(?=$|[\s;&|)])")
SLEEP_UNIT_SECONDS = {"": 1, "s": 1, "m": 60, "h": 3600, "d": 86400}

STAMP_DIR_NAME = "check-passed"
STAMP_WRITER = re.compile(r"(?:^|[\s;&|(])(touch|cp|mv|tee|ln|mkdir|install|rsync|dd|echo|printf|python3?|perl)\b|>")

SEGMENT_SPLIT = re.compile(r"&&|\|\||;|\n")

READ_MESSAGE = (
    "{name} is {kb} KB, too big to read whole (the usage budget, CLAUDE.md §8). Find the lines you need "
    "with `grep -n` or `graphify query`, then Read with offset/limit. For the learnings log, read "
    "docs/learnings/DIGEST.md (an index of topic files) instead."
)

GRADLE_MESSAGE = (
    "Run Gradle tests through the runner, not ./gradlew directly: "
    "`python3 -I tools/agent/runner.py start <worktree> <tag> <gradle args>` with the Bash timeout set to "
    "600000. It runs Gradle detached with the AppNotIdleException retry, waits up to 9 minutes in this one "
    "call, and prints the JUnit counts and each failing assertion, so there is no log to watch. If it says "
    "still running, call `runner.py wait <tag>`. For a mutation, use `runner.py mutate` "
    "(tools/agent/README.md)."
)

SLEEP_MESSAGE = (
    "Don't wait with sleep: every check after it re-sends your whole context. For a Gradle run, call "
    "`python3 -I tools/agent/runner.py wait <tag>` (one call that blocks up to 9 minutes; Bash timeout "
    "600000). For anything else, run it with run_in_background and carry on: you are told when it ends."
)

STAMP_MESSAGE = (
    "Only tools/agent/runner.py writes check stamps (after a passing, unfiltered check of the exact tree). "
    "A hand-written stamp would let a push skip its check."
)


def decide(payload) -> Optional[str]:
    """Why this tool call is refused, or None to allow it. Never raises on odd input."""
    if not isinstance(payload, dict) or not isinstance(payload.get("tool_input"), dict):
        return None
    tool_input = payload["tool_input"]
    if payload.get("tool_name") == "Read":
        return _whole_read_of_big_file(tool_input)
    if payload.get("tool_name") == "Bash":
        command = tool_input.get("command")
        if not isinstance(command, str):
            return None
        cwd = payload.get("cwd") if isinstance(payload.get("cwd"), str) else None
        background = tool_input.get("run_in_background") is True
        return (
            _hand_written_stamp(command)
            or _direct_gradle_tests(command)
            or (None if background else _waiting_with_sleep(command))
            or _cat_of_big_file(command, cwd)
        )
    return None


def _whole_read_of_big_file(tool_input: dict) -> Optional[str]:
    path = tool_input.get("file_path")
    if not isinstance(path, str) or "offset" in tool_input or "limit" in tool_input:
        return None
    return _too_big(Path(path))


def _too_big(file: Path) -> Optional[str]:
    if file.suffix.lower() in EXEMPT_SUFFIXES or not file.is_file():
        return None
    size = file.stat().st_size
    if size <= MAX_WHOLE_READ_BYTES:
        return None
    return READ_MESSAGE.format(name=file.name, kb=size // 1000)


def _hand_written_stamp(command: str) -> Optional[str]:
    if STAMP_DIR_NAME in command and STAMP_WRITER.search(command):
        return STAMP_MESSAGE
    return None


def _direct_gradle_tests(command: str) -> Optional[str]:
    for match in GRADLE_CALL.finditer(command):
        if _runs_tests(match.group(1).split()):
            return GRADLE_MESSAGE
    return None


def _runs_tests(arguments: list) -> bool:
    skip_next = False
    for argument in arguments:
        if skip_next:
            skip_next = False
        elif argument in ("--tests", "-x", "--exclude-task"):
            skip_next = True
        elif not argument.startswith("-") and not argument.startswith(">") and TEST_TASK.match(argument):
            return True
    return False


def _waiting_with_sleep(command: str) -> Optional[str]:
    for match in SLEEP.finditer(command):
        seconds = float(match.group(1)) * SLEEP_UNIT_SECONDS[match.group(2)]
        if seconds >= MIN_REFUSED_SLEEP_SECONDS:
            return SLEEP_MESSAGE
    return None


def _cat_of_big_file(command: str, cwd: Optional[str]) -> Optional[str]:
    """A `cat` that prints a big file into the context. `cd` in the same command moves the base for
    relative paths; a pipe or a stdout redirection means the file is not printed whole."""
    base = Path(cwd) if cwd else Path.cwd()
    for segment in SEGMENT_SPLIT.split(command):
        try:
            words = shlex.split(segment)
        except ValueError:
            continue
        if len(words) == 2 and words[0] == "cd":
            base = base / Path(words[1]).expanduser()
            continue
        if not words or words[0] != "cat" or "|" in segment:
            continue
        if any(w.startswith(">") or w.startswith("1>") or w.startswith("<") for w in words[1:]):
            continue
        for word in words[1:]:
            if word.startswith("-"):
                continue
            reason = _too_big(base / word)
            if reason:
                return reason
    return None


def main(stdin=sys.stdin, stderr=sys.stderr) -> int:
    """Hook entry point: 2 (with the reason on stderr) blocks the call, 0 allows it."""
    try:
        payload = json.load(stdin)
    except ValueError:
        return 0
    reason = decide(payload)
    if reason is None:
        return 0
    stderr.write(reason + "\n")
    return 2


if __name__ == "__main__":
    sys.exit(main())
