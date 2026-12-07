# Plan: Agent usage, round 2 (no polling, small contexts, one-call test runs)

- **Date:** 2026-12-07
- **Status:** approved by the owner in session (2026-12-07). Two proposals were declined: shrinking
  `CLAUDE.md`, and a shorter delta plan for slice E.
- **Scope:** process and agent tooling only; no app code. Follows `2026-11-17-agent-usage-and-model-routing.md`.

## 1. Requirement
Slice D still ran close to the Pro plan's limits. Before slice E, the owner asked for changes that cut
usage without lowering quality.

## 2. Current state (measured from the slice D session transcripts)
Figures are tokens re-sent to the model per turn (mostly cached input), so the shares are directional.
- **Per PR (D4b to D4f), 41M to 147M tokens; the developer agent was 75–85% of it.** It ran 200–410 turns
  and peaked at **350–560k** of context, so every late call re-sent a very large context.
- **Inside the developer:** Gradle runs plus log and XML inspection were about 40% of the context re-sent;
  shell reads (`cat`, `sed -n`) about 25% (`cat` was not covered by the 48 KB guard).
- **Merge sessions waited by polling:** D-final (T0, no sub-agents) used 43M and C-final 49M; **36% and
  56%** of that was `sleep`/`tail` loops while a 7-minute `check` ran.
- `DIGEST.md` had grown from 32 KB to 65 KB since 2026-11-17, past the guard's own 48 KB limit.
- The pre-push hook re-ran the 7-minute `check` on the tree the orchestrator had just checked.
- Emulator walk-throughs read 30 KB `uiautomator` dumps whole.

## 3. Design & decision
| Change | Where |
|---|---|
| One-call Gradle runs: detached, hang retry, wait up to 540 s, print JUnit counts and failing assertions | `tools/agent/runner.py` `start`/`wait`/`run` |
| One-call mutations that always restore the file and print KILLED/SURVIVED/NO TESTS RAN | `runner.py mutate` |
| Refuse direct Gradle test runs (foreground or background), `sleep` of 5 s or more, `cat` of files over 48 KB, hand-written stamps | `tools/agent/guard.py` |
| Skip the pre-push `check` for a tree that already passed an unfiltered `check` here (stamp keyed by tree hash, covering uncommitted files) | `runner.py prepush`, `.pre-commit-config.yaml`, deny rules in `.claude/settings.json` |
| Fresh developer per phase (one per layer, then docs), fix rounds to a fresh agent once the builder is large | `.claude/commands/orchestrate-pr.md`, `.claude/agents/senior-full-stack-dev.md`, CLAUDE.md §8 |
| Digest split into topic parts under an index | `docs/learnings/DIGEST.md`, `docs/learnings/digest/*.md` |
| Text view of the emulator screen | `tools/agent/ui_text.py`, `ui.sh` |

**Abstraction check (§3.3).** One stdlib Python script per job, with no framework and no plugin points.
`check-retry.sh` becomes a thin wrapper over `runner.py run`, so the hang logic exists once. The hook
still fails open.

**Quality held.** No check is removed: every test, mutation, per-commit check and review stays. The
pre-push check is skipped only for a byte-identical tree that passed the same unfiltered `check`. The docs
phase writes from the code and the build phases' notes, and the orchestrator still reviews the whole diff.

## 6. Implementation steps (TDD-ordered)
1. **Red:** new `test_guard.py` cases (backgrounded test runs, sleep, cat, stamps); `test_runner.py`
   against a throwaway repo with a fake `gradlew`; `test_ui_text.py`. 6 failures and 2 import errors.
2. **Green:** `guard.py`, `runner.py`, `ui_text.py`. 39 tests pass on the system Python 3.9.
3. **Mutations:** 21 mutants (stamp conditions, restore, hang kill, stale results, find-once, path escape,
   verdicts, cat pipe/redirect/cd, sleep threshold, units and background, stamp writers, UI flag and nth),
   each run against its own test class: all killed.
4. **Wiring:** `check-retry.sh` over `runner.py run`, `ui.sh`, the pre-push entry, the deny rules.
5. **Docs:** agent files, the command, §8, the digest split, `tools/agent/README.md`, root README,
   `code-structure.md`, learnings.

### PR breakdown
| PR | Scope | Target | Tier | Why reviewable alone |
|---|---|---|---|---|
| 1 | all of the above | `main` | T1 (tooling and docs; small tested scripts) | one purpose: agent usage round 2 |

It targets `main` because sessions load agent files, commands and hooks from `main`. The slice E base is
cut from `main` after this merges.

## 11. Rollout & verification
- `python3 -I -m unittest discover -s tools/agent` passes.
- Real Gradle: `runner.py start … :core:money:test --rerun-tasks` returned in one call with 75 tests from
  the real XML. `runner.py mutate` on `PaiseFormat.kt` (`<=` to `<`) returned KILLED with the assertions,
  and the file was restored (`git status` clean).
- The hook, run with real JSON, refuses `sleep 30; tail …` and `cat` of the 393 KB learnings log.
- **Measure after E1:** rerun the transcript analysis and compare with §2 (developer peak context, total
  per PR, share spent on polls).
