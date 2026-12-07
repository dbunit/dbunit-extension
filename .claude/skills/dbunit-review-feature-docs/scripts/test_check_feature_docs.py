"""Proves every rule of check_feature_docs.py: each fires on documents that break it, and none
fires on documents that follow them all.

usage: test_check_feature_docs.py <empty work dir>

It writes small requirements and design documents into <work dir>, runs check_feature_docs.py
on each pair, and prints what is missing or unexpected. Exit 0 means every rule behaved. Run it
after every change to check_feature_docs.py, and give a new rule a bad and a good case.
"""
import json
import os
import subprocess
import sys

here = os.path.dirname(os.path.abspath(__file__))
checker = os.path.join(here, "check_feature_docs.py")
root = sys.argv[1]
os.makedirs(root, exist_ok=True)

GOOD_REQ = """= Widget: Requirements

The requirements of the widget.
"Fails" means the test fails before any work, unless the row says otherwise.

[#basics]
== Basics

[cols="1,6", options="header"]
|===
|ID |Requirement

|AA-1
|A widget turns, stops, and starts again.

|AA-2
|A widget that is stuck fails, naming the widget.

|AA-3
|A widget keeps its colour.

|AA-4a
|A red widget stays red.

|AA-4b
|A blue widget stays blue.
|===

[#constraints]
== Constraints

[cols="1,6", options="header"]
|===
|ID |Requirement

|CN-1
|The widget reads its settings by reflection, and its internal types live in `org.widget.internal`.
|===

[#scenarios]
== Usage Scenarios

[cols="1,8", options="header"]
|===
|ID |Scenario

|SC-1
|A widget on a desk.
|===
"""

GOOD_DESIGN = """= Widget: Design

How the widget meets AA-1 to AA-3, AA-4, and CN-1.

[#packages]
== Packages and Types

[cols="2,1,5", options="header"]
|===
|Package |API |Types

|`org.widget`
|Public
|`Widget`, `Colour`.

|`org.widget.internal`
|Internal
|`Spinner`, `Brake`. The rest of `org.widget` (`Widget`, ...) is API.
|===

[#trace]
== Trace

[cols="1,3", options="header"]
|===
|ID |Met by

|AA-1 to AA-3
|<<packages>>

|AA-4
|<<packages>>

|CN-1
|<<packages>>
|===
"""

BAD_REQ = """= Widget: Requirements

The requirements of the widget.

[#basics]
== Basics

[cols="1,6", options="header"]
|===
|ID |Requirement

|AA-1
|A widget turns, stops and starts again.

|AA-1
|The `Spinner` turns the widget by reflection, through its brake override.

|AA-2
|Each widget gets an integration test on every database profile, and AA-1 comes first.
|===
"""

BAD_DESIGN_NO_TRACE = """= Widget: Design

How the widget meets AA-1 and ZZ-9.

[#packages]
== Packages and Types

[cols="2,1,5", options="header"]
|===
|Package |API |Types

|`org.widget.internal`
|Internal
|`Spinner`.
|===
"""

BAD_DESIGN_SHORT_TRACE = GOOD_DESIGN.replace("|AA-1 to AA-3\n", "|AA-1\n")


def write(name, text):
    path = os.path.join(root, name)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    return path


def run(req, design):
    out = os.path.join(root, "out.json")
    subprocess.run([sys.executable, "-I", "-X", "utf8", checker, write("req.adoc", req),
                    write("design.adoc", design), "--json", out], capture_output=True)
    with open(out, encoding="utf-8") as f:
        result = json.load(f)
    return {rule: len(found) for rule, found in result["hits"].items()}, result["summary"]


problems = []
good, good_summary = run(GOOD_REQ, GOOD_DESIGN)
if good:
    problems.append(f"fired on the good documents: {good}")
if good_summary["uncited"]:
    problems.append(f"ranges or groups not counted as cited: {good_summary['uncited']}")

bad, _ = run(BAD_REQ, BAD_DESIGN_NO_TRACE)
expected_bad = {"req-id-duplicate", "req-fails-undefined", "design-unknown-id", "design-uncited",
                "design-no-trace", "req-internal-type", "req-mechanism-wording",
                "req-process-wording", "serial-comma"}
missing = sorted(expected_bad - set(bad))
unexpected = sorted(set(bad) - expected_bad)
if missing:
    problems.append(f"did not fire on the bad documents: {missing}")
if unexpected:
    problems.append(f"unexpected on the bad documents: {unexpected}")
if bad.get("req-mechanism-wording") != 1:
    problems.append(f"req-mechanism-wording fired {bad.get('req-mechanism-wording')} times, expected 1 "
                    "(one line with reflection and an override; the constraints are exempt)")
if bad.get("req-process-wording") != 1:
    problems.append(f"req-process-wording fired {bad.get('req-process-wording')} times, expected 1")

short, _ = run(GOOD_REQ, BAD_DESIGN_SHORT_TRACE)
if short.get("trace-missing-id") != 2:
    problems.append(f"trace-missing-id fired {short.get('trace-missing-id')} times, expected 2 (AA-2, AA-3)")

rules = len(expected_bad) + 1
print("\n".join(problems) or f"all {rules} rules behave")
sys.exit(1 if problems else 0)
