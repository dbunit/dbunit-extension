---
argument-hint: '[feature] [release folder]'
name: dbunit-feature-plan
description: Writes a dbUnit feature's implementation plan from its decided requirements and design - the change to each component against a named commit (keep, rename, move, change, add, or remove), phases that each name the requirement IDs they build and the tests that prove them, where each commit goes by the CLAUDE.md commit rules, the checks of each phase and before the merge, a Status column, and the notes a building agent needs. It writes the plan only when no decisions row is open and the design's trace table has no gap. Use it whenever the user asks in the dbUnit repo to write, draft, or update the implementation plan, the build plan, or the phases of a feature, or to say what is left before a feature can be built. Do not use it to review the requirements and design (dbunit-review-feature-docs), to decide rows (dbunit-feature-decide), to build the phases, or for a code findings plan (dbunit-review-code-find).
---

# Write a feature's implementation plan

The shell starts at the repository root. `docs/README.adoc` holds the rules of the plan (its Rules for the Implementation Plan) and of the documents it builds from.

## Preconditions

Read the feature's checklist (`<feature>-checklist.adoc` next to the decisions document) first. Check these before writing; when one fails, report what blocks the plan and stop.

* **No open row.** Read every row's Status cell of the feature's decisions document on disk (`$DBUNIT_PLANS_DIR/todo/<release folder>/`). Every row other than `Skip` has a Decided line. A decided row whose outcome is not yet in the requirements or the design is open too.
* **No gap.** Run the script of `dbunit-review-feature-docs` on the pair. It reports no `design-uncited`, `design-no-trace`, or `trace-missing-id`.
* **Committed.** The requirements and the design are committed (`git status`), so that the plan names the commit it reads them at. When they are not, offer the commit.

## Where it goes

`$DBUNIT_PLANS_DIR/todo/<release folder>/<feature>-implementation-plan.adoc`, never in the repository. Name the head commit at the top: every line number in the plan is at that commit.

## What it holds

1. **Sources.** The requirements, design, and decisions documents, and the commit at which the plan reads the code.
2. **Components.** A table with the columns Component, Change, Requirement IDs, Rows, and Now. Change is keep, rename, move, change, add, or remove. Now is the file at the head commit, or "new". Every type the design names has a row; so does every class the change removes.
3. **Phases.** One table per phase with the columns ID (such as `P2.3`), Status, Step, Requirement IDs, Tests, and Commit. A step is one commit's worth of change, with its documentation and its `changes.xml` in the same step. Tests names the test classes and methods that prove the IDs, new or changed, by the naming rules of `CLAUDE.md`; a probe that shows a row's behaviour becomes one of them. Commit names where the step goes (below). Status is `TODO`, `Doing`, `Partial Done`, `Done` with the commit hash, or `Skip`.
4. **Checks.** Those of each phase and those before the merge, including the process items that the requirements leave to the plan: the usage scenarios' integration tests and the profiles they run on, a sweep of the messages, and the CI jobs.
5. **Notes for Processing.** A flat list for the building agent (below).

## Phases

* Put renames, moves, and small API first, so that later phases use the final names.
* Group the steps that share a mechanism or a class, so that one session holds what it needs.
* One phase per session, ending in verified local commits that the maintainer reviews before the next. Never push.
* Name a model for each phase: one that is specified to the letter can go to a smaller model; one that rests on JUnit, Spring, or driver internals, or on the optional-library linkage rules, goes to the strongest, as a wrong guess there passes the unit tests and fails later. Whichever model builds a phase, a review of its commits with `dbunit-review-rules` and a read of the diff against the requirement IDs comes before the next.
* Name the order inside each phase, and say once that the phases rule over any other order the decisions document gives.

## Where each commit goes

For each step, find the commits not yet on `main` that touch its files: `git log --oneline main..HEAD -- <files>`, then `git show` each, and `git blame main..HEAD -L <lines>` for the lines it changes.

* A change to lines that a branch commit introduced is a `fixup!` of that commit (`amend!` when its message must change).
* A change to code on `main` or released is a commit of its own.
* Code on `main` but in no release changes no released behaviour: no `!`, no `BREAKING-CHANGE` footer, and no GitHub issue. Reword the `changes.xml` actions of the release that name the changed API instead of adding actions; remove the action of a removed feature.
* Never a `fixup!` of another author's commit without the maintainer's approval.

## Notes for Processing

Write these into the plan, each fitted to the feature:

* Read every Status cell on disk first. A `Skip` row is out of scope; only decided rows are built. The Decided line in a row's title cell rules, with the Amended lines under it; an Options pick that differs from it is history.
* Line numbers are at the named commit. An autosquash moves lines and hashes, so find each place by its text.
* A rename uses `git mv`, and finds every mention of the old name: code, messages, test names, site pages, anchors, `site.xml`, and `changes.xml`.
* A prototype patch is evidence, not code. Apply it to a snapshot of the commit it was made on to read it, and port it by hand, with Javadoc and tests by the repository rules.
* Tests that pin a behaviour the decisions change are changed, not kept.
* Verify each step: the unit tests, javadoc, checkstyle, `package site` with `SiteAsciiDocTest` when a site page changes, and the database profiles the step touches.
* Set each step's Status as it lands: `Doing`, then `Done` with the commit hash.

## Report

In the checklist, set the plan-written row to Done with the plan's path, and the build row's evidence to the plan's phases; the build's per-step status stays in the plan.

In chat: the path of the plan, the phases each in a line with its IDs and model, the steps that are `fixup!` commits and of which commits, and anything the preconditions left open. Commit nothing; the plan is not in the repository.

## What this skill does not do

It does not review the documents (`dbunit-review-feature-docs`), decide rows (`dbunit-feature-decide`), or build a phase.
