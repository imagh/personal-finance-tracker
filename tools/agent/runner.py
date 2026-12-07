"""Run Gradle for agents in as few tool calls as possible (CLAUDE.md §8).

Every tool call re-sends an agent's whole context, so starting a run, watching its log and grepping the
JUnit XML used to cost a few calls per test run, and a full `check` (about 7 minutes) cost 15 to 60
polls. This runner makes each of those one call, and prints only what the agent needs.

Commands (all paths absolute or relative to the current directory):

- ``run <worktree> <tag> <gradle args...>``: run ``./gradlew <args>`` in the foreground. At an
  ``AppNotIdleException`` (the known Robolectric hang) it kills only its own Gradle client and reruns, up
  to 3 attempts. Then it prints the JUnit counts and each failing test with the first line of its message,
  and writes ``<tag>.done``. Used by ``check-retry.sh`` and by the detached jobs below.
- ``start <worktree> <tag> [--wait SECONDS] <gradle args...>``: ``run`` detached (it survives the tool
  call), then ``wait`` for it. Give the Bash call a 600000 ms timeout.
- ``wait <tag> [--seconds SECONDS]``: block until ``<tag>.done`` exists (default 540 s, under the Bash
  tool's 10-minute cap), print it and exit with the run's code; 124 if still running.
- ``mutate <worktree> <tag> --file F --find TEXT --replace TEXT [--wait SECONDS] -- <gradle args...>``:
  replace TEXT, which must occur exactly once in F, run the tests detached, and always restore F. Prints
  KILLED (exit 0) with the failing assertion, SURVIVED (1), or NO TESTS RAN (3: a mutant that does not
  build is not evidence). Exit 4 if F could not be restored byte for byte.
- ``prepush``: the pre-push hook's ``check``. It is skipped when a ``check`` of the pushed tree already
  passed here (a stamp in ``$PFT_LOG_DIR/check-passed/<tree hash>``).

The stamp is written only after an exit-0 ``check`` whose arguments are ``check`` plus build-cache flags,
for a working tree (tracked and untracked, ignores respected) that did not change during the run. The tree
hash covers uncommitted files, so a check run before the commit split stamps the tree the commits end on.

Logs go to ``$PFT_LOG_DIR`` (default ``/tmp/pft-briefs``). Python 3.9 standard library only.
"""
import json
import os
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ElementTree
from pathlib import Path
from typing import List, Optional, Tuple

ATTEMPTS = 3
DEFAULT_WAIT_SECONDS = 540.0
"""Under the Bash tool's 600-second cap, so one call never times out before it reports."""

STAMPABLE_FLAGS = {"--no-build-cache", "--rerun-tasks", "--offline", "--no-daemon"}
"""Flags that do not narrow what `check` runs. Anything else (`-x`, `--tests`) means no stamp."""

MAX_FAILURES_LISTED = 15
MAX_MESSAGE_CHARS = 220
HANG_MARKER = b"AppNotIdleException"
STILL_RUNNING = 124

_DETACHED = []
"""Detached workers started by this process, kept referenced so they are not reported as leaked."""


def log_dir() -> Path:
    path = Path(os.environ.get("PFT_LOG_DIR", "/tmp/pft-briefs"))
    path.mkdir(parents=True, exist_ok=True)
    return path


def _poll_seconds() -> float:
    return float(os.environ.get("PFT_POLL_SECONDS", "5"))


def _hang_pause_seconds() -> float:
    return float(os.environ.get("PFT_HANG_PAUSE_SECONDS", "10"))


def _gradle_env() -> dict:
    env = dict(os.environ)
    env["PATH"] = "/opt/homebrew/bin:" + env.get("PATH", "")
    return env


# ---------------------------------------------------------------------------------------------- run

