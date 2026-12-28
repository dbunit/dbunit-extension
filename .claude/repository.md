# dbunit-extension

* **Release tags.** `dbunit-<x.y.z>`.
* **Layout.** One Maven module: `src/main/java`, `src/test/java`, and the site pages in `src/site/asciidoc`.
* **Rules check.** Every rule applies.
* **Credit check.** It applies.
* **Snapshot for probes.** `snapshot.sh . <sha> <dir>`, with no Maven arguments.
* **Compiling one commit.** The default, a compile with the Maven wrapper.
* **Tip checks.** `verify_copy.sh . <work dir> <name>` runs those of the `tipChecks` setting: the unit suite, javadoc, checkstyle, `changes:changes-validate`, and a test compile against the oldest supported versions, which fails on a JUnit API newer than the documented minimum. Expect no new javadoc warnings and 0 checkstyle errors. Also run `SiteAsciiDocTest` after doc edits. In the setting, the javadoc command has no `-q`, which hides its warnings. The last command names the profiles that are active by default too, as naming one switches them off, and it is last because it cleans the target folder.
* **Database checks.** Run the touched ITs on hsqldb and on the database the change is about, and the whole IT suite on hsqldb. CI runs every profile after the push.

  Run the touched ITs on every profile first when the change alters, for more than one database, the SQL that dbUnit sends, the JDBC metadata it reads, or how it reads or writes a column value. Do this once, on the finished work, not after each commit. When in doubt, leave it to CI.

  One profile: `./mvnw -o verify -P<profile> -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false "-Dit.test=<IT classes>"`. Every profile: `its_all_profiles.sh . HEAD <work dir> <IT classes>`. The server databases need Docker.
* **Sweeps.** All of `sweeps.md`.
* **Checks while working.** `./mvnw clean test` is the whole unit suite, and `./mvnw -o test -Dtest=<Class>` one class. The unit tests run in Europe/Berlin (the pom's `test.timezone`).
* **Checks for some changes.** For date or time values, the unit tests in a western time zone too. For YAML, JSON, or Excel code, `OptionalLibraryMissingTest`: those libraries are optional.
* **Tests.** A test that needs a database is an `IT`. Name test methods `test<Method>_<State>_<Outcome>`, and prefer AssertJ with an `.as()` message ending in a period.
* **Reviews.** Also look for wrong behavior on another database, in another time zone, and without the optional libraries.
* **Site.** Build it in a throwaway copy with `./mvnw clean package site -DskipTests`, and read the changed pages under `target/site`.
* **CI.** `build-any-branch-with-all-dbs.yml`: the compile and the unit tests, the oldest supported versions, and the ITs of each profile of `database-profiles.txt`, in UTC. It can start by hand. It skips the pull request run of a branch of the repository, as the push run built the branch. Reproduce a unit test or an IT with the commands above, and add `-Duser.timezone=UTC` for a date or time failure of an IT. Both parts of `known-causes.md` apply. `publish-docs.yml` publishes the site, from `main` only.
* **Releases.** A minor release ships from `main`, and a patch release from `releases/<x.y>.x`.
* **Issues.** Label groups `area:`, `db:`, `format:`, and `type:`. The project board is project 5, "dbunit-extension Kanban". The `CLAUDE.md` wants an issue's milestone, Status, and assignee set, without asking, when its commit lands. Many issues came from SourceForge.

## Rules reviews keep catching

* Don't use `final` on classes.
* dbUnit never commits or rolls back a transaction it did not begin.
* The same annotation behaves the same in the JUnit and Spring bindings.
* Every setting of the annotations goes through one configuration annotation: no annotation for one feature or switch, and no per-test configuration yet.
* Docs recommend the row count check on every run, locally and in CI, although it is off by default. A scheduled run alone is the last resort.
* The most common expected file has the ID column first, numbered from 1, and compares it with a greater-or-equal comparer. Test a change to the sort, the comparers, or the row matching with such a file: with more than 9 rows, with and without an omitted column, with and without `sortOnFilteredColumnsOnly`, and with actual IDs that start at 1 and at a higher number.
