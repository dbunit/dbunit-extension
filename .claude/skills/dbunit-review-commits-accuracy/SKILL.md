---
argument-hint: '[base] [findings to apply]'
name: dbunit-review-commits-accuracy
description: Reviews every commit of a dbUnit branch for whether its message and its changes.xml actions are accurate for what the code does, and fixes what the maintainer approves with amend! and fixup! commits. It reads each commit's diff as it will land after the autosquash, checks the message's claims, omissions, type, scope, breaking marker and Refs, checks each changes.xml action the range adds or rewords against the code at the head, and records what passed so that a re-run covers only new or changed commits. Use it whenever the user asks in the dbUnit repo whether commit messages or changes.xml entries are accurate, current or true to the changes, to review or update them before a merge to main, or to prepare a branch for merge. Do not use it for message and changes.xml format rules (dbunit-review-rules), to find commits to squash (dbunit-review-commits-squash), or to find bugs (dbunit-review-code-find).
---

# Review the accuracy of a dbUnit branch's commits

Paths such as `scripts/` are relative to this skill's folder, `.claude/skills/dbunit-review-commits-accuracy/` in the repository. The shell starts at the repository root. Run every Python script as `python -I -X utf8 <script>`.

The maintainer merges to `main` by rebase, which keeps every commit. So each message and each `changes.xml` action must be true when it lands. Run this review before every merge, after any squash review, because a squash writes new messages.

## Settings

`DBUNIT_PLANS_DIR` (set in `.claude/settings.local.json` under `"env"`) holds two files. If it is unset, ask where to write them.
* `<branch>-commits-accuracy-review.adoc`, the findings.
* `commits-accuracy-checked.tsv`, the ledger of what passed, shared by all branches. Only `scripts/accuracy_ledger.py` writes it.

## 1. Fix the range

* **Head and base.** Run `git log --oneline -1` before you start and again before you write hashes, as the maintainer may rewrite the branch in the same checkout. The base is `git merge-base <head> origin/main`, unless the user names another.
* **Review what lands.** When the range has `fixup!`, `amend!` or `squash!` commits, run `bash .claude/skills/dbunit-review-code-fix/scripts/dryrun_autosquash.sh . <work dir> <base>` and review `<base>..dryrun-squash`. It dry-runs the checked-out branch. It must report no conflict and an equal tree. A `squash!` commit leaves a combined message that someone must write: report it as a finding.
* **What is left to do.** `python -I -X utf8 scripts/accuracy_ledger.py status . <base> <head or dryrun-squash> <ledger>` lists each commit (`c<n>`), each action the range adds or rewords (`a<n>`), and each release element whose actions or description the range changes (`d<n>`) as checked or `UNCHECKED`. Review the unchecked ones. An action is also unchecked while a commit that names its issue is, and a release is unchecked again whenever one of its actions or its description changes. Judge a `d<n>` release's `description` against all of its actions, not only the new ones (step 3), and record it only when it still sums them up. A description that an earlier review found wrong and deferred to the release prep is still a finding: update that finding's proposed text for the themes added since.

## 2. Check each commit message against its diff

Read the whole diff (`git show <sha>`), not only the stat. Judge:
* **Claims.** Each statement in the subject and body is true of this commit's diff. Read the code when the diff alone does not show it. A behavior claim that reading cannot settle needs a test or a probe.
* **Omissions.** Each change a reader needs to know about has its bullet: behavior, public API, configuration, defaults, dependencies and docs of substance.
* **Final state.** Nothing tells the history of the commit's own making, such as a review round, an earlier approach or a bug that no earlier commit holds.
* **Type, scope and breaking marker.** They fit what the diff does. `!` and `BREAKING-CHANGE:` mean it removes or changes public API, a default, or documented behavior of the last release. A fix of wrong or undocumented behavior is not breaking, even when a user relied on it; its action says what such a user must change. Check the release tag, not the previous commit.
* **Refs.** Each issue named is the one this change serves (`gh issue view <n>`), and none is missing. Never create an issue here (`dbunit-issue-create`).
* **Why.** The reason given still holds, and the message names no file that is not committed.

A diff that holds two topics, or a commit that redoes another, is not a wording finding: list it for `dbunit-review-commits-squash` or for the maintainer.

## 3. Check changes.xml against the code