def run_gradle(worktree: Path, tag: str, args: List[str]) -> Tuple[int, str]:
    """Run Gradle with the hang retry. Returns the exit code and the summary text (also printed)."""
    started = time.time()
    tree_before = working_tree_hash(worktree) if _stampable(args) else None
    code = 1
    logs = []
    for attempt in range(1, ATTEMPTS + 1):
        log = log_dir() / "{}-{}.log".format(tag, attempt)
        logs.append(str(log))
        print("=== {} attempt {} start {}".format(tag, attempt, time.strftime("%H:%M:%S")), flush=True)
        hung, code = _one_attempt(worktree, args, log)
        if not hung:
            print("=== {} attempt {} exit={} {}".format(tag, attempt, code, time.strftime("%H:%M:%S")), flush=True)
            break
        print("=== {} attempt {} HANG {}".format(tag, attempt, time.strftime("%H:%M:%S")), flush=True)
        time.sleep(_hang_pause_seconds())
    else:
        print("=== {} gave up after {} hangs".format(tag, ATTEMPTS), flush=True)
        code = 1
    summary = junit_summary(worktree, started)
    print(summary, flush=True)
    if tree_before is not None and code == 0 and working_tree_hash(worktree) == tree_before:
        _write_stamp(tree_before, tag)
    return code, summary + "\nlogs: " + " ".join(logs)


def _one_attempt(worktree: Path, args: List[str], log: Path) -> Tuple[bool, int]:
    """Run one Gradle client; kill only it (never the daemon) at a hang. Returns (hung, exit code)."""
    with open(log, "wb") as out:
        process = subprocess.Popen(["./gradlew"] + args, cwd=str(worktree), stdout=out,
                                   stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL, env=_gradle_env())
    offset = 0
    while True:
        finished = process.poll() is not None
        with open(log, "rb") as reader:
            reader.seek(max(0, offset - len(HANG_MARKER)))
            chunk = reader.read()
            offset = reader.tell()
        if HANG_MARKER in chunk:
            if process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=30)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()
            return True, 1
        if finished:
            return False, process.returncode
        time.sleep(_poll_seconds())


def junit_summary(worktree: Path, since: float) -> str:
    """Counts from the JUnit XML files written since `since`, and each failure's first message line."""
    files = [p for p in _result_files(worktree) if p.stat().st_mtime >= since]
    if not files:
        return ("no test results newer than this run (nothing ran: a build failure, or the tests were up to "
                "date or from the build cache; see the log)")
    tests = failures = errors = skipped = 0
    failed = []
    for path in sorted(files):
        try:
            suite = ElementTree.parse(str(path)).getroot()
        except ElementTree.ParseError:
            failed.append("UNREADABLE " + str(path))
            continue
        tests += int(suite.get("tests", 0))
        failures += int(suite.get("failures", 0))
        errors += int(suite.get("errors", 0))
        skipped += int(suite.get("skipped", 0))
        for case in suite.iter("testcase"):
            problem = case.find("failure")
            if problem is None:
                problem = case.find("error")
            if problem is not None:
                message = (problem.get("message") or problem.text or "").strip().splitlines()
                first = message[0][:MAX_MESSAGE_CHARS] if message else ""
                failed.append("FAILED {} > {}: {}".format(case.get("classname"), case.get("name"), first))
    lines = ["tests {}, failed {}, errors {}, skipped {} (from {} result files)".format(
        tests, failures, errors, skipped, len(files))]
    lines += failed[:MAX_FAILURES_LISTED]
    if len(failed) > MAX_FAILURES_LISTED:
        lines.append("... and {} more failures".format(len(failed) - MAX_FAILURES_LISTED))
    return "\n".join(lines)


def _result_files(worktree: Path) -> List[Path]:
    found = []
    for pattern in ("build/test-results/*/TEST-*.xml", "*/build/test-results/*/TEST-*.xml",
                    "*/*/build/test-results/*/TEST-*.xml"):
        found.extend(worktree.glob(pattern))
    return found


# ---------------------------------------------------------------------------------------------- stamp

def _stampable(args: List[str]) -> bool:
    return bool(args) and args[0] == "check" and all(a in STAMPABLE_FLAGS for a in args[1:])


