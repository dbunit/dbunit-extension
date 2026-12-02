---
argument-hint: '[plan] [findings and options]'
name: dbunit-review-code-fix
description: Executes a dbUnit "Code Review Findings and Fix Plan N" document. It implements the chosen options test first, places each change as a fixup!, amend! or ordinary commit, prepares or creates the GitHub issues the plan calls for, verifies with an autosquash dry run, the unit suite, javadoc, checkstyle and the database profiles, and records Status and Processed notes in the plan. Use it whenever the user asks in the dbUnit repo to process, do, perform or execute a findings plan or some of its findings ("do plan 48 per your recommendations", "process F2 and F4 with option B", "perform the plan"). Do not use it to write a new plan (dbunit-review-code-find) or for GitHub PR review threads.
---

# Process a dbUnit findings plan

Paths such as `scripts/` are relative to this skill's folder, `.claude/skills/dbunit-review-code-fix/` in the repository. The review skill's scripts are in `.claude/skills/dbunit-review-code-find/scripts/`. The shell starts at the repository root.

A findings plan was written so that this session can execute it without the review's context. The plan is the spec. Its "Instructions for the processing agent" section, the repository `CLAUDE.md`, and the user's words in chat are the rules, in rising order of authority.

## 1. Before touching anything

* Read the whole plan, including every finding's *Commit as*, *Tests* and options.
* Check the checkout:
  * `git status` shows only the untracked local files the plan names.
  * The branch is the plan's.
  * `git log --oneline -1` matches the plan's head.

  The branch may have been rewritten since the plan was written, for example autosquashed. Find the targets by subject (`git log --format='%h %s' main..HEAD | grep -F '<subject>'`) and say that they moved.
* Make a backup branch, `backup/<branch>-<yyyymmdd>-preplan<N>`. Work on the plan's branch, never on `main`.
* **Decisions.** Implement a finding marked *Needs maintainer decision: No* as written. Implement the others only with the option the maintainer chose.
  * "Per your recommendations" means the options marked recommended.
  * If a needed choice is missing, ask. First explain what happens today with a small example, then each option's good and bad, then your pick. The plan's option text is shorthand.
  * An option to "keep" is implemented by recording `No action`.

## 2. Follow the plan's order and method

The plan's order and method, and the maintainer's words, win over a better idea of yours. If the plan turns out to be wrong at a point, stop and ask before doing it another way. Examples: a sentence it asks for would be false, a target commit does not fold, or a fix needs another file. Small, forced deviations, such as an extra test file or a different hunk owner, can go ahead. Record each one in the finding's *Processed* paragraph and in the final report.

Deviations and new findings that need a decision become the next findings plan, written with the `dbunit-review-code-find` skill. Offer to write it.

## 3. Each finding: test first

1. Write the new tests from the plan's *Tests* and run them on the unfixed code. They must fail for the reason the finding gives. A test that passes before the fix tests nothing.
2. Make the fix, then run the touched test classes and the plan's probe on a compiled copy (`.claude/skills/dbunit-review-code-find/scripts/run_probe.py`; `snapshot.sh` for the copy).
3. For a new rule, mutate one line of the fix (flip a guard, change a constant). Check that exactly the intended tests fail, then revert the mutation.
4. Update the docs and Javadoc the finding names, in the same commit as the code.
5. Released code gets a `changes.xml` action, as `CLAUDE.md` describes, written as one plain-text line. When it brings a theme that the release's `description` attribute does not name yet, extend the description too. Unreleased code gets neither.

**Editing files.** On Windows with `core.autocrlf=true`, the working tree is CRLF, and multi-line exact-match edits often fail. Use `python -I -X utf8 .claude/skills/dbunit-review-code-fix/scripts/crlf_edit.py <spec.py>`. It applies `EDITS = [(path, old, new)]` written with LF line ends, requires each `old` to occur exactly once, keeps each file's line ending, and writes nothing unless every edit applies.

**Rules reviews keep catching**, beyond `CLAUDE.md`:
* Write Javadoc and docs in the active voice. Sweep added lines by eye; a regex misses wrapped lines.
* Don't use `final` on classes.
* Use neutral table names (ACCOUNT, CUSTOMER, TRANSACTION).
* dbUnit never commits or rolls back a transaction it did not begin.
* A likely misconfiguration fails with an explanation; it never passes silently.
* The same annotation behaves the same in the JUnit and Spring bindings.

## 4. Commits

Follow the commit rules of `CLAUDE.md`. They cover message format, fixups, atomic topics, `changes.xml` and other authors' commits. In addition:

**Placement.** Re-check the plan's *Commit as* against the current tree. Run `python -I .claude/skills/dbunit-review-code-find/scripts/blame_owners.py . HEAD main <file> <from> <to>` on the lines each hunk changes:
* Lines owned only by `main` get an ordinary commit.
* Otherwise the change is a `fixup!` of the latest branch owner of the changed lines.
* A hunk that uses something a later commit added goes into that later commit.

