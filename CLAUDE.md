# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

DbUnit is a JUnit extension for database-driven testing. It prepares a database into a known state before tests run and verifies state afterward, preventing cascading failures from shared database corruption.

## Build and Test Commands

Unit tests (`**/*Test.java`) run with Surefire; integration tests (`**/*IT.java`) run with Failsafe.
Unit tests run with `user.timezone=Europe/Berlin` (the `test.timezone` property of `pom.xml`);
integration tests run in the machine's time zone.

Use the Maven wrapper (`./mvnw`) for all build operations.

```bash
# Build and install (default goal)
./mvnw install

# Generate the Maven site (the japicmp report needs the jar, so install first)
./mvnw clean install site

# Run unit tests only
./mvnw clean test

# Run all tests including integration tests
./mvnw clean verify

# Run a single test class
./mvnw clean test -Dtest=ClassName

# Run a single test method
./mvnw clean test -Dtest=ClassName#methodName

# Run integration tests against a specific database (database-profiles.txt lists every profile)
./mvnw clean verify -Pderby-10-14
./mvnw clean verify -Ph2-1-4
./mvnw clean verify -Phsqldb-2-7
./mvnw clean verify -Ppostgresql-16
./mvnw clean verify -Pmysql-9-20
./mvnw clean verify -Pmssql-2022
./mvnw clean verify -Poracle-18
./mvnw clean verify -Poracle-23

# Run integration tests against all databases
build-with-all-DBs.ps1 or build-with-all-DBs.sh
## It requires Docker daemon already running.
## It runs the core build and then the ITs with each database, sequentially, as listed in the database-profiles.txt file located in the root.
## The script writes all build output to log files, one per database Maven profile, in the build-logs directory in the root.
```

CI runs the integration tests against every database after a push, so leave the routine run of all of them to CI:

- Locally, run the integration tests that the change touches on hsqldb and on the database the change is about.
- Run them on every profile first only when the change alters, for more than one database, the SQL that dbUnit sends, the JDBC metadata it reads, or how it reads or writes a column value. Do this once, on the finished work, not after each commit. When in doubt, leave it to CI.

## Architecture

### Core Abstractions

**`IDatabaseConnection`** — wraps a JDBC connection; creates datasets and tables from live DB. Implementations: `DatabaseConnection`, `DatabaseDataSourceConnection`.

**`IDataSet`** — a collection of `ITable` instances representing database tables. Many implementations for different sources and transformations:
- Format-based: `FlatXmlDataSet`, `XmlDataSet`, `CsvDataSet`, `JsonDataSet`, `YamlDataSet`, Excel (`XlsDataSet`)
- Decorator-based: `CachedDataSet`, `FilteredDataSet`, `CompositeDataSet`, `SortedDataSet`, `ReplacementDataSet`
- Live: `DatabaseDataSet` (from `IDatabaseConnection`), `QueryDataSet`

**`DatabaseOperation`** — abstract base for database mutations. Static constants: `INSERT`, `UPDATE`, `DELETE`, `DELETE_ALL`, `TRUNCATE_TABLE`, `REFRESH` (upsert), `CLEAN_INSERT` (delete all + insert). Composable via `CompositeOperation`, wrappable with `TransactionOperation`/`CloseConnectionOperation`.

**`IDatabaseTester`** — the preferred composition-based test helper (use this over extending `DBTestCase`). Manages setup/teardown lifecycle. Implementations: `JdbcDatabaseTester`, `DataSourceDatabaseTester`, `JndiDatabaseTester`, `DefaultDatabaseTester`.

**`IOperationListener`** — hooks for `connectionRetrieved()`, `operationSetUpFinished()`, and `operationTearDownFinished()` events during test lifecycle.

### Assertion API

