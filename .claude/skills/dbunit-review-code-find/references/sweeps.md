# Sweep menu

Cheap mechanical checks that found real bugs where careful reading did not. Pick the ones that fit the range: a writer or reader change gets the round trip; a lifecycle change gets EngineTestKit probes and the mutation sweep; a release-facing range gets the API diff and the previous release's tests.

Script paths below are relative to `.claude/skills/dbunit-review-code-find/`. Every sweep runs from a compiled snapshot (`scripts/snapshot.sh <repo> <sha> <dir>`), never from the working checkout. Put the work directories in a temporary folder, and copy what the plan cites into the plan's probes folder before the session ends.

Launch long runs in the background and wait for the completion notice; don't poll.

## The written rules

`python -I -X utf8 .claude/skills/dbunit-review-rules/scripts/check_rules.py . <base> <head>` checks the commit messages, `changes.xml`, the Java and test conventions, the site traps and the line endings of the range. Judge its WARN hits with `.claude/skills/dbunit-review-rules/references/rules-checklist.md`.

## Probes (the main tool)

A single-file Java program per claim, run with `scripts/run_probe.py`:

```
python -I scripts/run_probe.py --build <snapshot dir> --probe <probes folder>/Foo48.java
python -I scripts/run_probe.py --build <snapshot dir> --probe <probes folder>/Foo48.java --classes ~/.m2/repository/org/dbunit/dbunit/<prev>/dbunit-<prev>.jar
```

Copy `run_probe.py` and `logback-probe.xml` into the probes folder; the probe's own folder goes first on the class path. Name probes `<Topic><plan number>.java`. Write each probe with controls: a case that must pass, so a failing case means something. Run the released jar too, to say whether a defect is new on the branch or released.

For JUnit lifecycle claims (nesting, extension order, parameter resolution, store scope, connection release), use `EngineTestKit` with a real H2 connection. For Spring, `@ExtendWith(SpringExtension.class)` with an empty `@ContextConfiguration` brings the default listeners. For PostgreSQL behavior, `docker run postgres:16` on a spare port, with a real password (some shells drop an empty-string argument).

## Export, verify, re-import against a live table

Starting points in `scripts/probes/`: `ExportVerify.java` (H2 table through every writer, verify, re-import), `RoundTrip.java` (awkward `VARCHAR` texts through every format), `TypedRoundTrip.java` (typed values). Copy them into the plan's probes folder, renamed with the plan number, and extend them for the range.

Create an H2 in-memory table with every common column type, export it through each writer (flat XML, XML, CSV, JSON, YAML, Excel) from a `DatabaseDataSet`, read it back, `Assertion.assertEquals` against the table, `CLEAN_INSERT` it, and compare the stored values. A dataset dbUnit writes must verify against its own source. Add awkward texts (NEL, form feed, NUL, lone surrogate, `\r\n`, the text `null`, leading or trailing spaces) and typed edge values (scale-0 decimals, `BIGINT` limits, NaN, Infinity, timestamps with nanoseconds). Traps: a column `DatabaseDataSet` drops (H2 `TIMESTAMP WITH TIME ZONE`) makes the verify pass vacuously; set `FEATURE_ALLOW_EMPTY_FIELDS` for a CLOB with `''`. `SortedTable` by an ID column sorted a 30-digit NUMERIC as text once, so compare against `ORDER BY` queries.

## The previous release's tests over the head

`scripts/run_prev_release_tests.sh <repo> <head sha> dbunit-<prev> <work dir>`. Each failure is a behavior change to explain or an old mock that no longer fits; map each failed contract to the head test that now covers it.

## Public API diff

`python -I scripts/api_compat.py <old jar> <snapshot>/target/classes <out.txt>`: `javap -protected` of every class of the old jar against the head classes. Reports removed or changed members, changed headers, and new abstract members. Run it against an older jar too, to show it can fail.

## Time-zone matrix

`scripts/run_tz.sh <snapshot> <work dir>`: Chicago, Kolkata, Kiritimati, Lord Howe, UTC; about 5 minutes each. The pom's Berlin hides west-of-UTC date bugs. UTC fails the canary `NonUtcDefaultTimeZoneTest` by design.

## Differential SpotBugs

`scripts/run_spotbugs.sh <repo> <snapshot> <base sha> <work dir>`, then `python -I scripts/sb_diff.py <head xml> <base xml>`. Look only at new CORRECTNESS and MT_CORRECTNESS keys.

## Site Java blocks compiled

`python -I scripts/doc_snippets.py <snapshot>/src/site/asciidoc <snapshot>/target/classes <snapshot>/cp.txt <work dir> <report>`, then `python -I scripts/doc_filter.py <report>` to drop missing-variable noise. Each block is wrapped as statements, a class body, and a compilation unit. Wildcard imports of every dbUnit package collide on a few simple names, so recompile any block that looks like a real API mismatch by hand, with explicit imports and the wrapper the page implies, before calling it a finding.

## Mutation sweep

PIT is not in the offline repository. Write the mutants (one-line rules a test should pin: guards, early returns, boundary checks, order, message labels) in a file shaped like `scripts/mutants-example.py`, then:

```
python -I scripts/mutsweep.py <snapshot> <report> --mutants <mutants.py> [ids] [--tests <-Dtest value>]
```

Each mutant is compiled alone with javac over `target/classes` and run with `surefire:test` against its owning test classes (5-12 s each). Run the survivors a second time against every test class that names their class, or the whole unit suite. A mutant that still survives and changes behavior a user sees is a test-gap finding; one that changes only punctuation or an equivalent path goes under Considered.

## JDK 8

Run the probe with `python -I scripts/run_probe.py --build <snapshot> --probe <Probe>.java --release 8 --java-home "$DBUNIT_JDK8_HOME"`. It compiles the probe with `javac --release 8` and runs it on the JDK 8, without the logback jars (logback 1.6 needs Java 11); `log4j-api` stays for POI.

## Windows file-handle probe

Load a valid and a malformed file through every file-based dataset class and loader, then `File.delete()`. A failed delete means a leaked handle; only Windows shows it, as other systems allow deleting an open file. Starting point: `scripts/probes/HandleLeak.java`.

## Stale names

`python -I scripts/retired_names.py <repo> <base> <snapshot> <out>`: identifiers declared on a removed line in the range that no longer occur anywhere in `src/main`. Grep `src/site`, `src/test` and `.github` for each.

## Flat diff lists for helpers

`python -I scripts/flatdiff.py <repo> <base> <head> <out prefix> src/main src/site`: `path:line:text` lists of added and removed lines, which read-only helpers can grep without a shell.
