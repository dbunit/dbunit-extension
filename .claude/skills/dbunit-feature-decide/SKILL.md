---
argument-hint: '[feature or decisions document] [rows to write or decide]'
name: dbunit-feature-decide
description: Keeps a dbUnit feature's decisions document - the open design questions of a feature, each a row with what happens today, the options with their good and bad, a recommendation, and the maintainer's decision - and walks the maintainer through deciding rows one at a time, recording each decision as it is made and carrying it into the requirements and design documents. Every behavioural claim in a row rests on a probe. Use it whenever the user asks in the dbUnit repo to write up a design question or a decision row, add review findings as rows, step through, present, or decide open rows, record a decision, or update the requirements and design after decisions ("let's decide F28 to F37", "add a row for this", "walk me through the open rows"). Do not use it to review the requirements and design documents (dbunit-review-feature-docs), to write the implementation plan (dbunit-feature-plan), or for a code findings plan (dbunit-review-code-find and dbunit-review-code-fix).
---

# Keep a feature's decisions and decide them

Paths such as `references/` are relative to this skill's folder, `.claude/skills/dbunit-feature-decide/` in the repository. The shell starts at the repository root.

`docs/README.adoc` holds the rules of the decisions document and of the requirements and design documents that decisions change. `references/criteria.md` holds the criteria the maintainer decides by; read it before writing a recommendation.

## The document

* It lives in `$DBUNIT_PLANS_DIR/todo/<release folder>/`, named for the feature, and never in the repository. Its probes live in a folder next to it, named for the document with `-probes`.
* Each row has the columns ID, Status, Claude Recommendation, Title, Today, and Options. Rows are grouped in sections, one per review or topic, each with a short introduction: what was asked, the head commit, and the probes.
* Row IDs are the document's own (a letter and a number, such as F38). Continue them; never reuse or renumber one.
* Status is `TODO`, `Doing`, `Partial Done`, `Done` with the commit hash, or `Skip`. Claude Recommendation is `Do` or `Skip`, and the Options cell says which option `Do` means.
* The document keeps a layout paragraph and a summary list near the top. Update both whenever a section is added or a group of rows is decided.

## Before any step

* Re-read every row's Status cell from the file on disk. The maintainer edits them while you work. A `Skip` row is out of scope: never offer it, and never build it.
* Read the feature's checklist, `<feature>-checklist.adoc` next to the decisions document. When the feature has none, create it with the stages and columns of the rules in `docs/README.adoc`.
* Before regrouping or rewriting more than a row, copy the document to the session scratchpad as a backup.

## Write a row

1. **Today.** What happens now, with a short, concrete example: what the user writes and what they see. Name the code at a commit (`file:line at <hash>`) or the probe that shows it.
2. **Probe.** A claim about behaviour (JUnit, Spring, a driver, or dbUnit) needs a small program that shows it, run before the row is written. Name the probe sample and the version it ran on. A claim read only from source says so.
3. **Options.** Use letters, A first, with the pick marked `(pick)`. Each option says what the user writes and sees and what is lost and kept against the last release, not against the unreleased head. Say plainly when an option changes released code. When an option drops a feature, say whether adding it later breaks anyone.
4. **Recommendation.** Pick by `references/criteria.md`, and give the one question that decides between the options. List the build work as information, never as the reason for a pick.
5. **Dependencies.** Name the rows a row waits on, and the requirement IDs it would change.

## Decide rows with the maintainer

* One row at a time, in the document's order unless the maintainer names another.
* Explain first, in chat: what happens today with the example, each option's good and bad in plain words, your pick, and the deciding question. Then ask, as a pop-up (AskUserQuestion) or in text; give a code shape as a preview when the options differ in what the user writes.
* Use the document's own option letters and row IDs in chat; never invent new labels. Never label a choice by a count that one of the options changes, such as "one annotation or two" when an option also removes one.
* When the maintainer's answer shows a criterion you weighed wrongly, say so, re-weigh the rows it affects, and say which picks changed.
* Record each decision before the next row:
  * A `Decided (<maintainer>, <date>): <letter>.` line at the end of the row's Title cell, with any condition the maintainer set.
  * When a decision changes an earlier row, an `Amended (<date>, <row> <letter>): <what changes>.` line under that row's Decided line. The Decided line and its Amended lines rule over the row's Options text.
  * Set Status as the maintainer says: a decided row stays `TODO` until its work lands; a row decided against is `Skip`.

## Carry decisions into the documents

After a group of rows is decided, change the requirements and the design to match, by the rules of `docs/README.adoc`: a decided behaviour becomes requirement text, a decided mechanism becomes design text, and a rejected option goes to the right "Considered but Rejected" list with its reason in one line. Keep requirement IDs; a removed requirement's ID is not reused. Then run the script of `dbunit-review-feature-docs` on the pair, and fix what it finds.

## Report

In the checklist, set the every-row-decided row: Doing while a row is open, Done when none is. After carrying decisions into the documents, set the row of the checks from the script's counts. A question with no row yet goes in the items outside the stages.

In chat: the rows written or decided, each in a line with its letter; the rows still open and what they wait on; and the requirement and design changes made. Commit nothing unless asked; the decisions document is not in the repository.

## What this skill does not do

It does not review the requirements and design documents for gaps (`dbunit-review-feature-docs`), write the implementation plan (`dbunit-feature-plan`), or build anything. It never records a decision the maintainer did not make.
