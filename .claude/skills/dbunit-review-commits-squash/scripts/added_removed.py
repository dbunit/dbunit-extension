"""Code added and then removed inside base..head: identifiers (types, methods, constants)
declared on a "+" line of a Java source file by one commit and on a "-" line by a later commit,
and absent from that source tree at the head. Such a pair is churn that blame can miss when the
removing commit deletes the whole block.

usage: python -I -X utf8 added_removed.py <repo> <base> <head>
env:   SQUASH_SRC  source root to scan (default src/main/java); Java declarations only
"""
import collections
import os
import re
import subprocess
import sys

R, BASE, HEAD = sys.argv[1:4]
SRC = os.environ.get("SQUASH_SRC", "src/main/java")


def git(*a):
    return subprocess.run(["git", "-C", R, *a], capture_output=True).stdout.decode("utf-8", "replace")


shas = git("rev-list", "--reverse", f"{BASE}..{HEAD}").split()
info = {s: git("show", "-s", "--format=%h %an | %s", s).strip() for s in shas}
DECL = re.compile(r"^\s*(?:@\w+\s+)*(?:public|protected|private|static|final|abstract|default|synchronized|\s)*"
                  r"(?:(?:class|interface|enum|record)\s+(\w+)|[\w<>\[\],.? ]+\s+(\w+)\s*\(|[\w<>\[\],.? ]+\s+([A-Z_][A-Z0-9_]+)\s*=)")
KEYWORDS = {"if", "for", "while", "switch", "catch", "return", "new", "throw", "super", "this"}
added = collections.defaultdict(list)
removed = collections.defaultdict(list)
for i, s in enumerate(shas):
    for line in git("show", "--format=", "-U0", "--no-renames", s, "--", SRC).splitlines():
        if line[:1] not in "+-" or line[:3] in ("+++", "---"):
            continue
        m = DECL.match(line[1:])
        if not m:
            continue
        name = next(g for g in m.groups() if g)
        if name in KEYWORDS:
            continue
        (added if line[0] == "+" else removed)[name].append(i)
tipwords = set(git("grep", "-hoE", r"\b\w+\b", HEAD, "--", SRC).split())
rows = []
for name, ai in added.items():
    if name in tipwords:
        continue
    first = min(ai)
    later = [j for j in removed.get(name, []) if j > first]
    if later:
        rows.append((first + 1, max(later) + 1, name))
for a, b, name in sorted(rows):
    print(f"{name}: added #{a} [{info[shas[a - 1]][:70]}] removed #{b} [{info[shas[b - 1]][:70]}]")
print(len(rows), "identifiers")