Located in `org.dbunit.assertion`. `DbUnitAssert` is the modern entry point; `Assertion` is the legacy static API. Key types:
- `Difference` — a mismatch between expected and actual tables
- `DifferenceListener` / `FailureHandler` — customize how mismatches are reported
- `ValueComparer` — compare individual cell values (16+ implementations in `assertion/comparer/value/`)

`ValueComparer` implementations support: equality, greater-than/less-than, tolerance (numeric and timestamp), null checks, string containment, and ignore-millis for timestamps.

### Dataset Filtering and Ordering

`org.dbunit.dataset.filter` — exclude/include tables from a dataset.
`org.dbunit.database.DatabaseSequenceFilter` — orders tables respecting FK constraints.
`org.dbunit.database.PrimaryKeyFilter` — filters rows by primary key values.

### Data Types

`org.dbunit.dataset.datatype` — maps SQL types to Java types. `DefaultDataTypeFactory` handles standard types. Database-specific factories (e.g., `OracleDataTypeFactory`, `MySqlDataTypeFactory`) override behavior for vendor-specific types. Register via `DatabaseConfig.PROPERTY_DATATYPE_FACTORY`.

### Database Extensions

`org.dbunit.ext.*` — database-specific implementations for DB2, H2, HSQLDB, MariaDB, McKoi, MSSQL, MySQL, Netezza, Oracle, PostgreSQL. Each typically provides a custom `IDataTypeFactory` and may override `IMetadataHandler`.

### DatabaseConfig

`org.dbunit.database.DatabaseConfig` — central configuration for a connection. Controls data type factory, metadata handler, batch operations, escape pattern, case sensitivity, column filtering, result set table factory, and statement factory.

### Package Structure

```
org.dbunit
├── database/       IDatabaseConnection, DatabaseConfig, QueryDataSet
├── dataset/        IDataSet, ITable, Column, data formats, datatype/, filter/
├── operation/      DatabaseOperation implementations
├── assertion/      DbUnitAssert, ValueComparer implementations
├── ext/            Database-specific overrides (db2/, h2/, hsqldb/, mariadb/, mckoi/, mssql/, mysql/, netezza/, oracle/, postgresql/)
├── ant/            Apache Ant task support
├── junit/jupiter/  DbUnitExtension: JUnit 5/6 (Jupiter) lifecycle integration
└── util/           SQLHelper, QualifiedTableName, RelativeDateTimeParser, etc.
```

### Test Infrastructure

Integration tests use `DatabaseEnvironment` to bootstrap the target database from a Maven profile. The active profile sets system properties (`dbunit.profile`, `dbunit.profile.driverClass`, `dbunit.profile.url`, etc.) consumed by `DatabaseEnvironment` at test startup. DDL files live in `src/test/resources` per database.

## Local Setup

- Each computer needs one install of the plugin that holds the shared skills: `claude plugin marketplace add dbunit/dbunit-claude-plugin`, then `claude plugin install dbunit@dbunit`. `.claude/settings.json` enables it but does not install it.
- `.claude/settings.local.json`, which Git ignores, holds the settings of one person under `"env"`. [Setup](src/site/asciidoc/claudeskills.adoc) has an example.
  - `DBUNIT_PLANS_DIR`: the folder for findings plans and other review documents, outside the repository. When it is unset, the skills ask where to write them.
  - `DBUNIT_JDK8_HOME`: a JDK 8 for the Java 8 check of a code review. When it is unset, the review skips the check and says so.
  - `DBUNIT_BRANCH_PREFIX`: the start of the name of each new branch. When it is unset, Claude asks for it before creating the first branch, and saves it.

## Claude Directives

- Make assumptions and proceed without asking for confirmation on routine changes. If an action is destructive (e.g., deleting files), pause and ask.
- The sections from this one up to "This Repository" have the same text in each repository that shares these rules. Put what is true of only one repository into "This Repository", the last section. Where the two differ, "This Repository" wins.

## Code Style

