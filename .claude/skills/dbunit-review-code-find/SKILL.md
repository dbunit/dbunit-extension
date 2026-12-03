---
argument-hint: '[range or considered rows] [focus areas]'
name: dbunit-review-code-find
description: Writes a dbUnit "Code Review Findings and Fix Plan N" AsciiDoc document for the maintainer to decide on and for a processing agent to execute. It covers a fresh bug, design and usability review of a branch range, or a re-check of chosen rows of a considered-items TODO table, with every behavioral claim backed by a probe. Use it whenever the user asks in the dbUnit repo for a findings plan, the next plan number, a fresh or unbiased review of a feature or release branch, a review plan for another agent to process, or a re-check of considered rows before a release, even without the words "findings plan". Do not use it to process an existing plan (dbunit-review-code-fix), for GitHub PR review threads, or for a quick /code-review of the working diff.
---

# Write a dbUnit findings plan

Paths such as `scripts/` and `references/` are relative to this skill's folder, `.claude/skills/dbunit-review-code-find/` in the repository. The shell starts at the repository root, so use `.claude/skills/dbunit-review-code-find/scripts/...`.

## What the result is

The output is a findings plan: an AsciiDoc file that the maintainer reads to decide each finding, and that a separate processing agent executes later without this conversation. So the plan has to stand alone. It names exact lines, says which commit each fix folds into, carries its own processing instructions, and points to probes anyone can rerun.

Earlier review rounds taught three lessons about where bugs hide:
* Several careful reading-only reviews of the same branch missed bugs that a 30-line probe found in minutes.
* Probes and mechanical sweeps (round trips, mutation runs, EngineTestKit runs) found the real defects. Read-only helper agents mostly confirmed hygiene.
* An earlier plan's "considered and not reported" list invites you to skip areas. The fresh passes that ignored those lists found the more serious defects.

The workflow below follows from these lessons.

## Settings

Two environment variables hold the per-machine settings. Set them in `.claude/settings.local.json` under `"env"`; that file is not committed.
* `DBUNIT_PLANS_DIR` is the folder that holds the findings plans and their considered tables. If it is unset, ask where to write the plan.
* `DBUNIT_JDK8_HOME` is a JDK 8 for the Java 8 sweep. If it is unset, skip that sweep and say so.

## 1. Fix the parameters

Settle these before reading any code, and ask for any you cannot derive:

* **Mode.** There are two:
  * *range review*: `<base>..<head>`;
  * *row re-check*: chosen rows of a considered TODO table, re-checked at the head.
* **Focus.** If the user names focus areas, start there and say so in the plan's header. Otherwise review the whole range; don't ask for a focus.
* **Branch and head.** Run `git log --oneline -1` right before you start, and again before you write hashes into the plan. The branch may be rewritten while you work, for example by an autosquash in the same checkout. A hash from an earlier plan may be orphaned; `git diff <old> HEAD -- <file>` still works on it.
* **Base.** Use `git merge-base <branch> origin/main` unless the user names another base. Don't trust a remembered fork point.
* **The previous release tag.** Use the newest `dbunit-x.y.z` tag. It is the baseline that decides whether a defect is released.
* **Plan number.** It is the highest N among `*-findings-plan-N.adoc` anywhere under the plans folder, plus one. If the user names the file, use that name instead.
* **Where it goes.** Put the plan next to the latest plan of its series, unless the user says otherwise. Its probes go in a `<plan name>-probes` folder next to it.

## 2. Build a snapshot

Run `bash .claude/skills/dbunit-review-code-find/scripts/snapshot.sh . <head> <work dir>/build<N>`. It makes a `git archive` copy with `target/classes`, `target/test-classes` and `cp.txt`. Probes, mutation runs and sweeps all use it.

Never build or edit in the working checkout. Someone else may be working in it, and a review changes nothing there.

## 3. Draw candidates before reading earlier plans

Work from the code, the site pages (`src/site/asciidoc`), the Javadoc and the tests. Do not start from the earlier plans or the considered tables.

Make design and usability explicit angles, not only bugs. Look for:
* configuration that is silently ignored;
* error messages that do not name the fix;
* docs examples that do not compile;
* behavior that differs between the JUnit and Spring bindings;
* a docs sentence that the code does not do;
* documented-but-dangerous behavior. "The Javadoc warns about it" is no reason to skip a silent false pass.

Read the classes earlier reviews dwelt on too, last if needed. In row re-check mode, re-read each row's code at the head. A row's facts and line numbers go stale; say so when they have moved, and say so when a probe disproves the row.

Pick sweeps from `references/sweeps.md` to fit the range. Usually that means a round trip for any reader or writer change, a mutation sweep for new rules, and EngineTestKit probes for lifecycle code. Always run the rules check of the `dbunit-review-rules` skill on the range; its ERROR hits are findings too.

## 4. Prove every behavioral claim

For any claim a finding rests on, write a minimal probe that isolates it and run it before concluding. Include a control case that must pass. Examples of such claims: nesting, shadowing, override order, connection lifecycle, caching, parameter-injection timing, what a reader does with an odd value.

