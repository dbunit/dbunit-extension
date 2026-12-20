# dbUnit rules checklist

The written rules a commit range must follow. `check_rules.py` checks the mechanical ones; the rule id in brackets is its rule name. The rest need judgement. CLAUDE.md is the source for most of them; this list points to its section instead of restating it, so the two cannot drift. Rules that CLAUDE.md does not state are written out here.

Levels: **ERROR** breaks a written rule. **WARN** is a heuristic hit: read the line before calling it a violation. **NOTE** is a leftover `fixup!`, `amend!` or `squash!` commit, which is normal mid-branch and an ERROR (`--strict`) before a merge.

## Commit messages (CLAUDE.md "Commit Messages")

* Subject: `type(scope): Description` [subject-format], a type [subject-type] and scope [subject-scope] from CLAUDE.md's lists (the script reads them from CLAUDE.md at the head), no scope on a `release` commit [release-scope], 72 characters or fewer without a generated `fixup!`/`amend!`/`squash!` prefix [subject-length], a capital after the colon [subject-capital], no period [subject-period], no issue number [subject-issue-number], imperative mood [subject-imperative, WARN]. Judgement: `release` only for the release prep (`release: Prep <version>`); the version bump after a release is `build: Set project version to <version>-SNAPSHOT`.
* A blank line after the subject [body-blank-line]; every body line 72 characters or fewer, except an unbreakable token such as a trailer URL [body-wrap].
* `*` bullets, never `-` [bullet-dash]; each bullet ends with a period [bullet-period]; wrapped bullet lines indented two spaces [bullet-indent]; no blank line between bullets [bullet-blank-line].
* Plain text: no backticks, bold, headings or links [body-markdown]; no "This commit" filler [body-filler, WARN].
* One footer block at the end, with no blank line inside [footer-split]; the order `BREAKING-CHANGE:`, `Refs:`, then attribution [footer-order]; `Refs: <n>` with one bare number and no `#` [footer-refs-format]; `!` in the subject exactly when there is a `BREAKING-CHANGE:` footer [breaking-footer, footer-breaking-key].
* An `amend!` commit is checked by the message it carries after its first blank line.
* Judgement: the body says what and why, not how, in the active voice (CLAUDE.md "Writing"); it describes only the final state of the commit, with no intermediate fixes or review loops; it names no file that is not committed.

## Commit placement and topics (CLAUDE.md "Commits")

* Leftover `fixup!`/`amend!`/`squash!` commits [leftover-fixup, NOTE].
* A `feat` or `fix` commit that changes `src/main/java` with no test change [no-test-change, WARN].
* A `changes.xml` action added for an issue that the commit's `Refs:` does not name [changes-xml-without-refs, WARN]. An action the same commit removes elsewhere counts as moved, not added, as when a release prep moves actions into the new release.
* A `feat` or `fix` commit with `Refs: <n>` that changes `src/main/java` while `changes.xml` has no action for `<n>` [refs-without-changes-xml, WARN].
* A commit whose author is an AI agent [author-ai]: the person who runs the agent is the author, and the agent goes in a `Co-Authored-By:` trailer.
* A commit whose author is a bot (`dependabot[bot]`, `github-actions[bot]`) keeps the message its generator writes: the script skips the message rules for it.
* Judgement: one topic per commit; docs, tests and `changes.xml` in the commit of the change they belong to; a change to unmerged code is a `fixup!` or `amend!` of the commit that introduced it; contributor and bot commits keep their author.
* Each commit compiles on its own, as a rebase merge keeps every commit: `.claude/skills/dbunit-review-commits-squash/scripts/compile_changed.sh`.

## changes.xml (CLAUDE.md "dbUnit Organization")

For each action the range adds or rewords:
* `dev`, `type`, `issue`, `system` and `due-to` all set, `system="github"` [changes-xml-attribute]. An action of the Dependabot changelog workflow (`dev="dependabot"`) names a pull request, not an issue, and needs no `issue` or `system`.
* `type` is `add`, `fix`, `update` or `remove` [changes-xml-type].
* New actions go at the bottom of their release [changes-xml-order].
* The body is one line of prose [changes-xml-one-line]. The release announcement script reads one line per action and silently drops every action after a multi-line one, and the site report escapes HTML. For a list, write several actions with the same `issue`.
* Judgement: `due-to` is the author of the commit that owns the action, `dev` the committer who brought it in, and the issue's assignee the same person as `due-to`; `.claude/skills/dbunit-review-commits-accuracy/scripts/credit_check.py` checks them.
* Judgement: the action uses the active voice (CLAUDE.md "Writing").
* Judgement: only a change to released code gets an issue and an action (check with `git tag --contains` on the changed lines); the release `description` changes only for a new theme, and a commit that brings a new theme extends it in the same commit.

