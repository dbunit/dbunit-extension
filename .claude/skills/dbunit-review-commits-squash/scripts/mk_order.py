"""Turns a group plan into the explicit step order that build_order.py builds.

Each group becomes one step at its landing member; every other commit is a step of its own.
Edit the order by hand to move a commit that blocks a group, for example a removal that must
come after the group's commit ("37" moved to the line after "A23: 34 51").

usage: python -I -X utf8 mk_order.py <clone> <plan.txt> <order.txt>
"""
import os
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from plan import read_plan  # noqa: E402

clone, planf, outf = sys.argv[1:4]
total = int(subprocess.run(["git", "-C", clone, "rev-list", "--count", "base..tip"],
                           capture_output=True, text=True, check=True).stdout)
member = {}
for grp in read_plan(planf):
    for n in grp["members"]:
        member[n] = grp
out = []
for i in range(1, total + 1):
    if i not in member:
        out.append(str(i))
        continue
    grp = member[i]
    g = grp["members"]
    if i != (g[-1] if grp["late"] else g[0]):
        continue
    by = grp["by"] if grp["by"] is not None else i
    out.append(f"{grp['name']}: {' '.join(map(str, g))} @by={by}")
with open(outf, "w", encoding="utf-8", newline="\n") as fh:
    fh.write("\n".join(out) + "\n")
print(f"{total} commits -> {len(out)} steps in {outf}")