def working_tree_hash(worktree: Path) -> Optional[str]:
    """The git tree of the working tree as it is (uncommitted and untracked files included, ignored ones
    not), built in a temporary index so the real index is untouched. None if git fails. Inherited
    GIT_DIR/GIT_WORK_TREE (a git hook in a linked worktree exports GIT_DIR) are dropped, so git looks at
    the worktree named here and nowhere else."""
    with tempfile.TemporaryDirectory() as tmp:
        env = {k: v for k, v in os.environ.items() if k not in ("GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE")}
        env["GIT_INDEX_FILE"] = str(Path(tmp) / "index")
        try:
            for command in (["read-tree", "HEAD"], ["add", "-A"]):
                subprocess.run(["git", "-C", str(worktree)] + command, env=env, check=True,
                               capture_output=True)
            result = subprocess.run(["git", "-C", str(worktree), "write-tree"], env=env, check=True,
                                    capture_output=True, text=True)
        except (subprocess.CalledProcessError, OSError):
            return None
    return result.stdout.strip() or None


def _stamp_dir() -> Path:
    return log_dir() / "check-passed"


def _write_stamp(tree: str, tag: str) -> None:
    _stamp_dir().mkdir(parents=True, exist_ok=True)
    (_stamp_dir() / tree).write_text("tag={} at={}\n".format(tag, time.strftime("%Y-%m-%d %H:%M:%S")))


def prepush() -> int:
    """The pre-push `check`, skipped when this exact tree already passed one here."""
    if not os.access("./gradlew", os.X_OK):
        print("no Gradle project yet, skipped")
        return 0
    ref = os.environ.get("PRE_COMMIT_TO_REF") or "HEAD"
    tree = subprocess.run(["git", "rev-parse", ref + "^{tree}"], capture_output=True, text=True).stdout.strip()
    stamp = _stamp_dir() / tree if tree else None
    if stamp is not None and stamp.is_file():
        print("check already passed for tree {} ({}); skipped".format(tree[:12], stamp.read_text().strip()))
        return 0
    return subprocess.call(["./gradlew", "check"], env=_gradle_env())


# ---------------------------------------------------------------------------------------------- jobs

def _done_file(tag: str) -> Path:
    return log_dir() / "{}.done".format(tag)


def _out_file(tag: str) -> Path:
    return log_dir() / "{}.out".format(tag)


def _write_done(tag: str, code: int, text: str) -> None:
    partial = log_dir() / "{}.done.part".format(tag)
    partial.write_text("exit={}\n{}\n".format(code, text))
    partial.replace(_done_file(tag))


def _start_detached(tag: str, worker_args: List[str]) -> None:
    for stale in (_done_file(tag), _out_file(tag)):
        if stale.exists():
            stale.unlink()
    with open(_out_file(tag), "wb") as out:
        _DETACHED.append(subprocess.Popen([sys.executable, "-I", str(Path(__file__).resolve())] + worker_args,
                         stdout=out, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL,
                         start_new_session=True, close_fds=True))
    print("started {} (output: {})".format(tag, _out_file(tag)), flush=True)


def wait(tag: str, seconds: float) -> int:
    """Block until the job tagged `tag` is done, print its result, and return its exit code."""
    done, out = _done_file(tag), _out_file(tag)
    if not done.exists() and not out.exists():
        print("no run tagged {} in {}".format(tag, log_dir()))
        return 2
    deadline = time.time() + seconds
    while not done.exists():
        if time.time() >= deadline:
            last = [line for line in out.read_text(errors="replace").splitlines() if line.startswith("=== ")]
            print("{} still running ({}). Call `python3 -I tools/agent/runner.py wait {}` again.".format(
                tag, last[-1] if last else "no attempt started yet", tag))
            return STILL_RUNNING
        time.sleep(min(2.0, max(0.05, deadline - time.time())))
    text = done.read_text()
    print(text, end="")
    first = text.splitlines()[0] if text else ""
    return int(first[5:]) if first.startswith("exit=") and first[5:].lstrip("-").isdigit() else 1


# ---------------------------------------------------------------------------------------------- mutate

