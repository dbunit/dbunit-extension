---
argument-hint: '[pull request] [readiness|full]'
name: dbunit-review-pr
description: Reviews a dbUnit GitHub pull request at one of two depths. Readiness - is it ready to merge - checks the pull request's state and the base branch's merge rules, that every database profile's CI job is green with a healthy Oracle license high water mark, the repository rules over its commits, leftover fixup! commits, every unresolved review thread against the current code, change requests and the issues it closes, and gives a verdict with the blockers. Full - also reviews the description, the linked issues and the diff in a throwaway snapshot of the pull request head for bugs, tests, docs and changes.xml, and drafts review comments for a contributor's pull request, posted only when asked. Use it whenever the user asks in the dbUnit repo to review a pull request, whether a PR or branch is ready to merge or can be merged, what is left on a PR, or to check a contributor's PR. It never merges, approves, pushes or resolves threads. Do not use it to fix review feedback (dbunit-review-address), to diagnose a red CI run (dbunit-ci-diagnose), or to write a findings plan for a branch (dbunit-review-code-find).
---

# Review a dbUnit pull request

Paths such as `scripts/` are relative to this skill's folder, `.claude/skills/dbunit-review-pr/` in the repository. The shell starts at the repository root. Run Python as `python -I -X utf8 <script>`. The repository is `dbunit/dbunit-extension`.

## 0. Pick the depth

* **Readiness** when the user asks whether a pull request is ready, can merge or what is left, and for the user's own pull requests: steps 1 to 3.
* **Full** when the user asks to review a pull request, and for a contributor's: steps 1 to 4.

Ask only when the request fits neither.

## 1. Collect the state

```
python -I -X utf8 .claude/skills/dbunit-review-pr/scripts/pr_state.py . <n>
```

It fetches the head as `refs/pr/<n>` without checking anything out, and prints the pull request's state, the base branch's merge rules (its `rules of` line) and allowed merge methods, the checks, each reviewer's latest deciding review, every unresolved review thread with its link and thread id, the issues it closes, and its commits with their authors and any leftover `fixup!`, `amend!` or `squash!` commit. Everything below reviews `refs/pr/<n>` against the merge base it prints.

Read its local-branch line. When the local branch of the same name differs from the head, the user has rewritten or added commits that are not pushed: the review covers the head only. Say so, and offer to review the local branch instead, which needs a push before the pull request shows it.

## 2. Check readiness

Each item is a blocker unless it says otherwise.

* **State.** Open, not a draft, mergeable. `DIRTY` (a conflict) needs a rebase on the base. `BEHIND` blocks when the rules line says an up-to-date branch is required; otherwise it is a finding, since the CI run did not test the merged result.
* **CI.** `python -I -X utf8 .claude/skills/dbunit-ci-diagnose/scripts/ci_summary.py . --pr <n> --out <work dir>/ci`. Every job green, no `MISSING` profile, and the Oracle high water marks healthy. When the rules line lists no required checks, GitHub merges a red pull request: this skill is the check. The run must be of the head commit: its push run, or the pull request run of a fork. A run of an older commit says nothing about the head, unless the script's `NOTE` line says that only docs differ between the two. The `checks` lines of `pr_state.py` do not replace this: skipped checks are no test. A red job goes to `dbunit-ci-diagnose`.
* **Rules.** `python -I -X utf8 .claude/skills/dbunit-review-rules/scripts/check_rules.py . <merge base> refs/pr/<n>`, then the judgement items of that skill's checklist. Every ERROR blocks; a WARN is a finding to weigh.
* **Commit accuracy.** `python -I -X utf8 .claude/skills/dbunit-review-commits-accuracy/scripts/accuracy_ledger.py status . <merge base> refs/pr/<n> <ledger>`, with the ledger that skill names. Every `UNCHECKED` commit, `changes.xml` action, or release blocks: its message or text has not been shown to match the change, or its description to sum up the release. `dbunit-review-commits-accuracy` clears it.
* **Commit history.** The rules line and the merge methods say what the base allows; main requires linear history, and the maintainer merges by rebase, which keeps every commit: a leftover `fixup!` or `amend!` would land on main as it is, so it blocks. Contributor commits keep their author.
* **Review threads.** When the rules line says conversation resolution is required, every unresolved thread blocks the merge. For each unresolved thread, read the code it is about at the head and say whether the head addresses it (resolve when asked), whether it still applies, or whether it was answered without a change. A bot's claim is a claim: check it against the source before agreeing.
* **Change requests.** A `CHANGES REQUESTED ... still stands` line blocks until that reviewer approves or the maintainer dismisses the review. A later comment by the same reviewer does not clear it. GitHub does not enforce it when the rules line asks for no approvals: the block is this skill's policy, and the maintainer may overrule it.
* **Issues.** Each issue it closes is the right one, and its fix is in the pull request. A closed issue needs a `changes.xml` action for released behavior; the rules check reports a missing one. The issue's milestone, labels and assignee are `dbunit-review-issues-status`'s job after the merge.

