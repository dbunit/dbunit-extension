"""Checks candidate groups against blame_deps.py output, before any replay.

groups.txt: one group per line, "NAME: n n n" (1-based positions in base..head).
For each group it prints:
  authors      the members' authors;
  early        landing at the first member: OK, or "m<-p" when member m rewrites lines of a
               non-member p that lies between the first member and m (m cannot move back past p);
  late         landing at the last member: OK, or "x->m" when a non-member x between m and the
               last member rewrites lines of member m (m cannot move forward past x);
  crosses      commits of other authors inside the span, which the move replays on a new parent;
  same files   non-members inside the span that touch the members' files (changelog aside).
Blame sees line links only. A moved commit can also need a class, method or import that an
unmoved commit adds; only a compile of every changed commit finds that.

usage: python -I -X utf8 check_groups.py <blame-deps.json> <groups.txt>
env:   SQUASH_CHANGELOG  changelog path (default src/changes/changes.xml)
"""
import json
import os
import sys

CX = os.environ.get("SQUASH_CHANGELOG", "src/changes/changes.xml")
d = json.load(open(sys.argv[1], encoding="utf-8"))
order = d["order"]
c = d["commits"]
pos = {s: i + 1 for i, s in enumerate(order)}
at = {i + 1: dict(c[s], sha=s) for i, s in enumerate(order)}
for line in open(sys.argv[2], encoding="utf-8"):
    line = line.strip()
    if not line or line.startswith("#"):
        continue
    name, nums = line.split(":", 1)
    g = sorted(int(x) for x in nums.split() if x.isdigit())
    first, last = g[0], g[-1]
    authors = {at[n]["author"] for n in g}
    early = [f"{m}<-{pos[dep]}" for m in g for dep in at[m]["deps"] if first < pos[dep] < m and pos[dep] not in g]
    late = [f"{x}->{m}" for m in g for x in range(m + 1, last) if x not in g and at[m]["sha"] in at[x]["deps"]]
    crossed = sorted({x for x in range(first + 1, last) if x not in g and at[x]["author"] not in authors})
    files = set()
    for m in g:
        files |= {f for f in at[m]["files"] if f != CX}
    overlap = sorted({x for x in range(first + 1, last) if x not in g and files & set(at[x]["files"])})
    print(f"{name.strip()}: {g} authors={sorted(authors)}")
    print(f"   early={'OK' if not early else ' '.join(early)}  late={'OK' if not late else ' '.join(late)}")
    if crossed:
        print(f"   crosses other-author commits: {crossed} ({', '.join(sorted({at[x]['author'] for x in crossed}))})")
    if overlap:
        print(f"   non-members in the span touching the same files: {overlap}")