## Release prep (CLAUDE.md "Commit Types")

* When the range takes the pom to a release version, `project.build.outputTimestamp` changes too [release-timestamp]. It dates every entry of the jar: 3.5.2 and 3.5.3 shipped with the time of 3.5.1, as their prep commits were made by hand and the release steps did not name it.
* Judgement: the prep commit holds everything CLAUDE.md lists for it, or an earlier commit of the branch already does, such as the API compatibility report and its menu item.

## Java (CLAUDE.md "Code Style" and "Java")

* No JUnit 4 or TestNG: dbUnit 3.x supports neither [junit4-testng].
* AssertJ `.as()` messages end with a period [assertj-as-period]. A message built from anything other than string literals is skipped.
* New test methods are named `test<Method>_<State>_<Outcome>` [test-method-name]. Methods of nested fixture classes (indented deeper than a class member) are skipped.
* No blank line after an opening brace [blank-after-brace].
* JavaDoc on public classes and methods in `src/main` [javadoc-missing, WARN]; `@Override` methods are skipped. Judgement: active voice, complete sentences, a capital and a period in every part, `@param` and `@throws` included.
* Judgement: exception and log messages, comments, and `.as()` messages use the active voice and the tense of CLAUDE.md "Writing": "Could not count the rows of table X", not "The rows of table X could not be counted".
* `==` rather than `!=` in an `if` that has an `else` [not-equal-with-else, WARN].
* The Logger is the first member of the class [logger-first, WARN].
* No `utils` or `helper` classes or packages [util-helper-name, WARN].
* No `final` on classes [final-class, WARN, `src/main` only]. Not on value, data, config or stateless classes either; it is right only on a wrapper or proxy whose invariant a subclass would break, such as `TestScopedConnection`, or `UsedTesters.TesterReference`, whose identity `equals()` and `hashCode()` a subclass could break. The script skips a `final` class that extends a `java.lang.ref` reference or defines its own `equals()` or `hashCode()`; judge the rest.
* Test classes end with `Test` (unit), `IT` (needs a database) or `AT` [test-class-suffix, WARN]; a `...Test` class that uses the database environment should be an `...IT` [test-needs-db-it, WARN].
* Judgement: AssertJ, one expected object over field-by-field asserts, constructor injection, immutable state with no setters, single statements over nested calls.

## Site pages (`src/site`)

* No `a|` table cells [site-a-cell]: the Doxia bridge renders them as unprocessed text. Use plain `|` cells with `+` line breaks.
* No root-relative `link:/page.html[]` [site-root-link]: the site lives under a project subpath. Use a path relative to the page.
* Judgement: added prose uses the active voice (CLAUDE.md "Writing").
* Judgement: docs examples compile (`.claude/skills/dbunit-review-code-find/scripts/doc_snippets.py`).

## Files

* No NUL byte in a text file [nul-byte]: git then treats the file as binary, so it converts no line endings and shows no text diff. Write the character as an escape (`'\0'`) instead.
* No CRLF blob that git would rewrite [eol-crlf-blob]. The checkout is CRLF (`core.autocrlf=true`, `* text=auto`), and a tool that writes the index directly can commit CRLF. The rule decides the way git does, from the attributes at the head:
  * `text` set, or an `eol` attribute (`*.bat text eol=crlf`): git stores the file with LF, so a CRLF blob shows as modified once the file is touched. Reported for every file, Windows scripts included.
  * `text=auto`: git keeps a CRLF blob and status stays clean, but checkouts outside Windows get CRLF and `git add --renormalize` rewrites every line. Reported, except for `*.cmd` and `*.bat`, which `cmd.exe` needs in CRLF on every checkout.
  * `-text`, or content git's own heuristic calls binary (a lone CR, a NUL, many control characters): git converts nothing, so the CRs are intended. Not reported.

## Judgement checks with tools

* Time zones: the unit tests run in Europe/Berlin, which hides bugs west of UTC. For a change that turns text into DATE or TIMESTAMP values, run `.claude/skills/dbunit-review-code-find/scripts/run_tz.sh` with `America/Chicago`.
* Optional libraries: an expression that passes a subclass to an optional library's API (SnakeYAML, Jackson, POI) makes the outer class fail to load without that library. Keep such code in a nested class and run `OptionalLibraryMissingTest` after touching YAML, JSON or Excel code.
* Public API compatibility against the last release: `.claude/skills/dbunit-review-code-find/scripts/api_compat.py`.
* Database code: the touched ITs on every profile in `database-profiles.txt`, `.claude/skills/dbunit-review-code-fix/scripts/its_all_profiles.sh`.
* Public artifacts: no names from customer code bases; use neutral names such as `ACCOUNT`, `CUSTOMER`, `TRANSACTION`.
