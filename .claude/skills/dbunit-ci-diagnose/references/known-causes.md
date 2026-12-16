# Known causes of red dbUnit CI runs

`ci_summary.py` names the cause by the first signature that matches the job log. This page says what each cause means in this repository and what to do about it. A cause that reads like infrastructure is not always infrastructure: read the evidence lines before you recommend a re-run.

## connection-leak: ORA-12516 on Oracle

`ORA-12516, TNS:listener could not find available handler` fails dozens of tests of one or two IT classes at once, typically the classes that connect most often, such as `SQLHelperIT`. It is not a flake to re-run away. Oracle Free has 200 processes. Its listener counts every accepted connection and learns the real load only at the next service update, so it blocks new connections at 199 until then. The ITs leave so many sessions open that a burst of connections reaches that limit.

* The signal is the `License high water mark = N` line in the log of each Oracle job, printed when the container stops. It shows even on a green run. A suite that closes its connections shows about 14 on Oracle 23 and 20 on Oracle 18. The leaking suite showed 62 to 69. A rise between runs can mean that a new or changed IT keeps connections open.
* A smaller rise need not be a leak, because the mark counts Oracle's own sessions too. Oracle 18 runs about 16 startup jobs for the first 30 seconds or so, and a test that holds many connections at once during that time raises the mark. To tell, run the ITs on the profile locally and sample `select count(*) from v$session where username = 'DBUNIT'`: a leak keeps growing from class to class, an overlap falls back to one or two.
* A log without the line says nothing either way. Oracle prints it at the end of its shutdown, and the build can remove the container before that. Compare another run.
* Look for the leak in the ITs the range touched: a `getConnection()` or `createConnection()` result that is never closed, a field overwritten without closing the old connection, a `tearDown` that sets a connection to null without closing it.
* Do not add Failsafe re-runs or connection retries. They hide the leak, and do not cover the Ant, Spring and extension ITs.

## registry-timeout: the DB2 image pull

`Unable to pull 'icr.io/db2_community/db2:...' from registry 'icr.io' ... context deadline exceeded`. icr.io regularly times out. The workflow keeps the image in the Actions cache and retries a pull for up to ten minutes. A job that still fails here failed on infrastructure: recommend `gh run rerun <run id> --failed -R dbunit/dbunit-extension`, and run it only when the user asks. The `container-start` cause the summary also lists here is the same event.

## maven-download: Maven Central refused a download

`status code: 429`, `Too Many Requests`, `Could not transfer artifact`, or, for the POM of a build extension, only `Failed to read artifact descriptor`, without the status. Infrastructure, so re-run. Maven tries a file again 10 times after a 429 or a 503 (`.mvn/maven.config`), waiting 5 seconds longer each time, 275 seconds in all. When the answer names a wait (`Retry-After`), Maven waits that long each time instead, and gives up at once when it is more than 60 seconds. When it repeats, an artifact may be missing from the Maven cache: the cache is keyed on the pom hash, and the first job to finish saves it. A job that runs in parallel with `compile-and-unit-test` and resolves less can save a cache without the test dependencies. A version that does not exist is never cached and hits Central on every run; find it locally with `grep "POM for .* is missing"` on the step's output.

## maven-wrapper: the wrapper jar did not download

`Could not find or load main class org.apache.maven.wrapper.MavenWrapperMain`, in the first step that runs `./mvnw`. A `mvnw` script that runs the wrapper jar downloads `.mvn/wrapper/maven-wrapper.jar` in every job, as the jar is not committed, and deletes it again when the download fails (`wget ... || rm -f`), so `./mvnw` then fails at once. Infrastructure, so re-run the failed jobs. The jar-free script of wrapper 3.3.4 (`distributionType=only-script`, no `MavenWrapperMain` in `mvnw`) downloads only the Maven distribution; a branch that still fails this way has the older script.

## test-failure: a test failed

The summary lists the failing tests. Before calling one a real failure, check these repository traps:

* **Row order on MSSQL and Oracle.** `DatabaseDataSet` reads a table without a primary key with no `ORDER BY`, and MSSQL and Oracle return such a heap in an order that depends on the slots earlier tests freed. A test that compares its rows by position passes everywhere else and fails there now and then. Example: `InsertOperationIT.testExecute_withMissingColumns_nullsUnspecifiedColumns` compared the keyless `EMPTY_TABLE` by position (`expected: "row 0 col 0" but was: "row 1 col 0"`). The fix is to sort both tables by a column (`SortedTable`) before the compare, not a retry.
* **IT class order.** Failsafe runs the IT classes in the runner's file system order, which changes between pushes and differs from the alphabetical order of a Windows checkout. A test that depends on state an earlier class left behind can fail only in CI. On H2 and HSQLDB the `DatabaseEnvironment` connection, and its `DatabaseConfig`, outlives every test. Get the CI order from the job log (`grep -oE "Running org\.dbunit\.[A-Za-z0-9_.]*IT"`) and replay the classes before the failing one in that order. `-Dfailsafe.runOrder=alphabetical` also sorts the methods, which can hide the dependency.
* **Time zones.** The unit tests run in Europe/Berlin (the pom's `test.timezone`). The ITs run in the machine's time zone, which is UTC on the runner and something else locally. A date or timestamp failure that does not reproduce locally may need `-Duser.timezone=UTC`.
* **A profile that differs.** A failure on one database only is usually that database's behavior: case of identifiers, a null catalog (MySQL, MariaDB), padded schema names (DB2), types. Reproduce on that profile before changing shared code.

## compile, checkstyle, javadoc

Real failures of the code. Reproduce in a snapshot: `./mvnw clean test-compile`, `./mvnw checkstyle:check` (the rules of `checkstyle.xml` on the main sources; every build also runs it in the `compile` phase), `./mvnw javadoc:javadoc` in a fresh copy (an up-to-date check can skip it and report success).

## The oldest-supported-versions job

It compiles against JUnit Jupiter 5.7.0 and Spring Framework 6.2.0 and runs the binding and YAML tests against them and SnakeYAML 1.26. A failure there means the code calls an API newer than the documented minimum, or a test relies on newer behavior. The fix is code that works on the minimum, or a raised minimum in the docs and the workflow together, which is the maintainer's decision.

## timeout, runner, cancelled, skipped

* `timeout`: the job hit its `timeout-minutes`. Find the step that hung; a hang in the ITs is often a lock wait on a row another connection holds.
* `runner`: the runner died or ran out of disk. Re-run.
* `cancelled`: a newer push to the same ref cancelled the run (the workflow's concurrency group). Look at the newer run.
* `skipped`: a job that needs a failed job is skipped, so look at the failed one. A build run that skipped every job is the pull request run of a branch of this repository: look at the push run of the same commit.

## Workflows other than the build

* `publish-docs.yml` runs only for main. For a branch, build the site locally in a snapshot: `./mvnw clean package site -DskipTests`, then check the changed pages under `target/site`.
* `lint-workflows.yml` runs actionlint and zizmor on changes under `.github`. Locally: `uvx --from zizmor==1.30.1 zizmor --offline --strict-collection --format plain --persona regular --collect all -- .github/`.
