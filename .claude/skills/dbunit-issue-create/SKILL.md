---
argument-hint: '[problem or feature] [similar issue] [milestone]'
name: dbunit-issue-create
description: Prepares and creates a dbUnit GitHub issue the repository's way - checks that the code is released (a defect only in unreleased code gets no issue), searches open and closed issues for duplicates, writes the body in the Problem / Steps to reproduce / Actual result / Expected result form about committed code only, takes the labels, type and assignee from a sibling issue, sets the next minor release as the milestone, and creates it only after a dry run the user approved. Use it whenever the user asks in the dbUnit repo to create, file, open or raise a GitHub issue, to record a problem found in passing (a flaky test, an unrelated bug, tech debt, a docs error), or when another dbUnit skill needs an issue number (dbunit-review-code-fix, dbunit-issue-work, dbunit-review-address). Do not use it to check or fix the state, labels or milestones of existing issues (dbunit-review-issues-status) or to work on an issue (dbunit-issue-work).
---

# Create a dbUnit GitHub issue

Paths such as `scripts/` are relative to this skill's folder, `.claude/skills/dbunit-issue-create/` in the repository. The shell starts at the repository root. Run Python as `python -I -X utf8 <script>`. The tracker is `dbunit/dbunit-extension`.

## 1. Decide whether an issue is due

An issue exists for the users of a release. Create one only for a feature, a bug, or work that changes files, never for a verification task. Before writing one:
* **A bug only in unreleased code** (on the branch or on main, in no release tag) gets no issue. It is fixed as a `fixup!` of the commit that introduced it, and the commit is the record. The script checks this from the lines the bug is about.
* **A bug the session found and fixed itself** gets an issue only when the user asks, or when it changes behavior users of a release see.
* **A reserved number.** A `changes.xml` action whose text says REUSE ME holds an issue number for the next item. Repurpose that issue (`gh issue edit <n> --title ... --body-file ...`) instead of creating one; the script points it out.
* **One issue per area.** Findings of the same component and behavior share one issue; distinct fixes get their own.

## 2. Write the body

Write it to a file in a temporary folder, never in the repository. For a Bug: `## Problem`, `## Steps to reproduce`, `## Actual result`, `## Expected result`. For a Feature or Task: at least `## Problem`, then what to add or change. Issue 1031 is a good model.
* Describe the committed code only: name no file, class or plan document that is not committed, and no conversation or review round.
* Put every `@Annotation` and code name in backticks. A bare `@name` notifies the GitHub user of that name.
* Use dbUnit's own neutral names in examples (`ACCOUNT`, `CUSTOMER`, `TRANSACTION`), never names from a customer's code.
* Cite GitHub issue numbers, never SourceForge ids.
* Say which releases are affected when you know, such as "every release" or "since 3.4.0".

The title states the defect or the feature in one sentence, with no issue number and no period.

## 3. Dry run

```
python -I -X utf8 .claude/skills/dbunit-issue-create/scripts/create_issue.py . --title "<title>" --body-file <file> \
  --like <sibling issue> [--type Bug|Feature|Task] [--label "<label>"]... [--assignee <login>] \
  [--milestone <title>] --lines <path>:<from>-<to> [--lines ...]
```

* `--like` copies a sibling's labels, type and assignees; `--label` and `--assignee` add to them. Without a sibling, pick the labels from `gh label list -R dbunit/dbunit-extension --limit 200`: an `area:` label, `db:` for one database, `format:` for one dataset format.
* The milestone defaults to the next minor release (newest `dbunit-X.Y.0` tag plus one minor), which is not the `changes.xml` SNAPSHOT version. Pass the next patch, such as `--milestone 3.5.4`, for a fix that goes to a release branch or to a work branch cut from one. A minor's work branch that starts at a patch tag takes the default.
* `--lines` names the code a Bug is about, at `HEAD`; the script blames it and checks the owning commits against the release tags. A backport has another SHA on its release branch, so a line on main can be released though no tag contains its commit: then check the release branch and pass `--no-release-check`, saying why.
* The assignee is whoever does the work. Ask when you are not sure; CLAUDE.md wants one set.

It prints the issue it would create, the similar issues with a word-overlap score, notes and every `PROBLEM`, then the exact command. It exits 1 while a problem remains. Read the similar issues: a `LIKELY DUPLICATE` that is open means adding to it, not filing anew.

## 4. Ask, then create

Creating an issue is visible to everyone and notifies its assignee. Show the user the title, type, labels, milestone, assignee, the body and the similar issues, and create only after they approve, by running the same command with `--create`. It refuses while a problem remains, and without triage rights, when GitHub would drop the labels, milestone and assignee: then give the user the title, body and labels to file.

## 5. After creating

Report the number and URL. The work that references it then carries `Refs: <n>` in its commit footer and `issue="<n>"` on its `changes.xml` action, which the calling skill or the user adds.

A new issue starts in the project's Backlog. When its work starts now, or its commit is there already, set the project Status to In progress right away, without asking, with the commands of "When a commit lands" in the `dbunit-review-issues-status` skill; leave an issue for later in the Backlog. The development links are that skill's job too.