def _mutation_target(worktree: Path, file: str, find: str) -> Tuple[Optional[Path], str]:
    target = (worktree / file).resolve()
    if worktree.resolve() not in target.parents:
        return None, "--file must be inside the worktree"
    if not target.is_file():
        return None, "no such file: {}".format(file)
    count = target.read_text(encoding="utf-8").count(find)
    if count != 1:
        return None, "--find occurs {} times in {}; make --find unique (add surrounding text)".format(count, file)
    return target, ""


def mutate_worker(spec_path: Path) -> int:
    """The detached half of `mutate`: apply, run, always restore, and report the verdict."""
    spec = json.loads(spec_path.read_text())
    worktree, tag, target = Path(spec["worktree"]), spec["tag"], Path(spec["file"])
    original = target.read_bytes()
    try:
        target.write_bytes(original.decode("utf-8").replace(spec["find"], spec["replace"], 1).encode("utf-8"))
        code, summary = run_gradle(worktree, tag, spec["args"])
    finally:
        target.write_bytes(original)
    if target.read_bytes() != original:
        verdict, result = "RESTORE FAILED: {} differs from before the mutation".format(target), 4
    elif any(line.startswith("FAILED ") for line in summary.splitlines()):
        verdict, result = "KILLED", 0
    elif code == 0 and not summary.startswith("no test results"):
        verdict, result = "SURVIVED", 1
    else:
        verdict, result = "NO TESTS RAN (build failure or nothing ran): not evidence", 3
    text = "{} {}: '{}' -> '{}' in {}\n{}".format(verdict, tag, spec["find"], spec["replace"],
                                                  target.name, summary)
    print(text, flush=True)
    _write_done(tag, result, text)
    return result


# ---------------------------------------------------------------------------------------------- cli

USAGE = __doc__


def _take_option(args: List[str], name: str, default=None):
    if name in args:
        index = args.index(name)
        if index + 1 >= len(args):
            raise ValueError("{} needs a value".format(name))
        value = args[index + 1]
        del args[index:index + 2]
        return value
    return default


def main(argv: List[str]) -> int:
    if not argv:
        print(USAGE)
        return 2
    command, rest = argv[0], list(argv[1:])
    try:
        if command == "run" and len(rest) >= 3:
            code, summary = run_gradle(Path(rest[0]), rest[1], rest[2:])
            _write_done(rest[1], code, summary)
            return code
        if command == "start" and len(rest) >= 3:
            worktree, tag, args = rest[0], rest[1], rest[2:]
            seconds = float(_take_option(args, "--wait", DEFAULT_WAIT_SECONDS))
            _start_detached(tag, ["run", str(Path(worktree).resolve()), tag] + args)
            return wait(tag, seconds)
        if command == "wait" and len(rest) >= 1:
            seconds = float(_take_option(rest, "--seconds", DEFAULT_WAIT_SECONDS))
            return wait(rest[0], seconds)
        if command == "mutate" and len(rest) >= 2 and "--" in rest:
            split = rest.index("--")
            options, gradle_args = rest[2:split], rest[split + 1:]
            worktree, tag = Path(rest[0]).resolve(), rest[1]
            file, find = _take_option(options, "--file"), _take_option(options, "--find")
            replace = _take_option(options, "--replace")
            seconds = float(_take_option(options, "--wait", DEFAULT_WAIT_SECONDS))
            if None in (file, find, replace) or not gradle_args:
                print("mutate needs --file, --find, --replace and Gradle args after --")
                return 2
            target, problem = _mutation_target(worktree, file, find)
            if target is None:
                print(problem)
                return 2
            spec = log_dir() / "{}.mutation.json".format(tag)
            spec.write_text(json.dumps({"worktree": str(worktree), "tag": tag, "file": str(target),
                                        "find": find, "replace": replace, "args": gradle_args}))
            _start_detached(tag, ["_mutate", str(spec)])
            return wait(tag, seconds)
        if command == "_mutate" and len(rest) == 1:
            return mutate_worker(Path(rest[0]))
        if command == "prepush":
            return prepush()
    except ValueError as problem:
        print(problem)
        return 2
    print(USAGE)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
