"""Checks a feature's requirements and design documents against the mechanical rules of
docs/README.adoc.

usage: check_feature_docs.py <requirements.adoc> <design.adoc> [--json <out file>]
                             [--not-design <prefixes>]

It reads the two files as they are on disk. Each hit is ERROR (breaks a written rule), WARN (a
heuristic or a gap: judge it), or NOTE (a hint, often a false positive). --not-design names the
ID prefixes whose rows the design does not meet, comma separated (default SC,DO: the usage
scenarios and the documentation). Exit 1 when there is an ERROR.
"""
import argparse
import json
import re
import sys
from collections import defaultdict

ROW_ID = re.compile(r"^\|([A-Z]{2}-\d+[a-z]?)\s*$")
CITED_ID = re.compile(r"\b([A-Z]{2})-(\d+)([a-z]?)\b")
CITED_RANGE = re.compile(r"\b([A-Z]{2})-(\d+) to (?:([A-Z]{2})-)?(\d+)\b")
ANCHOR = re.compile(r"^\[#([\w-]+)\]\s*$")
BACKTICKED_TYPE = re.compile(r"`([A-Z][A-Za-z0-9]+)`")
PUBLIC_NOTE = re.compile(r"\b(?:is|are) (?:public )?API\b|\bpublic\b", re.I)
MECHANISM = [
    (re.compile(r"\bby reflection\b|\breflectively\b", re.I), "reflection"),
    (re.compile(r"\bby class name\b|\bby name or by reflection\b", re.I), "class-name lookup"),
    (re.compile(r"\bthrough (?:its|the|a) (?:[\w-]+ ){0,3}override\b", re.I), "an override hook"),
    (re.compile(r"`[\w.]+\.internal`|\binternal (?:type|class|package)\b", re.I), "an internal package or type"),
]
PROCESS = [
    (re.compile(r"\bintegration tests?\b", re.I), "an integration test"),
    (re.compile(r"\bdatabase profiles?\b", re.I), "the database profiles"),
    (re.compile(r"\bCI (?:job|run|build)\b"), "a CI job"),
    (re.compile(r"\bbefore the merge\b|\bbefore merging\b", re.I), "a step before the merge"),
    (re.compile(r"\bsweep\b", re.I), "a sweep"),
    (re.compile(r"\bcomes? first\b", re.I), "the order of work"),
]
ITEM = r"[^\s,;:.()]+"
SERIAL = re.compile(r"(?:^|[,;:(]\s?)((?:%s\s){0,3}%s), (?!(?:and|or|then|but)\b)((?:%s\s){0,3}%s) (and|or) "
                    % (ITEM, ITEM, ITEM, ITEM))


class Report:
    def __init__(self):
        self.hits = defaultdict(list)
        self.levels = {}

    def add(self, level, rule, where, detail):
        self.levels[rule] = level
        self.hits[rule].append({"where": where, "detail": detail})

    def has_error(self):
        return any(self.levels[r] == "ERROR" for r in self.hits)


def read(path):
    with open(path, encoding="utf-8") as f:
        return f.read().split("\n")


def sections(lines):
    """Maps each line number (1-based) to the anchor of the section it is in."""
    current, out = "", {}
    for i, line in enumerate(lines, 1):
        m = ANCHOR.match(line)
        if m:
            current = m.group(1)
        out[i] = current
    return out


def requirement_ids(lines):
    found = defaultdict(list)
    for i, line in enumerate(lines, 1):
        m = ROW_ID.match(line)
        if m:
            found[m.group(1)].append(i)
    return found


def cited_ids(lines, known):
    """The requirement IDs the text names: single IDs, "X-1 to X-4" ranges, and a group ID,
    such as VE-4, for every lettered ID of the group."""
    cited = set()
    for line in lines:
        for m in CITED_RANGE.finditer(line):
            prefix = m.group(1)
            if m.group(3) and m.group(3) != prefix:
                continue
            for n in range(int(m.group(2)), int(m.group(4)) + 1):
                cited.add(f"{prefix}-{n}")
        for m in CITED_ID.finditer(line):
            cited.add(m.group(0))
    for rid in known:
        group = re.sub(r"[a-z]$", "", rid)
        if group != rid and group in cited:
            cited.add(rid)
    return cited


def table_cells(lines):
    """The cells of the AsciiDoc tables in lines, as rows, one cell per line that starts with
    '|' and continuation lines joined to the cell before them."""
    rows, cells, in_table, columns = [], [], False, 0
    for line in lines:
        if line.startswith("[cols="):
            columns = len(re.search(r'cols="([^"]*)"', line).group(1).split(","))
        if line.strip() == "|===":
            if in_table:
                rows.extend(cells[i:i + columns] for i in range(0, len(cells), columns or 1))
                cells = []
            in_table = not in_table
            continue
        if not in_table or not line.strip():
            continue
        if line.startswith("|"):
            cells.extend(c.strip() for c in re.split(r"(?<!\S)\|", line) if c.strip())
        elif cells:
            cells[-1] += " " + line.strip()
    return rows


