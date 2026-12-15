---
argument-hint: '[branch or pull request] [base] [for a merge|--strict]'
name: dbunit-review-rules
description: Checks a dbUnit commit range (a branch, a pull request head, or a branch before its merge) against the repository's written rules - commit message format, commit placement, changes.xml entries, Java and test conventions, site AsciiDoc traps and line endings - with a script for the mechanical rules and a checklist for the ones that need judgement. It reports; it changes nothing unless asked. Use it whenever the user asks in the dbUnit repo whether commits, a branch or a pull request follow the dbUnit rules or the CLAUDE.md conventions, to lint commit messages or changes.xml, or as the rules step of another dbUnit skill (dbunit-review-pr, dbunit-issue-work, dbunit-review-code-find). Do not use it to find behavioral bugs (dbunit-review-code-find), to review commits for squashing (dbunit-review-commits-squash), or to check that messages and changes.xml entries are accurate for the changes (dbunit-review-commits-accuracy).
---

# Check a dbUnit commit range against the rules

Paths such as `scripts/` and `references/` are relative to this skill's folder, `.claude/skills/dbunit-review-rules/` in the repository. The shell starts at the repository root. Run Python as `python -I -X utf8 <script>`.

`references/rules-checklist.md` is the list of rules, each with its source in CLAUDE.md, the script's rule name and its level. Read it before judging hits.

## 1. Fix the range

* **Head.** `HEAD`, a branch, or a pull request: `git fetch --no-prune origin +refs/pull/<n>/head:refs/pr/<n>` (with `fetch.prune` set, the short `pull/<n>/head` form deletes the ref it fetched) and use `refs/pr/<n>`. Never check a pull request out in the working checkout.
* **Base.** `git merge-base <head> origin/main`, unless the user names another base. For a pull request, its base branch.
* The script reads only through git, so the working tree, its CRLF line endings and uncommitted changes do not matter. Commit first anything that should be checked.

## 2. Run the script

```
python -I -X utf8 .claude/skills/dbunit-review-rules/scripts/check_rules.py . <base> <head> --json <work>/rules.json
```

Add `--strict` for a merge check: leftover `fixup!`, `amend!` and `squash!` commits are then ERROR, not NOTE. It exits 1 when there is an ERROR.

It checks commit messages commit by commit, and file content on the lines the range adds, so older code does not drown the signal. When the range takes the pom to a release version, it also checks that the build timestamp changed. The diff ignores a CR at the end of a line, so a file committed with CRLF line endings shows only its real changes; the `eol-crlf-blob` rule still reports it when git would not leave the blob as it is (see the checklist).

After a change to `check_rules.py`, run `python -I -X utf8 .claude/skills/dbunit-review-rules/scripts/test_check_rules.py <empty work dir>`. It must print that every rule behaves. A new rule needs a breaking case and a passing case in it.

## 3. Judge the hits

* **ERROR** breaks a written rule. Confirm it on the line, then name the commit that introduced it: `git log -L<line>,<line>:<file> <base>..<head>`, or `python -I .claude/skills/dbunit-review-code-find/scripts/blame_owners.py . <head> <base> <file> <from> <to>`.
* **WARN** is a heuristic. Read the code: a `final` wrapper, a JavaDoc that an interface already gives, or a Logger after a constant may be right.
* Then walk the checklist's judgement items that fit the range, such as topics per commit, docs in the commit of the change, the time zone sweep for date parsing, and the database profiles for database code. Run the tools it names only where the range calls for them, and say which you skipped.

## 4. Report

In chat, ERROR first: one line per rule with its count, then each hit with its commit or `file:line` and the fix. Group hits a single change fixes, such as one reworded commit message or one file's line endings. For each fix, say how it lands:
* a change to a commit not yet on main: a `fixup!` of that commit, or an `amend!` for its message;
* a change to code on main or released: a commit of its own.

Make no change, commit, push or comment unless the user asks. When asked, follow CLAUDE.md for the commits.

## What this skill does not do

It does not judge whether the code is right; that is a code review (`dbunit-review-code-find`, or `/code-review` for a quick look). It does not reorder or squash commits (`dbunit-review-commits-squash`), and it does not check issue state on GitHub (`dbunit-review-issues-status`). It does not check that a message or a `changes.xml` entry is true of the change (`dbunit-review-commits-accuracy`).
