---
argument-hint: '[feature name or document paths] [focus]'
name: dbunit-review-feature-docs
description: Reviews a dbUnit feature's requirements and design documents (docs/requirements and docs/designs) against the rules of docs/README.adoc - whether the requirements hold only behaviour and constraints, whether the design holds only how, whether the design meets every requirement, whether the two are consistent with each other and with the code, and whether they are ready to build from. A script does the mechanical checks (IDs, citations, the trace table, mechanism and process wording, serial commas); a checklist covers the judgement, and every behavioural claim is probed. Findings that need a choice become rows in the feature's decisions document. Use it whenever the user asks in the dbUnit repo to review, check, or verify requirements or design documents, whether a design covers the requirements, whether the documents are complete enough to implement, or to find gaps between them. Do not use it to decide the rows it writes (dbunit-feature-decide), to write the implementation plan (dbunit-feature-plan), or to review code for bugs (dbunit-review-code-find).
---

# Review a feature's requirements and design

Paths such as `scripts/` and `references/` are relative to this skill's folder, `.claude/skills/dbunit-review-feature-docs/` in the repository. The shell starts at the repository root. Run Python as `python -I -X utf8 <script>`.

Read `docs/README.adoc` first: it holds the rules this review applies. `references/feature-docs-checklist.md` holds the judgement items, each with an example of what it finds.

## What the result is

* A verdict in chat on four questions: does each document do its job; does the design meet every requirement; is the pair ready to build from, and what blocks it; and what comes next.
* Rows in the feature's decisions document for every finding that needs a choice, in a new review section.
* A list of the fixes that need no choice. Apply them only when the maintainer asks; once applied, the review section lists them as done without a row.

## 1. Gather

* The documents: `docs/requirements/<feature>-requirements.adoc` and `docs/designs/<feature>-design.adoc`. The decisions document is in `$DBUNIT_PLANS_DIR/todo/`, under the release folder; find it by the feature's name.
* Read the Status cell of every row of the decisions document on disk, as the maintainer edits them. A TODO row that says it changes requirement IDs gates readiness: list each such row with the IDs it changes.
* Note the head: `git rev-parse --short HEAD`. Every claim about the code is at that commit.
* Read the feature's checklist, `<feature>-checklist.adoc` next to the decisions document (rules in `docs/README.adoc`).

## 2. Run the script

```
python -I -X utf8 .claude/skills/dbunit-review-feature-docs/scripts/check_feature_docs.py <requirements> <design> --json <work>/feature-docs.json
```

`--not-design SC,DO` (the default) names the ID prefixes whose rows the design does not meet, such as usage scenarios and documentation. The script exits 1 on an ERROR.

* **ERROR** `req-id-duplicate`, `trace-missing-id`: fix them.
* **WARN** `design-uncited`: the input of step 4. `design-no-trace`: a gap until the trace table exists. `design-unknown-id`: a citation of an ID the requirements lack, often a stale one. `req-internal-type`, `req-mechanism-wording`, `req-process-wording`: read the line; a constraint may name a mechanism on purpose. `req-fails-undefined`: the introduction should define "fails".
* **NOTE** `serial-comma`: a hint, often a pair or a clause. Read each.

After a change to `check_feature_docs.py`, run `python -I -X utf8 .claude/skills/dbunit-review-feature-docs/scripts/test_check_feature_docs.py <empty work dir>`. It must print that every rule behaves. A new rule needs a breaking case and a passing case in it.

## 3. Does each document do its job

Walk the checklist's role items over every row and paragraph: behaviour or constraint in the requirements, mechanism in the design, process in neither. Separate a constraint the maintainer set on purpose, such as "the annotations drive the existing classes", from a mechanism that leaked; calling a constraint a leak is wrong.

Answer "only what is needed" too: a requirement that a TODO row may cut is open, and the answer waits on that row.

## 4. Does the design meet every requirement

Sort each uncited ID into one of four groups:

* **Covered, ID not cited:** the design says how, without the ID. Add the ID.
* **Met without new code:** JUnit, Spring, JDBC, or an existing class already does it. The design's section for these gets one line naming what meets it. Check the claim in the code, or probe it.
* **Real gap:** nothing says how. A finding.
* **Not a design topic:** process or documentation. It belongs in the plan.

Then read each design section whose claim rests on code that exists at the head, and check it against the code: a precedence rule, a cache, which path uses a class. A difference is either planned work, which a decided row names, or an error in the document.

## 5. Consistency

Read the rows against each other, against the decided rows and their Amended lines, and against the code: the checklist's consistency items. Two rows that cannot both hold are a contradiction; call it that. An order that never decides anything, a list called "only" that misses a case, and a row whose wording the code contradicts are incomplete or wrong wording; call them that. A wrong row is a finding even when the fix is obvious, if it changes what the feature promises.

## 6. Probe

A finding that rests on how JUnit, Spring, a driver, or dbUnit behaves needs a probe: a small program that shows it, with the recipe of `dbunit-review-code-find`. Put the probe in the decisions document's probes folder, and name the version it ran on in the row. A claim read only from source says so.

## 7. Write the rows

In the decisions document, add a section `[#review-<n>]` after the last review section:

* An introduction: what the maintainer asked, the head, the probes, and the list of fixes done without a row.
* A table with the columns ID, Status, Claude Recommendation, Title, Today, and Options, by the rules of `docs/README.adoc`. Continue the document's row numbers; never reuse one. Status is TODO. Today says what happens now with an example; each option says what the user writes and sees and what is lost and kept, and the pick says why. Each row names the rows it waits on.
* Update the document's layout paragraph and its summary list to name the new section.

## 8. Report

In the checklist, set the documents-reviewed row to Done with the date and the review section, the every-row-decided row to Doing when the review added rows, and the evidence of the checks row to the script's counts at the head.

In chat: the verdict on the four questions; the counts (IDs, cited, uncited, real gaps); the blockers, as TODO rows and the IDs they change; the new rows, each in a line; and the fixes that need no choice. Name which findings already have a row and which are new. End with one question that names the edits on offer and the files they change.

## What this skill does not do

It decides nothing; the maintainer decides the rows, with `dbunit-feature-decide`. It does not write the implementation plan (`dbunit-feature-plan`), review code for bugs (`dbunit-review-code-find`), or commit anything unless asked.
