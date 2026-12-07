# Feature documents checklist

The judgement items of a review of a feature's requirements and design. `docs/README.adoc` is the source of the rules; this list says how to find a breach and gives an example of each. The script's rule name is in brackets where it helps.

## Role: does each document do its job

* **Mechanism in a requirement.** A row says how instead of what: an internal type, "by reflection", "through the override", or the class where the code goes [req-internal-type, req-mechanism-wording]. Example: "the change is in DefaultPrepAndExpectedTestCase, so that runTest() gets it too" becomes "runTest() and the annotations both stay quiet", and the class goes into the design.
* **A constraint is not a leak.** A limit set on the solution on purpose stays in the requirements, under Constraints: wrapping the existing classes, the oldest supported versions, no runtime dependency, the public API, or a meaning that may never change after a release. Calling it a leak is a wrong finding.
* **Process in a requirement.** Test plans, database profiles, CI jobs, sweeps, and "comes first" belong in the plan [req-process-wording].
* **Rejected lists.** A rejected feature or behaviour stays in the requirements; a rejected mechanism goes to the design. The same item in both lists is said once in each, as a feature and as a mechanism.
* **Testable rows.** One statement per ID. A row that lists several failures becomes lettered IDs, so that each test names one.
* **Fails.** The introduction defines what "fails" means by default [req-fails-undefined], and a row that means something else says so.
* **Design content.** Every type the design names has its job. The public API has signatures. Shared state names its cache, its scope, and why it is thread safe. A section lists the requirements met without new code. A trace table maps every ID [design-no-trace, trace-missing-id].

## Coverage: does the design meet every requirement

* **Uncited IDs** [design-uncited]: sort each into covered without the ID, met without new code, real gap, or not a design topic.
* **Met without new code needs proof.** Say what meets it, and check it in the code or with a probe. Example: "a @TestFactory's dynamic tests run between beforeTestExecution and afterTestExecution" was probed in same-thread and in concurrent mode before it went in.
* **Design claims against the code.** Example: a row said a test's annotation beats a system property, but the configuration class ranked the property's "false" above the annotation; the row was wrong.
* **Stale citations** [design-unknown-id]: an ID that a later edit removed or renumbered.

## Consistency

* **Contradiction.** Two rows that cannot both hold. Example: one row failed "two fields with one marker in one class", while another allowed two named markers in one class.
* **A rule against a constraint.** Example: a requirement that a field marker registers the extension needs JUnit 5.8, above the supported 5.7.
* **An order that decides nothing.** Example: a resolution order between two markers that another row already makes impossible in one class.
* **An "only" list that misses a case.** Example: "the deliberate differences are only these four" while a check makes a fifth.
* **Wording the code contradicts.** Example: "tables are matched ignoring case unless the feature is on", while the rule lookup ignores case always. Whether to keep the code or the wording is a choice: a row.
* **A consequence nobody chose.** Example: an alias attribute makes `value` optional, so the bare annotation silently means "none". State it, and make it a row.
* **Two rows that say the same thing differently.** Example: one row puts a teardown "where the tester is built", another puts it in an annotation.

## Readiness

* **Pending rows.** A TODO row that changes requirement IDs blocks building them. List each with the IDs it changes.
* **The delta.** The design describes the end state; the change from the head belongs in the implementation plan, not in the design.
* **Behaviour with no requirement.** A warning or a check in the code that no row describes. Example: a warning about an overridden configuration hook.
