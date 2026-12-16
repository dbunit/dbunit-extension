---
argument-hint: '[issue number]'
name: dbunit-issue-work
description: 'Works one dbUnit GitHub issue from investigation to a verified local commit - collects the issue, its comments, related issues, the commits and pull requests that already reference it and its plan document row; checks whether it is still real and why the code is the way it is; reproduces it; presents the root cause and the options and waits; then fixes it test first on the right branch, with the changes.xml entry and Refs footer released code needs, verified on the database profiles it touches and checked against the repository rules. Use it whenever the user asks in the dbUnit repo to work on, do, fix, implement, investigate or take an issue ("do #933", "work on issue 1047", "in the open issues plan, do #646"). It stops before any push or pull request. Do not use it to process a findings plan (dbunit-review-code-fix), to create an issue (dbunit-issue-create), or to reconcile issue state with commits (dbunit-review-issues-status).'
---

# Work on a dbUnit issue

Paths such as `scripts/` are relative to this skill's folder, `.claude/skills/dbunit-issue-work/` in the repository. The shell starts at the repository root. Run Python as `python -I -X utf8 <script>`. The tracker is `dbunit/dbunit-extension`.

## 1. Collect

```
python -I -X utf8 .claude/skills/dbunit-issue-work/scripts/issue_context.py . <n>
```

It prints the issue and its comments, the issues they mention, every commit on any ref that references it (with the first release tag that has it, and whether it is on main or a release branch), its `changes.xml` actions, the pull requests and branches for it, and its row in a plan document under `DBUNIT_PLANS_DIR`. A commit that names an issue may only mention it as context; read it before counting it as work on the issue.

Stop and tell the user when:
* the issue is closed: ask whether to reopen it or to file a new one;
* someone other than the user is assigned: do not take it over;
* commits already work on it on another branch, or a pull request is open for it: continue there only if the user says so.

A migrated issue starts with a SourceForge header. Cite only its GitHub number, state and milestone, never the SourceForge id or dates.

## 2. Claim it, when the user agrees

Ask before changing the issue, as it notifies people. Then assign it to the user and set its project Status to In progress: `gh issue edit <n> -R dbunit/dbunit-extension --add-assignee @me`, and the project commands of the `dbunit-review-issues-status` skill. Set its milestone to the release the branch ships in: the next patch for a branch from a release branch, and the next minor release for one from main, or for a minor's work branch that starts at a patch tag.

## 3. Investigate before changing anything

dbUnit is old. Code that looks wrong may be deliberate, and an old report may be stale, half fixed or one layer off from the real defect. A plan row's root cause is a guess to check, not a fact.

* Read the code the issue names, and the site page and Javadoc that describe it.
* Read its history: `git log --oneline -- <files>`, `git log -S '<identifier>'`, `git blame` on the lines involved, and the commit messages and issues they cite. Look for reverts (`git log --grep=Revert`): a fix that was reverted once, such as the issue 617 fix that broke Oracle, will break the same way again.
* Search the earlier issues on the same class or behavior, open and closed, for decisions and rejected approaches.
* Reproduce it before believing it: a failing test, or a probe on a snapshot with the `dbunit-review-code-find` skill's `snapshot.sh` and `run_probe.py`. For a database-specific report, reproduce on that database's profile. A report that does not reproduce at the head may be fixed already: find the commit that fixed it.
* Find out whether the behavior is released: `git tag --contains` on the commits that own the lines. That decides the `changes.xml` entry below.

Then present it in chat:
* whether the issue is real at the head, with the evidence;
* the root cause, with `file:line`;
* since which release users see it;
* risks: other databases, behavior users rely on, a prior decision the fix would undo;
* the options, each with what the user of dbUnit gains and loses and a short example, and the one you recommend.

Wait for the user's choice. Choices that change behavior are theirs: they decide by what users expect and what keeps usability highest, and by keeping the JUnit and Spring bindings alike.

## 4. Fix

* **Branch.** On main, create `<prefix><n>-<short-description>` from main, with the person's branch prefix that CLAUDE.md describes, such as `jj-1047-json-type`. On any other branch, stay on it unless the user names another; do not create a working branch from a non-main branch.
* **Test first.** Write the test that fails for the reported reason and watch it fail. A test that needs a database is an `IT`; name test methods `test<Method>_<State>_<Outcome>`; prefer AssertJ with an `.as()` message ending in a period.
* **The fix.** The smallest change that fixes the cause for every database. Follow CLAUDE.md's code style and JavaDoc rules.
* **Docs** for anything a user sees: the site page, the Javadoc, the FAQ.
* **changes.xml**, for released behavior only: one action at the bottom of the SNAPSHOT release with `dev`, `type`, `issue="<n>"`, `system="github"` and `due-to` set, its text one line. When the fix brings a theme that the release's `description` attribute does not name yet, extend the description in the same commit, keeping it a short summary of the release's themes. A follow-up of a released issue that changes behavior again needs a new issue: use `dbunit-issue-create`.
* **One commit per topic**, with docs, tests and `changes.xml` in it, a Conventional Commits message and `Refs: <n>` in the footer. A fix of a commit not yet on main is a `fixup!` of it instead; CLAUDE.md says how to tell.

When the commit lands, check the issue's milestone, project Status, and assignee, and correct them without asking, as CLAUDE.md says: "When a commit lands" of the `dbunit-review-issues-status` skill has the commands. This holds for every commit with a `Refs:` line, one cherry-picked from another branch or a pull request included.

## 5. Verify, in proportion

* The test class you touched, then `./mvnw clean test` for the whole unit suite.
* For JDBC, SQL, metadata or type handling, the touched ITs on every profile, in a throwaway copy: `bash .claude/skills/dbunit-review-code-fix/scripts/its_all_profiles.sh . HEAD <work dir> <IT classes>`, in the background. Read each profile's `Tests run:` line.
* For date or time values, the unit tests in a western time zone too: the pom pins Europe/Berlin.
* For YAML, JSON or Excel code, `OptionalLibraryMissingTest`.
* For site pages, `./mvnw clean package site -DskipTests` in a throwaway copy.
* The rules: `python -I -X utf8 .claude/skills/dbunit-review-rules/scripts/check_rules.py . <base> HEAD`.

Say what you ran and what you skipped.

## 6. Report and stop

Report the root cause, the commits, the verification, and anything left open, such as a related defect you found and did not fix: offer to file it with `dbunit-issue-create`. If the issue came from a plan document, update its row (status, what was done, the commit), keeping the AsciiDoc cell markers; the plan document is not committed.

Do not push, open a pull request, comment on the issue or close it unless the user asks. The issue closes when its pull request merges; `dbunit-review-issues-status` checks that afterwards.