def internal_types(design_lines):
    """The type names the design's packages table marks internal or package-private."""
    marks = sections(design_lines)
    packages = [l for i, l in enumerate(design_lines, 1) if marks[i] == "packages"]
    names = set()
    for row in table_cells(packages)[1:]:
        if len(row) < 3:
            continue
        package, api, types = row[0], row[1], row[2]
        if "Package-private:" in types:
            types = types.split("Package-private:", 1)[1]
        elif "Internal" not in api and ".internal`" not in package:
            continue
        for sentence in re.split(r"(?<=\.)\s+", types):
            if not PUBLIC_NOTE.search(sentence):
                names.update(BACKTICKED_TYPE.findall(sentence))
    return names


def check(req_path, design_path, not_design):
    report = Report()
    req, design = read(req_path), read(design_path)
    req_marks = sections(req)
    ids = requirement_ids(req)
    for rid, where in ids.items():
        if len(where) > 1:
            report.add("ERROR", "req-id-duplicate", f"{req_path}:{where[1]}",
                       f"{rid} is the ID of {len(where)} rows (lines {', '.join(map(str, where))})")
    intro = "\n".join(req[:next((i for i, l in enumerate(req) if l.startswith("== ")), len(req))])
    if '"Fails"' not in intro:
        report.add("WARN", "req-fails-undefined", f"{req_path}:1",
                   'the introduction does not define what "fails" means')

    behaviour = {rid for rid in ids if rid.split("-")[0] not in not_design}
    cited = cited_ids(design, ids)
    known_groups = {re.sub(r"[a-z]$", "", rid) for rid in ids}
    for i, line in enumerate(design, 1):
        for m in CITED_ID.finditer(line):
            rid = m.group(0)
            if rid not in ids and rid not in known_groups:
                report.add("WARN", "design-unknown-id", f"{design_path}:{i}",
                           f"{rid} is no requirement ID")
    uncited = sorted(behaviour - cited, key=id_order)
    for rid in uncited:
        report.add("WARN", "design-uncited", f"{req_path}:{ids[rid][0]}",
                   f"{rid}: the design does not name it, so its 'how' is not shown")

    design_marks = sections(design)
    trace = [l for i, l in enumerate(design, 1) if design_marks[i] == "trace"]
    if not trace:
        report.add("WARN", "design-no-trace", f"{design_path}:1",
                   "no [#trace] section maps each requirement ID to its design section")
    else:
        traced = {row[0] for row in table_cells(trace)[1:] if row}
        traced = cited_ids(sorted(traced), ids) | traced
        for rid in sorted(behaviour - traced, key=id_order):
            report.add("ERROR", "trace-missing-id", f"{design_path}:1",
                       f"{rid} has no row in the trace table")

    hidden = internal_types(design)
    for i, line in enumerate(req, 1):
        if req_marks[i] in ("constraints", "rejected"):
            continue
        for name in hidden:
            if re.search(r"\b%s\b" % re.escape(name), line):
                report.add("WARN", "req-internal-type", f"{req_path}:{i}",
                           f"names {name}, which the design marks internal")
        mechanism = [what for pattern, what in MECHANISM if pattern.search(line)]
        if mechanism:
            report.add("WARN", "req-mechanism-wording", f"{req_path}:{i}",
                       f"describes {', '.join(mechanism)}; say the behaviour and move the mechanism to the design")
        process = [what for pattern, what in PROCESS if pattern.search(line)]
        if process:
            report.add("WARN", "req-process-wording", f"{req_path}:{i}",
                       f"names {', '.join(process)}; process belongs in the implementation plan")

    for path, lines in ((req_path, req), (design_path, design)):
        for i, line in enumerate(lines, 1):
            if line.startswith(("[", "|===", "//")):
                continue
            text = re.sub(r"`[^`]*`", "CODE", line)
            for m in SERIAL.finditer(text):
                report.add("NOTE", "serial-comma", f"{path}:{i}",
                           f"'{m.group(0).strip(',;:( ')}': if this is a list of three or more, "
                           f"put a comma before '{m.group(3)}'; a pair or a clause takes none")
    summary = {"requirement_ids": len(ids), "behaviour_ids": len(behaviour),
               "cited_by_design": len(behaviour & cited), "uncited": uncited}
    return report, summary


def id_order(rid):
    m = re.match(r"([A-Z]{2})-(\d+)([a-z]?)", rid)
    return (m.group(1), int(m.group(2)), m.group(3))


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("requirements")
    parser.add_argument("design")
    parser.add_argument("--json")
    parser.add_argument("--not-design", default="SC,DO")
    args = parser.parse_args()
    not_design = {p.strip() for p in args.not_design.split(",") if p.strip()}
    report, summary = check(args.requirements, args.design, not_design)
    print(f"{summary['requirement_ids']} requirement IDs, {summary['behaviour_ids']} that the design "
          f"meets, {summary['cited_by_design']} cited by the design, {len(summary['uncited'])} not cited")
    for level in ("ERROR", "WARN", "NOTE"):
        for rule in sorted(r for r in report.hits if report.levels[r] == level):
            found = report.hits[rule]
            print(f"\n{level} {rule} ({len(found)})")
            for hit in found:
                print(f"  {hit['where']}: {hit['detail']}")
    if args.json:
        with open(args.json, "w", encoding="utf-8") as f:
            json.dump({"summary": summary,
                       "hits": report.hits,
                       "levels": report.levels}, f, indent=1)
    sys.exit(1 if report.has_error() else 0)


if __name__ == "__main__":
    main()