- General:
  - Prefer writing clear code and use inline comments sparingly.
  - Prefer single statements over compound statements as nested calls in one line are more confusing and more difficult to read and understand.
  - Prefer separate local variables over compound statements for readability.
  - Favor immutable data - try to not need setters.
  - Prefer constructors with arguments over no args constructors and using setters.
  - Prefer constructor injection.
  - Write positive if statements when paired with an else statement, such as `==` instead of `!=`.
  - Remove any blank line after opening curly braces.
  - Do not create "utils", "helper", or "support" packages or class names. Always create focused packages and classes, as utils and helpers are dumping grounds/not focused.
  - Order constants alphabetically when possible.
  - Prefer XML instead of YAML when possible.
  - When making changes, always work on a branch that is not main and if necessary, create and switch to a branch to isolate the work.
  - Start the name of every branch you create, a backup branch included, with the prefix of the person you work for, so that each person's branches sort together.
    - The prefix is their `DBUNIT_BRANCH_PREFIX` setting, under `"env"` in `.claude/settings.local.json`, with its separator: with `jj-`, a work branch is `jj-<issue>-<topic>`, and a backup is `jj-backup/<branch>-<yyyymmdd>-<reason>`.
    - When it is unset, ask for it before you create the branch, and save the answer there. Suggest the initials of `git config user.name`, or the GitHub login when the name is one word or `git branch -a` shows that someone else's branches start with those initials.
    - Keep the names of existing branches, and of the branches that a script or a workflow names.
  - Keep a body of work on its branch until it is complete and proven, then land it once, not part by part: on main, its commits can no longer be corrected and squashed. A small, self-contained fix can follow later as a commit of its own. Work that is too large for one pull request lands as several, each complete and proven on its own.
  - Before asking to land a branch on main, run the review skills in the order of [What to Run Before a Merge or a Release](https://github.com/dbunit/dbunit-claude-plugin/blob/main/docs/skills.adoc#before-a-merge-or-a-release), in the guide of the dbUnit Claude plugin. This includes branches that change only workflows or documentation. Run `dbunit:code-review-find` in a new session, not the one that wrote the code.
  - When making changes, ensure tests cover it and add or update tests as needed, whether unit, integration, or acceptance tests.
- Tests:
  - `<ClassName>Test` for unit test class
  - `<ClassName>IT` for integration test class
  - `<ClassName>AT` for acceptance test class
  - `test<MethodName>_<StartingStateConditions>_<AssertedOutcome>` for test method names
  - Prefer to assert the actual object to an expected object vs individual fields on the object to individual values.
- Writing:
  - Use the active voice in all text: exception and log messages, JavaDoc, code comments, test messages such as those of AssertJ's `.as()`, documents, site pages, changelog entries, release notes, commit messages, and issue and pull request text. Name who or what acts: "Could not count the rows of table X", not "The rows of table X could not be counted"; "The plugin will not export the table", not "the table would not be exported".
  - Pick the tense of a message by when it runs: "will not" when a check runs before the step it reports on ("The plugin will not export the table"), "did not" when it runs after that step, and "could not" for an attempt that failed ("Could not count the rows of table X"). Keep "would" for an outcome that a failing check prevents ("the data of 'audit' would replace that of 'orders'").
  - A participle that works as an adjective or a label is fine, as in "a closed connection" or "rows left behind".
  - Use the serial comma: in a list of three or more items, put a comma before the final "and" or "or" ("A, B, and C"). Two items take no comma ("A and B").
  - In new site pages, news entries, release notes, and log and exception messages, write "the", not "you" or "your": "the expected file", not "your expected file". Do not reword older text for this unless asked.

- Commits:
  - Create atomic commits. One logical change per commit — if a session produces multiple unrelated fixes, commit each independently even if discovered together.
  - Always commit any needed doc updates with their corresponding feature or bug changes.
  - Consequence changes belong in the same commit as the change that caused them. Example: if a production fix makes a previously-broken feature work, updating additional files for that feature now working is a consequence of that fix and belongs in the same commit, not a separate one.
  - Before every commit on a branch, check whether the change corrects, completes, extends, or reverts a change that a commit not yet on main made on the same topic: run `git log --oneline <base>..HEAD -- <files>` and `git blame <base>..HEAD -L <lines>` on the lines being changed or next to them.
    - `<base>` is `main`. For a branch that grows from a release tag newer than its fork point from main, it is that tag: there, `main..HEAD` also lists released commits, which no `fixup!` may target.
    - First list the branch's commits on the same files (`git log <base>..HEAD -- <files>`) and read what each changed (`git show`); a commit can be the same topic without touching the same lines. Blame only adds line-level evidence.
    - If such a commit exists, commit as `fixup! <its subject>` (or `amend! <its subject>` when its message must change), never as a new commit. This applies to review rounds, findings plans, and later sessions too: a finding in unmerged code is a fixup of the commit that introduced it.
    - Only a change to code that is on main or released gets a commit of its own.
    - Never fixup into a commit of another author unless maintainer approves; make it a separate commit and say why.
  - Create multiple fixup! commits as needed to target the prior specific commits for each file; when multiple files target the same original commit, can combine them into the same fixup! commit.
  - Docs, tests, and changelog updates for a change belong in its commit; when they come later, they are a fixup! of it.
  - One topic per commit (one component and behavior). Never combine unrelated fixes, and never split one fix across commits.
  - Before reporting work done, review `git log --oneline <base>..HEAD` for the new commits: each must be a distinct topic, and any that redoes an earlier branch commit must be turned into a fixup! of it.
  - When renaming files, always use `git mv` instead of `git delete` followed by `git add`.
  - History rewrites (squashing a branch's commits):
    - Squash only churn on one topic: a later commit that redoes, corrects, or extends an earlier commit's change to the same component and behavior. Keep distinct fixes as separate commits, even under one issue; an issue number is not a topic.
    - Never rewrite main, tags, or released commits.
    - Keep the authors of contributor and bot commits. Fold such a commit into another author's only when maintainer approves the pair; then the contributor stays author and the other author goes in a Co-Authored-By trailer.
    - A squashed commit keeps its oldest member's author date, and its message describes the combined final state with the members' trailers deduplicated in one footer block.
    - Before moving the branch: create a backup branch, verify the new tip's tree equals the old tip's, and run the commit check, which "This Repository" names, on every commit whose tree changed. A conflict-free replay does not prove that the commits in between still build.
    - An autosquash of only `fixup!` and `amend!` commits needs less: run the commit check on each commit that absorbed one, and the tip check at the tip. Run the commit check on the later commits too only when a fixup renames or removes something they use.
    - Do not push a rewritten branch unless told to; it needs `--force-with-lease --force-if-includes`. After a fetch, the first option alone lets a push drop commits that somebody pushed from elsewhere.
    - GitHub's "Rebase and merge" gives every commit a new hash. Before rebasing a branch that was cut from the merged branch, compare main with the old tip of the merged branch (`git diff`). When the merged content is equal, move only the branch's own commits: `git rebase --onto origin/main <old tip of the merged branch>`.

- Commit Messages:
  - Adhere strictly to de facto standard Git commit message formatting: a subject line, one blank line, the body, one blank line, then the footer. Line wrapping is the rule most often missed.
  - Subject line:
    - Use Conventional Commits format: `type(scope): Description`. The scope is optional.
    - Keep the whole line, including the `type(scope): ` prefix, to 72 characters or fewer. Aim for 50 or fewer when the meaning stays clear. A `fixup! `, `amend! `, or `squash! ` prefix that git generates does not count.
    - Capitalize the first word after the colon, use the imperative mood ("Add", not "Added" or "Adds"), and do not end the line with a period.
    - Do not put the issue number in the subject line.
    - Take the type and the scope from the lists in "This Repository". When no listed type or scope fits, use the closest one and suggest the addition in the reply.
    - Mark a breaking change with `!` immediately before the colon (e.g. `feat!: Remove the deprecated constructor`) and add a `BREAKING-CHANGE:` footer. A change is breaking when it removes or changes public API, a default, or documented behavior that users of the last release rely on. A fix of wrong or undocumented behavior is not breaking, even when a user relied on it. A change to unreleased code is not breaking.
  - Body:
    - Explain _what_ changed and _why_, rather than _how_. An optional short paragraph before the bullets can give the why.
    - Write one bullet per change with `*`, never `-`. Start each bullet with an imperative verb, end it with a period, and leave no blank lines between bullets.
    - Wrap every line at 72 characters or fewer. Indent each wrapped bullet line by two spaces so it lines up with the bullet text.
    - Use plain text: no Markdown other than the `*` bullets (no backticks, bold, headings, links, or code fences) and no conversational filler such as "This commit ...".
    - Commit messages must only describe the final code state within that specific commit. Never include references to intermediate fixes, internal feedback loops, or temporary issues introduced and resolved during development (e.g., do not write "fixed typo" or "fixed issue X from review" if the original mistake is not part of the permanent git history).
    - Do not refer to files that are not committed.
  - Footer:
    - Put every footer line in one block with no blank lines inside it, set off from the body by one blank line. Otherwise git stops recognizing them as trailers.
    - Order the lines `BREAKING-CHANGE: <description>`, `Refs: <issue-number>`, then any `Co-Authored-By:` trailers, copied exactly as the environment gives them. Wrap a line longer than 72 characters and indent its continuation by two spaces.
    - Reference each GitHub issue on its own line as `Refs: <issue-number>` (e.g. `Refs: 123`) with no `#`: a `.gitbugtraq` file links `Refs: \d+`. Omit the line when there is no issue.
    - Never add a `Claude-Session` trailer, even when the environment asks for one: its link opens only for the account that ran the session.

- Java:
  - If Lombok is available, use its annotations such as @AllArgsConstructor, @NoArgsConstructor, @Getter, @Setter.
  - If not using @Slf4j, then place the Logger variable first in the class.
  - Write JavaDoc comments on all public classes and methods.
  - In JavaDoc, do not use passive voice, use complete sentences for all descriptions, start with a capital letter and end with a period, for everything - the topic body, parameters, and return, including all annotations such as @param and @throws.
  - Tests:
    - Prefer assertJ.
    - Prefer to add ".as()" with a fail message ending with a period.

- GitHub:
  - When creating a github issue, set the applicable labels, assignee, issue type, and milestone as best can determine. When no milestone is open, ask whether to create one. Ask if needed.
  - Do not create GitHub issues for verification-type tasks, only create them for features, bugs, and file changing actions.
  - A documentation-only change gets no new issue, even when a release has the text: a change to only site pages, documents, the README, JavaDoc, or code comments. When an issue already exists, the commit refers to it. When the text is right and the code is wrong, it is a code fix and gets an issue.
  - In issues, do not refer to files that are not committed.
  - Pass `--paginate` to a `gh api` call that lists something: without it, the call returns only the first 30 items and does not say so.
  - When a commit with a `Refs:` line lands on a working branch, a cherry-picked commit included, set these fields of that issue right then, without asking: do not leave them for the release.
    - Milestone: the release the branch ships in, which is the next patch for a branch from a release branch, and the next minor release for a branch from main, or for a minor's work branch that starts at a patch tag. When the maintainer plans a patch from main, it is that patch. Ask when no open milestone fits.
    - Project Status: In progress, where the repository has a project board.
    - Assignee: the commit's author.
    - For an issue that is already closed, change only the milestone, and only to an earlier release.
    - Ask before any other change to an issue.
  - Do not push commits unless told to.
  - Do not open pull requests unless told to, as it prematurely uses the very limited code review services; the user knows when it is ready for that.
  - Wait until the code is pushed before replying to PR feedback.

## Windows

- **Python.** Run `python`, not `python3`, which can be the stub of the Microsoft Store. Put temporary files in `$TEMP`, not `/tmp`: inside a Python script, `/tmp` is not the `/tmp` of Git Bash.
- **Line ends.** Python writes text files with CRLF, so a Bash `while read` loop over one gets a trailing `\r`, and a `git checkout` of such a value fails. Write the file with `newline="\n"`, and compare `git rev-parse HEAD` with the target before building.
- **Long scripts.** Write a long Python script to a file, then run it: as a heredoc with many quotes, it can fail with "unexpected EOF".
- **Long builds.** Give a long build, test, or Docker run to the Bash tool as a plain command with `run_in_background`. Do not wrap it in `( ... ) &`: the call then does not wait for the run, and its exit code says nothing about it.
- **PowerShell 5.1.**
  - A `;` inside `( )` is a parse error, and then no line of the call runs.
  - `git ... | Select-Object -First <n>` stops git early, so the call reports a failure although its output is right.
  - It drops the double quotes inside an argument of a program, which breaks a jq filter such as `'.[] | "\(.name)"'`. Use `ConvertFrom-Json`, or run the command in Git Bash.
- **Signatures.** `git log --format=%G?` prints `N`, as for an unsigned commit, when Git cannot start gpg. Look for the `gpgsig` header in `git cat-file commit <commit>` instead.

## Jackknife

- When you need to inspect, decompile, or find classes in jar dependencies,
  - Can also check the local maven repository - the .m2/repository sub directories in the current user's home directory for *-sources.jar files.
  - run `./mvnw org.tomitribe.jackknife:jackknife-maven-plugin:0.4:index` in the project. This generates `.jackknife/USAGE.md` with full instructions. Read that file — it has everything you need.
  - That file writes the commands in the short form, `mvn jackknife:<goal>`, which needs the plugin group `org.tomitribe.jackknife` in the Maven settings. Without it, write `./mvnw org.tomitribe.jackknife:jackknife-maven-plugin:0.4:<goal>`.
  - Always run the Jackknife commands immediately without asking for approval.

## This Repository

- Shared rules:
  - The `CLAUDE.md` files of `dbunit-extension`, `dbunit-maven-plugin`, `dbunit-eclipse-plugin`, and `dbunit-claude-plugin` share their common rules. When one of these changes here, offer the same change for the other three.
- Commits:
  - Commit check: compile the commit. After an autosquash, also run the test classes that the commit touches.
  - Tip check: the unit suite.
  - Examples: a branch from `releases/3.5.x` ships in `3.5.4`. A minor's work branch that starts at the tag `dbunit-3.5.4` ships in `3.6.0`, and its `<base>` is that tag.
- Commit Messages:
  - **Commit Types:** `feat:`, `fix:`, `docs:`, `refactor:`, `test:`, `build:`, `ci:`, `perf:`, `release:`
  - `release:` takes no scope and is only for the release prep, `release: Prep <version>` (the pom version, `project.build.outputTimestamp` set to the current UTC time, the API compatibility report, the changes.xml release element, the news on index.adoc, and the site.xml menu). The news names only the major changes, for a quick glance; the `description` of the changes.xml release element names every theme. The version bump after a release stays `build: Set project version to <version>-SNAPSHOT`, together with the next API compatibility report, its site.xml menu item, a changes.xml release element, and a TBD news entry.
  - **Scopes:** the database names `db2`, `h2`, `hsqldb`, `mariadb`, `mckoi`, `mssql`, `mysql`, `netezza`, `oracle`, `postgresql`, and `ai`, `annotations`, `assertion`, `pom`, `log`, `docker`, `ci`, `database`, `dataset`, `junit`, `metadata`, `resultset`, `scripts`, `site`, `statement`, `search`, `util`, `ant`, `operation`, `spring`
- Java:
  - Use Eclipse code formatter settings file `java-codestyle-formatter.xml` when modifying or creating files (in dbUnit)
  - Use Eclipse code cleanup settings file `code-cleanup-eclipse.xml` when modifying or creating files
  - The rule to write JavaDoc covers only `src/main`.

- dbUnit Organization:

  - changes.xml file
    - Always create and commit changes.xml updates with the corresponding feature or bug changes.
    - Add changes.xml updates at the bottom of the list.
    - A documentation-only change gets no action. When the text is right and the code is wrong, it is a code fix and gets one.
    - The action for a fix of wrong or undocumented behavior says what a user who relied on it must change.
    - After every edit, rebase, and merge of the file, run `./mvnw changes:changes-validate -Dchanges.validate.failed=true`. Git can merge one `<action>` into another without a conflict; such a file still parses as XML, and without the property the goal only warns.
    - Ensure each changes.xml entry has these attributes populated and ask when unknown: dev, type, issue, system="github", and due-to.
    - Credit each change to the person who made it, the same in three places: the commit's author, the entry's `due-to`, and the GitHub issue's assignee.
      - `due-to` is the GitHub login of whoever made the change, a contributor or a committer.
      - `dev` is the committer who brought the change in: the author's own login when the author is a committer (such as jacobjdev), otherwise the login of the committer who applied it.
      - A commit made with an AI agent has the person who runs the agent as its author and the agent in a `Co-Authored-By:` trailer. The agent is never the author, `dev`, `due-to`, or assignee.
    - Valid entries for the type field are: add, fix, update, remove
    - Keep the release element's `description` attribute a short 1-2 sentence summary of the release's overall themes (e.g. "Test-suite hardening, connection-reuse caching, and assorted correctness fixes across export formats and timestamp handling"), not a per-entry concatenation. Update it only when a new theme is introduced, not on every `<action>` added — full detail belongs in each action's own text.
  - Tests that require a database to work are "integration tests", and therefore use the IT suffix.
  - Feature documents (requirements, design, decisions, implementation plan, and checklist) follow the rules of [feature-documents.adoc](https://github.com/dbunit/dbunit-claude-plugin/blob/main/plugins/dbunit/references/feature-documents.adoc) in `dbunit-claude-plugin`, which `docs/README.adoc` links to.

- dbUnit Core Specific Items:

  - Monitor a branch's coding work-in-progress CI pipeline build result at <https://github.com/dbunit/dbunit-extension/actions/workflows/build-any-branch-with-all-dbs.yml> for issues to correct.
  - A push publishes the documentation site from main only, so check a branch's site changes with a local build (`./mvnw clean install site`). After the merge, monitor the build result at <https://github.com/dbunit/dbunit-extension/actions/workflows/publish-docs.yml> for issues to correct.
  - When adding or adapting a step of a CI workflow, run the exact command of every changed step locally first. A step that only fills a cache or resolves dependencies can run tests too, and fail the job.

### Troubleshooting

Log files: All test output is written to log files in `target` directory. When a test failure needs deeper investigation, grep this file for the exception rather than relying solely on Failsafe report summaries.

Build tooling traps:

- javadoc shows only the first 100 warnings, and the build still passes. To see them all, add `<additionalOption>-Xmaxwarns 100000</additionalOption>` next to the `-Xdoclint` option in `pom.xml` for that run.
- A Checkstyle result counts only when the pinned engine ran: `target/site/checkstyle.html` names its version, which must be the `checkstyleVersion` of `pom.xml`.
- The index of search.maven.org is out of date: in December 2026, its newest dbUnit was 3.0.0. To see whether Maven Central has an artifact, read `https://repo1.maven.org/maven2/<group as a path>/<artifact>/maven-metadata.xml`.
- **Class paths.** Git Bash does not convert the `/c/...` paths of a list joined with `;`, so `java -cp ".;/c/lib/x.jar"` does not find the jar. Write `C:/...` paths, or run `java` and `javac` from PowerShell.
