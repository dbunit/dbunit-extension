"""For each commit of base..head, find which commits of the range wrote the lines it removes or
edits: git blame of those lines against its parent, with the history limited to the range.
A pure insertion blames the line above it, so neighbours show up as weak links. Lines of the
changelog are counted apart ("cx"), because every new changelog action sits under the previous
one and so always touches it.

usage: python -I -X utf8 blame_deps.py <repo> <base> <head> <out.json>
env:   SQUASH_CHANGELOG  changelog path (default src/changes/changes.xml)
Output: {"order": [short sha, ...], "commits": {short sha: {"author", "subject", "refs",
"files", "deps": {short sha: lines}, "cx": {short sha: lines}}}}. Takes minutes; run it in
the background.
"""
import json
import os
import re
import subprocess
import sys
from collections import defaultdict

REPO, BASE, HEAD, OUT = sys.argv[1:5]
CX = os.environ.get("SQUASH_CHANGELOG", "src/changes/changes.xml")


def git(*a):
    return subprocess.run(["git", "-C", REPO, *a], capture_output=True, text=True,
                          encoding="utf-8", errors="replace").stdout


shas = git("rev-list", "--reverse", f"{BASE}..{HEAD}").split()
short = {s: s[:9] for s in shas}
inrange = set(shas)
info = {}
for s in shas:
    an, subj, body = git("show", "-s", "--format=%an%x00%s%x00%B", s).split("\x00", 2)
    refs = re.findall(r"^Refs:\s*(\d+)", body, re.M)
    files = [l.split("\t")[-1] for l in git("show", "--name-status", "--format=", "-M", s).splitlines() if l]
    info[s] = {"author": an, "subject": subj, "refs": refs, "files": files,
               "deps": defaultdict(int), "cx": defaultdict(int)}

hunk = re.compile(r"^@@ -(\d+)(?:,(\d+))? \+")
for i, s in enumerate(shas):
    sys.stderr.write(f"{i + 1}/{len(shas)}\r")
    if i == 0:
        continue  # its parent is the base, so no commit of the range wrote what it changes
    cur = None
    ranges = defaultdict(list)
    for line in git("diff", "-U0", "--no-renames", f"{s}^", s).splitlines():
        if line.startswith("--- "):
            p = line[4:]
            cur = None if p == "/dev/null" else p[2:]
        elif line.startswith("@@") and cur:
            m = hunk.match(line)
            start = int(m.group(1))
            n = int(m.group(2) or 1)
            if n == 0:
                if start >= 1:
                    ranges[cur].append((start, start))
            else:
                ranges[cur].append((start, start + n - 1))
    for f, rs in ranges.items():
        args = ["blame", "--porcelain"]
        for a, b in rs:
            args += ["-L", f"{a},{b}"]
        for l in git(*args, f"{BASE}..{s}^", "--", f).splitlines():
            m = re.match(r"^([0-9a-f]{40}) \d+ \d+", l)
            if m and m.group(1) in inrange:
                key = "cx" if f == CX else "deps"
                info[s][key][short[m.group(1)]] += 1

res = {short[s]: {**v, "deps": dict(v["deps"]), "cx": dict(v["cx"])} for s, v in info.items()}
with open(OUT, "w", encoding="utf-8", newline="\n") as fh:
    json.dump({"base": BASE, "head": git("rev-parse", HEAD).strip(),
               "order": [short[s] for s in shas], "commits": res}, fh, indent=1)
sys.stderr.write(f"\n{len(shas)} commits written to {OUT}\n")