## 3. Report the readiness

In chat: the verdict, **Ready**, **Ready after** the listed items, or **Not ready**, then the blockers, each with its evidence and the action that clears it, then the findings that do not block. Name what you could not check, such as a run still in progress.

Stop there for readiness. Do not merge, approve, re-run checks, resolve threads or push. After the user merges, offer `dbunit-review-issues-status` for the closed issues and the milestone.

## 4. Review the change (full depth)

Review the code in a throwaway snapshot, never in the working checkout:

```
bash .claude/skills/dbunit-review-code-find/scripts/snapshot.sh . refs/pr/<n> <work dir>/pr<n>
```

* **Intent.** Read the description and each linked issue. Does the change do what they ask, all of it and nothing else? A change of behavior that users of a release see needs an issue, a `changes.xml` action and docs.
* **The diff,** commit by commit: `git log -p --reverse <merge base>..refs/pr/<n>`. Look for wrong behavior on another database, null handling, resources left open, a changed public API (the `dbunit-review-code-find` skill's `api_compat.py` compares the snapshot's classes with the last release jar), time zones, and the optional libraries (YAML, JSON, Excel).
* **Tests.** A test that fails without the fix, naming per CLAUDE.md, an `IT` for anything that needs a database. Run the touched tests in the snapshot. For database code, run the touched ITs on every profile: `bash .claude/skills/dbunit-review-code-fix/scripts/its_all_profiles.sh . refs/pr/<n> <work dir> <IT classes>`, in the background.
* **Docs.** The site page, Javadoc and FAQ match the new behavior.
* **Claims need proof.** Back a claim about behavior with a probe in the snapshot (`run_probe.py` of `dbunit-review-code-find`). For a pull request large enough to need sweeps, mutation runs or a findings plan, say so and offer `dbunit-review-code-find` on the range `<merge base>..refs/pr/<n>`.

Report the findings in chat, ranked by severity, each with `file:line` at the head, what goes wrong with an example, and the fix you suggest.

**A contributor's pull request.** Also write the findings as draft review comments to `<work dir>/pr<n>-review.md`: one per finding, with the path and line at the head, in plain friendly text, without a signature, as the maintainer's own words. Post them only when the user asks, as one review: `gh api repos/dbunit/dbunit-extension/pulls/<n>/reviews -X POST --input <json>` with `commit_id` (the head SHA), `event` `COMMENT` (or `REQUEST_CHANGES` when the user says so), a `body`, and a `comments` array of `path`, `line`, `side: RIGHT` and `body`. GitHub rejects the whole review when one comment's line is outside the diff: put a finding about an unchanged line in the review `body` instead. Put every `@Annotation` in backticks: a bare `@name` notifies that GitHub user.

## What this skill does not do

* Fix the feedback: `dbunit-review-address`.
* Merge, approve, push, re-run CI or resolve threads, unless the user asks for that one action.
* Change the issues: `dbunit-review-issues-status` after the merge, `dbunit-issue-create` for a new problem found in the review.

The fetch leaves `refs/pr/<n>` in the repository; `git update-ref -d refs/pr/<n>` removes it.
