# usage: check-retry.sh <worktree> <tag> [gradle args...]
# Runs `./gradlew check` (plus any extra args, e.g. --no-build-cache) in <worktree> through
# `runner.py run`: at an AppNotIdleException it kills only its own Gradle client and reruns, up to 3
# attempts (the known Robolectric hang, docs/learnings/digest/testing.md). Never run `./gradlew --stop`.
# It blocks until done and prints `=== ` lines and the JUnit summary; each attempt's full log is
# $PFT_LOG_DIR/check-<tag>-<n>.log (default /tmp/pft-briefs). A passing, unfiltered check stamps the tree
# so the pre-push hook can skip it. Agents start a full check with
# `python3 -I tools/agent/runner.py start <worktree> check-<tag> check [--no-build-cache]` instead, which
# waits in one call; check-commits.sh uses this script.
here=$(cd "$(dirname "$0")" && pwd)
wt=$1; tag=$2; shift 2
exec python3 -I "$here/runner.py" run "$wt" "check-$tag" check "$@"