For each unchecked action, judge it against the code **at the head**, since a later commit can make an earlier action untrue:
* Each name, default, condition and effect it states exists and behaves that way.
* It describes a change to released behavior (`git tag --contains` on the changed lines). An action for a fix of unreleased code, or two actions that say the same, should go or merge.
* `type` and `issue` fit the commit that owns it (`status` names the owners).

Then check the range as a whole:
* A commit that changes released behavior and names an issue with no action.
* Each `REMOVED OR REWORDED` line of `status`: the new wording or the removal must be intended, and an action of a published release stays as it is.
* The release `description` still sums up the release's themes in one or two sentences.
* **Credit.** Run `python -I -X utf8 scripts/credit_check.py . <base> <head or dryrun-squash>`. Each action's `due-to` is the GitHub login of the author of the commit that owns it, its `dev` is that author when they can push to the repository (a committer) and otherwise whoever committed it, and the issue is assigned to the same logins. A commit an AI agent wrote counts as its committer's, and an action of the Dependabot changelog workflow that a bot's commit wrote is not checked. Each `CREDIT` line is a finding. Each `ASSIGNEE` line, with the `gh issue edit` command it prints, goes to `dbunit-review-issues-status`.

## 4. Record, report and wait

Write the review doc as you go, one batch of about 20 commits at a time, so that a lost session loses nothing. After each batch, record the items with no finding, on the same ref that `status` listed them on: `python -I -X utf8 scripts/accuracy_ledger.py record . <base> <head or dryrun-squash> <ledger> c1-c14 c16 a3 d1`.

The doc has one table: number, commit subject or action line, what is wrong with its evidence, the current text, the proposed text, Claude Recommendation (`Do` or `Skip`), and Status rightmost. Status is `TODO`, `Doing`, `Partial Done`, `Done <hash>` or `No action`. "Skipped" is the maintainer's value: keep it, and never set it yourself. A proposed message is the whole new message, in the CLAUDE.md format.

Review in this session. Start subagents for the batches only when the user asks, as each one costs a cold start; check each finding they report before you list it.

Report the counts reviewed, passed and found, the findings in order of how misleading they are, and what you could not check. Change nothing until the user says which findings to apply.

## 5. Apply, when told to

Work on the branch itself, never on `dryrun-squash`.
* **A message** gets one `amend!` commit per target, created after that target's last fixup. Write the file as `amend! <target's subject>`, a blank line, then the whole new message with the original trailers, and commit it with `git commit --allow-empty --only -F <file>`. When two commits of the range share a subject, ask: an autosquash folds into the first.
* **An action or the release description** gets its own `fixup!` of the last commit that touched the line. When only `main` owns the line, it is a commit of its own. The dbunit-review-code-fix skill's "Placement traps" apply, and its `crlf_edit.py` edits the CRLF file.
* **Credit** (`dev`, `due-to`) gets a `fixup!` of the commit that owns the action, also when a contributor owns it: the fix only credits the contributor, and the maintainer approved such fixes in general.
* **Another author's commit** keeps its author. Ask before you amend or fix up one for anything but its credit.

Then run the dry run of step 1 again, and `dbunit-review-rules` over the result. Run `status` on `dryrun-squash`, compare each unchecked item with the approved text, and record it. Record a finding the maintainer rejects too, so it is not raised again. Mark the doc's rows `Done <hash>`.

Remove the dry run: `git worktree remove --force <work dir>/dryrun && git branch -D dryrun-squash`. Squash only when asked, as the dbunit-review-code-fix skill's "Squashing" says. The records hold across it. Never push.

## Traps

* **Hashes.** A `dryrun-squash` hash exists in no branch. Name commits by subject in the doc.
* **A whole-tree claim.** "All X now do Y" needs a search of the head, not only of the diff.
* **Script changes.** After a change to `accuracy_ledger.py` or `credit_check.py`, run its test, `python -I -X utf8 scripts/test_accuracy_ledger.py <empty work dir>` or `python -I -X utf8 scripts/test_credit_check.py <empty work dir>`. It must print that every case behaves.

## What this skill does not do

It does not check message or `changes.xml` format (`dbunit-review-rules`), reorder or squash commits (`dbunit-review-commits-squash`), judge whether the code is right (`dbunit-review-code-find`), or change GitHub issues (`dbunit-review-issues-status`).
