---
argument-hint: '[run, pull request, commit or branch]'
name: dbunit-ci-diagnose
description: Investigates a red or suspicious GitHub Actions run of dbUnit's build-any-branch-with-all-dbs workflow for a branch, commit or pull request. It summarises every job (compile and unit tests, the oldest supported versions, the ITs of each database profile), names the cause of each failed job from the repository's known failure signatures (an Oracle connection leak, the DB2 registry timeout, Maven Central refusals, MSSQL heap row order, IT class order, compile, checkstyle, javadoc), reads the Oracle license high water mark that shows a connection leak even on a green run, reproduces a failing test locally on its profile, and proposes the fix as a local commit. Use it whenever the user asks in the dbUnit repo why CI, the build, a job, a database profile or a pull request check failed, whether the CI run of a branch is green, to look at or check the latest run, or to fix a CI failure. It never pushes, re-runs or cancels a run unless asked. Do not use it to verify a change on the database profiles before a push (the dbunit-review-code-fix skill's profile runner does that) or for pull request review comments.
---

# Diagnose a dbUnit CI run

Paths such as `scripts/` and `references/` are relative to this skill's folder, `.claude/skills/dbunit-ci-diagnose/` in the repository. The shell starts at the repository root. Run Python as `python -I -X utf8 <script>`.

`references/known-causes.md` explains each cause the script names, with the repository's traps and the right response. Read the section of each cause you report.

## 1. Find the run and summarise it

```
python -I -X utf8 .claude/skills/dbunit-ci-diagnose/scripts/ci_summary.py . [--run <id> | --pr <n> | --sha <sha> | --branch <name>] --out <work>/ci
```

With no selector it takes the runs of the local `HEAD`. It leaves out skipped runs: a pull request from a branch of this repository skips its run, as the push run of the branch builds the same commit. Only a fork's pull request has a run of its own. It prints:
* one line per job, a `MISSING` line for a profile of `database-profiles.txt` that has no job, and a `NOT RUN` line when the ITs were skipped because the job that they need did not succeed;
* for each failed job, the cause, the failing tests and the evidence lines, with the cleaned log saved under `--out`;
* for each Oracle job, the license high water mark, with a verdict, or that the log has none.

Read the `NOTE` line when there is one. The workflow ignores pushes that change only `src/site`, `.adoc` or `.md` files, so the newest commit may have no run of its own. The script then shows the newest run of the branch, and the note says what differs between the two commits:
* only docs: the run tested the same code, so it counts for the newest commit too;
* code: the run tested other code, such as before a commit or a rewrite that is not pushed, so do not rely on it;
* a commit that the checkout lacks: fetch it, then compare the trees (`git diff <run sha> HEAD --stat`).

When the run it shows was cancelled, no complete run tested the code. Offer to start one by hand, and run `gh workflow run build-any-branch-with-all-dbs.yml --ref <branch> -R dbunit/dbunit-extension` only when the user asks.

A run still in progress: wait with `gh run watch <id> -R dbunit/dbunit-extension --exit-status` in the background and summarise when it ends. Don't poll.

Other workflows: `--workflow lint-workflows.yml` works the same. `publish-docs.yml` runs only for main; see the reference for checking the site of a branch.

After a change to `ci_summary.py`, run `python -I -X utf8 .claude/skills/dbunit-ci-diagnose/scripts/test_ci_summary.py <empty work dir>`. It must print that every case behaves.

## 2. Diagnose

For each failed job, take the cause the script names as a lead, not a verdict:
* Read the evidence lines and, for a test failure, the test's assertion message in the saved log (search for the test name).
* Infrastructure causes (`registry-timeout`, `maven-wrapper`, `maven-download`, `runner`, `cancelled`) need no code change. Recommend a re-run, and run `gh run rerun <id> --failed -R dbunit/dbunit-extension` only when the user asks.
* A `connection-leak` is a code cause in the ITs. A high water mark that rose since the last green run can be one too, even when the run is green: the reference says how to tell.
* For a code cause, find the commits of the range that touched the failing code or test: `git log --oneline <base>..<run sha> -- <files>`. A failure on code nothing in the range touched points to an order, time zone or database trap from the reference.

## 3. Reproduce locally

Never build in the working checkout. Make a throwaway copy of the run's commit, or of the local `HEAD` when the run's commit is gone:

```
git archive <sha> | tar -x -C <short work dir>
```

Then, in that copy:
* a unit test: `./mvnw -o test -Dtest=<Class>`;
* an IT on its profile: `./mvnw -o verify -P<profile> -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false "-Dit.test=<Class>"`. The server profiles need Docker running. Add `-Duser.timezone=UTC` for a date or time failure: the CI runner runs the ITs in UTC.
* an order-dependent IT: replay the classes the job ran before it, in the job's order (see the reference);
* the touched ITs on every profile: `bash .claude/skills/dbunit-review-code-fix/scripts/its_all_profiles.sh . <sha> <work dir> <classes>`.

Run long builds in the background and wait for the completion notice. Read the `Tests run:` lines: exit 0 alone does not prove the classes ran. Check `docker ps` afterwards for containers left running.

Say so when a failure does not reproduce, and which conditions you could not match (runner, class order, time zone).

## 4. Propose and wait

Report in chat: the run and its commit, one line per failed job with its cause, the evidence, whether it reproduced, and the fix you propose. Stop there until the user decides.

## 5. Fix, when asked

* Write the test that fails first when there is none, then the fix, and run the failing class on its profile in a fresh copy.
* Place the commit by CLAUDE.md: a `fixup!` of the branch commit that introduced the failure, or a commit of its own for code on main or released. A test-only fix of an order or time zone dependency needs no issue and no `changes.xml` entry unless the user asks for them.
* Check the commit with `python -I -X utf8 .claude/skills/dbunit-review-rules/scripts/check_rules.py . <base> HEAD`.
* Do not push. Tell the user the fix is ready; after they push, run step 1 again on the new run.
