---
argument-hint: '[pull request] [post replies]'
name: dbunit-review-address
description: Addresses the review feedback on a dbUnit pull request - from people and from the review bots (Codex, CodeRabbit, Sourcery). It collects every unresolved thread, review summary and conversation comment with all pages fetched, checks each claim against the code instead of trusting it, sorts the items into blocking, suggestion, question and no change, and waits for the maintainer's decisions; then fixes test first as fixup! commits of the pull request commits that introduced each problem, verifies, drafts plain-text replies, and stops before any push. After the maintainer pushes, it checks that the pushed head holds the fixes and every commit the replies cite, then posts the replies. Use it whenever the user asks in the dbUnit repo to address, process, handle, fix or answer PR feedback, review comments or bot findings, or to post the replies after a push. It never pushes, and resolves threads only when asked. Do not use it to review a pull request yourself (dbunit-review-pr) or for a red CI run (dbunit-ci-diagnose).
---

# Address the review feedback on a dbUnit pull request

Paths such as `scripts/` are relative to this skill's folder, `.claude/skills/dbunit-review-address/` in the repository. The shell starts at the repository root. Run Python as `python -I -X utf8 <script>`. The repository is `dbunit/dbunit-extension`. Keep the work files in a temporary folder, `<work dir>`, never in the repository.

Each push re-runs the whole CI matrix and every review bot, whose quotas are small. Address all the feedback of a round before the maintainer pushes once.

## 1. Collect

```
python -I -X utf8 .claude/skills/dbunit-review-address/scripts/review_feedback.py . <n> --out <work dir>/pr<n>
```

It fetches the head as `refs/pr/<n>` and prints:
* every unresolved thread (`--all` adds the resolved ones), with its comments, the bot's own severity label, whether it is outdated, and the commit of the pull request that last changed the line;
* the review summaries, where CodeRabbit puts its nitpicks and its comments on lines outside the diff, and Sourcery its overall comments;
* the conversation comments.

It writes `feedback.json` and `replies.md`, a reply draft with one section per unresolved thread. A rerun adds sections for new threads and keeps the text already written.

When it notes that the local branch differs from the head, the maintainer has rewritten or added commits since the push: read the code and place the fixes at the local branch, not at the head.

## 2. Check every claim, then sort

A review comment is a claim. Bots misread code, cite a line the push already fixed, re-check before a push has landed, and repeat a finding in a thread and in a summary. A thread's resolved state proves nothing either way. For each item:
* Read the code it is about at the local branch, and the commit that introduced it.
* Prove a behavioral claim with a failing test or a probe (`run_probe.py` of the `dbunit-review-code-find` skill) before calling it a bug.
* Measure a style claim against CLAUDE.md and the `dbunit-review-rules` checklist, not against the bot's own guideline: where they differ, CLAUDE.md wins.

Then sort each into one of these:
* **Blocking:** a proven bug, a broken dbUnit rule, a failing check.
* **Suggestion:** a real improvement that is not required. Say what it costs and gains.
* **Question:** answer it; no change.
* **No change:** the claim is wrong, already done, or goes against a dbUnit decision or convention. Name the evidence.

Present the list in chat, one line per item with its thread, the verdict, the evidence and the fix you propose, and the options where a choice changes behavior. Wait for the maintainer's decisions.

## 3. Fix

* **Test first.** A test that fails for the reported reason, then the fix. Name tests per CLAUDE.md.
* **Placement,** by CLAUDE.md. A fix of a line a commit of this pull request introduced is a `fixup! <that commit's subject>`. Find it with `git log --oneline <merge base>..HEAD -- <file>` and `git blame` at the local branch; the script's owner line names the commit at the pushed head, whose SHA a rewrite may have changed. Use an `amend!` when the fix makes that commit's message untrue.
* **A contributor's commit** gets no fixup without the maintainer's approval: make a commit of its own and say why.
* **Code that is on main or released** gets a commit of its own, with an issue and a `changes.xml` action when users of a release see the change (`dbunit-issue-create`).
* **Docs and tests** of a fix go in the same commit as the fix.

## 4. Verify, in proportion

* The touched test classes, then `./mvnw clean test`.
* For JDBC, SQL, metadata or type handling, the touched ITs on every profile in a throwaway copy: `bash .claude/skills/dbunit-review-code-fix/scripts/its_all_profiles.sh . HEAD <work dir> <IT classes>`.
* The rules: `python -I -X utf8 .claude/skills/dbunit-review-rules/scripts/check_rules.py . <merge base> HEAD`. A leftover `fixup!` is expected here until the maintainer squashes.
* An autosquash dry run in a throwaway worktree, as the `dbunit-review-code-fix` skill does: the fixups apply cleanly and the final tree is unchanged.

## 5. Draft the replies and stop

Fill in `<work dir>/pr<n>/replies.md`, one section per thread you answer, and a `## pr` section for an answer to a review summary or conversation comment.
* Plain technical text in the maintainer's voice, with no signature or attribution line, and no "Claude".
* Say what changed and why, or why nothing changed, with the evidence. Name the fix by its commit subject: the maintainer's squash changes the SHA, so the SHA goes in after the push.
* Put every `@Annotation` and code name in backticks. A bare `@name` notifies that GitHub user.
* Leave `resolve: no` unless the maintainer asks to resolve.

Report the triage, the commits, the verification and the path of `replies.md`. Do not push, squash, post or resolve. CLAUDE.md: reply only after the code is pushed.

## 6. After the maintainer pushes

1. Run step 1 again. The push may have drawn new bot comments, and a bot may have answered a thread already.
2. Put the SHAs into the replies: `git log --oneline <merge base>..refs/pr/<n>`, matching each fix by its commit subject.
3. Dry run:
   ```
   python -I -X utf8 .claude/skills/dbunit-review-address/scripts/post_replies.py . <n> <work dir>/pr<n>/replies.md
   ```
   It refuses while the local branch is not the pushed head, a reply cites a commit the head does not hold, has a bare `@name` or a signature, or answers a thread that is resolved or not on the pull request.
4. Show the maintainer the dry run. Posting is public and notifies the reviewers: run it with `--post` only after they approve. It resolves only the threads marked `resolve: yes`, and reads the threads back. Codex never resolves its own threads; CodeRabbit may resolve or re-open one by itself after a push.

The fetch leaves `refs/pr/<n>` in the repository; `git update-ref -d refs/pr/<n>` removes it.