Run each probe with `python -I .claude/skills/dbunit-review-code-find/scripts/run_probe.py --build <snapshot> --probe <Probe>.java`. Also run it with `--classes <released jar>`: whether the defect is also in the last release changes how the fix is committed.

Label each finding with one of these verdicts:
* **CONFIRMED**: a probe, a test run or a mutation run reproduced it at the head. Prefer this.
* **CODE TRACE**: read from the source and not run. Say why it could not be run.
* **RECORD**: a gap in the records (release notes, a deviation of an earlier processing), not in the code.

Copy each probe the plan cites into the probes folder, along with `scripts/run_probe.py`, `scripts/logback-probe.xml` and a `probe-results.txt` of the output. A later session must be able to rerun them.

## 5. Rate, place, and offer options

**Severity.** The scale is Very High, High, Medium, Low and Very Low. It measures the impact if the finding is left as it is, independent of whether it is worth doing. Put the reason in the cell: what the user loses, and what it takes to hit it.
* High: a check silently off, or a false pass.
* Medium: a plausible suite breakage, or a regression a user would hit.
* Low: a real defect on an uncommon path.
* Very Low: wording, a test gap, or history.

**Commit as.** The processing agent cannot work out placement without the full branch context, so the plan decides it. Follow the commit rules of the repository `CLAUDE.md`:
* Run `python -I .claude/skills/dbunit-review-code-find/scripts/blame_owners.py . <head> main <file> <from> <to>` on the lines each fix changes.
* Lines owned only by `main` mean an ordinary commit.
* If the fix is a consequence of a branch commit, it is a `fixup!` of the latest branch owner of the changed lines. The commit that logically caused it is the floor.
* An `amend!` is needed when the target's message would become untrue.
* A hunk that needs an API added by a later commit goes into that later commit.
* A commit by another author is never a target without the maintainer's approval.
* Say in the cell how this was decided.

**Released code.** A defect in released code needs a GitHub issue and a `changes.xml` action. Unreleased code needs neither. The plan only says this; the issue is created after the maintainer chooses.

**Options.** Every finding gets a recommended option and a test plan:
* When the fix is not obvious, offer options A, B and C, with plain good and bad for each, and mark one "(recommended)".
* "Keep it" is a legitimate option when the evidence supports it.
* Judge options by what users expect and by usability. The same annotations should behave the same in both bindings, with no bleed-over between tests, and a likely misconfiguration should fail with an explanation rather than pass.
* "It is already reviewed" is no argument for keeping code.

## 6. Cross-check, then write

Once the candidates stand, search the considered tables, if the plans folder has them (`*-findings-plan-considered-TODO.adoc` and `-DONE.adoc`, seven cells per row). Use `python -I .claude/skills/dbunit-review-code-find/scripts/considered_rows.py <doc> <regex>...`, and print full rows with `considered_row.py`.
* A duplicate of a row is not raised again. Name the row under Considered.
* An earlier Skip may be re-raised with new evidence; say that it is a re-raise and give the evidence.

Write the plan from `references/plan-template.adoc`. Keep its section order and table columns, because the processing agent depends on them:
* the header table;
* "Instructions for the processing agent";
* the Summary;
* the Findings;
* "Considered and not reported";
* "Helpers", only if helpers ran.

Write the plan in plain English:
* Use the active voice and complete sentences.
* Give every location as `path:line` at the head.
* Write test names as `test<Method>_<State>_<Outcome>`.
* Write AssertJ `.as()` messages that end with a period.

The header's *Review* row says what was read in full, in part, and not at all. It is honest about coverage, so the next review knows where to look.

## 7. Report

Give the plan's path and a short summary table. Then, for each finding that needs a decision:
1. Explain what happens today, with a small example.
2. Give each option's good and bad: what the user loses and what stays.
3. Give your pick, and the one question that decides it.
4. Only then ask.

The plan's option text is shorthand, so the maintainer needs this explanation to decide.

## Helpers

Start the three read-only helper agents of `.claude/agents/`, which run on Haiku, unless the user says not to:
* `search` maps where things live and how files relate;
* `grep` finds every use of a name, and its near misses;
* `docs` quotes the official API reference for a named version.

They have no shell, so give them a `git archive` snapshot and their inputs as files: `git diff --name-status` of the range, the `scripts/flatdiff.py` lists, and the questions. Start them in the background, then probe while they work.

Keep each to two or three narrow questions; a long list makes them slow. Ask `grep` for fragment families, not only exact names: its near-miss section is where stale wording turns up. Ask `docs` to compare docs sentences with the code's behavior; that is where it finds real errors.

They locate; they don't judge. Re-read every `path:line` a helper reports before relying on it, and say in the plan's Helpers section what each one found.

## What this skill does not do

It changes no code, commits nothing, creates no issues, edits no considered table, pushes nothing and opens no pull request. Processing the plan is a separate request, handled by `dbunit-review-code-fix`.