**Placement traps:**
* A `changes.xml` action is one long line that several commits rewrite. Its hunk goes in its own `fixup!` of the last commit that touched that line.
* Edits that touch a line a later commit changed conflict. So does an insertion where a later commit also inserted. Narrow the hunk, keep the neighbouring lines byte-identical, or move the hunk to the later commit.
* An ordinary commit that edits a line a fixup also edits must be created after that fixup.

**Messages.** When fixups make a target's message untrue, add one `amend!` per target, created after that target's last fixup. It holds the full new message after its `amend! <subject>` line and keeps the original trailers. Commit with `git commit -F <message file>`. Stage an explicit file list per commit, and run `git status` before each commit.

**Issues.** Only released code gets an issue (check with `git tag --contains <owner>`). Create it only once the maintainer has chosen an option that needs one. Creating an issue with labels, a milestone and an assignee needs triage rights on `dbunit/dbunit-extension`; check with `gh api repos/dbunit/dbunit-extension --jq .permissions`.
* **With triage rights:**
  * Copy labels, type and assignee from a sibling issue: `gh issue view <n> --json labels,assignees,milestone,issueType`.
  * The milestone is the next minor release, not the `changes.xml` SNAPSHOT version. Look up its number with `gh api repos/dbunit/dbunit-extension/milestones`.
  * Create the issue with `gh api repos/dbunit/dbunit-extension/issues -X POST -F "body=@<file>" -F milestone=<n> -f type=Bug -f 'labels[]=...' -f 'assignees[]=...' -f 'title=...'`.
* **Without triage rights:** write the title, body and suggested labels into the finding's *Processed* paragraph for the maintainer to file, and leave `Refs:` and the `changes.xml` issue number for later.
* Write the body in Problem / Steps to reproduce / Actual result / Expected result form, about the committed code only, with no bare `@names`.
* A placeholder "reuse me" action in `changes.xml` reserves an issue number. Repurpose it instead of creating a new issue.

## 5. Verify, in proportion

* **Autosquash dry run.** Run `bash .claude/skills/dbunit-review-code-fix/scripts/dryrun_autosquash.sh . <work dir>`. It must report no conflict, an equal tree, no leftover fixups, and unchanged authors and dates. A conflict stops at the first one, so fix it and run again. Afterwards remove the worktree and the `dryrun-squash` branch.
* **Fixup targets.** At each rewritten fixup target in the dry-run worktree, compile and run the touched test classes. Do this only at the targets, not at every commit. Compile every commit only when a fixup renames or removes something later commits use, and ask before you do.
* **Tip checks.** Run `bash .claude/skills/dbunit-review-code-fix/scripts/verify_copy.sh . <work dir> <name>` in the background. It runs the unit suite, javadoc with no new warnings, checkstyle with 0 errors, `changes:changes-validate`, and a test compile against the oldest supported versions (`-Poldest-supported-versions`), which fails on a JUnit or Spring API newer than the documented minimum. Also run `SiteAsciiDocTest` after doc edits.
* **Probes.** Rerun the plan's probes on a compiled copy of the fixed tree and append the output to the plan's `probe-results.txt`.
* **Database profiles.** For anything that touches JDBC, SQL, metadata or type handling, run `bash .claude/skills/dbunit-review-code-fix/scripts/its_all_profiles.sh . HEAD <work dir> <touched IT classes>` (Docker needed). Run the whole IT suite on hsqldb as well. Code that is not database-specific needs one hsqldb `clean verify`. Read the "Tests run:" lines, not only the exit codes.

Run long jobs in the background and wait for the completion notice; polling them across many turns costs tokens.

## 6. Record and report

**In the plan doc**, edited with `crlf_edit.py`:
* Flip each Summary Status cell as its commit lands, not at the end. Use exactly `TODO`, `Doing`, `Partial Done`, `Done <hash>` or `No action`.
* Add a `*Processed (<date>).*` paragraph under each finding. Cover the option taken, the commits, the issue, the verification, and any deviation with its reason.
* Add a `|Processed |` row to the header table: the date, the options, the number of commits, "nothing is pushed", and the backup branch.

**Leave alone.** Don't move the plan or touch a considered table; those are separate requests.

**Report** in this order:
1. Take every hash from a fresh `git log --oneline main..HEAD` run after the background work ended. Hashes noted earlier may have moved. If they did, `git reflog --date=iso` and `git patch-id --stable` show what moved.
2. List the commits, the issues, the verification results, and the deviations.
3. Offer the next steps: the deviations plan, and squashing.

**Squashing**, only when asked:
1. Make a backup branch.
2. Run `GIT_SEQUENCE_EDITOR=true git -c rerere.enabled=false rebase --autosquash main`. Without `-i` it needs no editor. Some GUI clients drop `amend!` messages, so use the command line.
3. Check that the tip tree equals the pre-squash tip and that `Refs:` lines survived.

Never push and never open a pull request unless told to.
