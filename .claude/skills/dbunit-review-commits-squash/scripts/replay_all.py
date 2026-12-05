"""Dry run of every group of a plan together, over the whole range (plumbing only).

Prints the commit count before and after, the number of changelog-only conflict steps, and
whether the final tree equals the tip's (changelog taken from the tip). Writes
"NAME <sha of the squashed commit>" per group to <out>, so the squashed commits can be compiled
before a real build. The commits between members are not listed; build_order.py lists every
changed commit.

usage: python -I -X utf8 replay_all.py <clone> <plan.txt> <out.txt>
env:   SQUASH_CHANGELOG  changelog path (default src/changes/changes.xml)
"""
import os
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from plan import read_plan  # noqa: E402

clone, planf, outf = os.path.abspath(sys.argv[1]), sys.argv[2], sys.argv[3]
ENV = dict(os.environ, GIT_INDEX_FILE=os.path.join(clone, ".git", "replay-index"))
CX = os.environ.get("SQUASH_CHANGELOG", "src/changes/changes.xml")


def git(*a, env=None):
    r = subprocess.run(["git", "-C", clone, *a], capture_output=True, text=True,
                       encoding="utf-8", errors="replace", env=env)
    if r.returncode not in (0, 1):
        raise SystemExit(f"git {a} failed: {r.stderr}")
    return r


def with_cx(tree, src):
    git("read-tree", tree, env=ENV)
    blob = git("rev-parse", f"{src}:{CX}").stdout.strip()
    git("update-index", "--cacheinfo", f"100644,{blob},{CX}", env=ENV)
    return git("write-tree", env=ENV).stdout.strip()


shas = git("rev-list", "--reverse", "base..tip").stdout.split()
member = {}
for grp in read_plan(planf):
    for n in grp["members"]:
        member[n] = grp
steps = []
for i in range(1, len(shas) + 1):
    if i in member:
        grp = member[i]
        g = grp["members"]
        if i == (g[-1] if grp["late"] else g[0]):
            steps.append((grp["name"], g))
    else:
        steps.append((str(i), [i]))
cur = git("rev-parse", "base").stdout.strip()
cx = 0
land = []
for label, g in steps:
    for n in g:
        c = shas[n - 1]
        r = git("merge-tree", "--write-tree", "--name-only", "--no-messages", f"--merge-base={c}^", cur, c)
        out = r.stdout.splitlines()
        tree, conflicted = out[0], sorted(set(out[1:]))
        if r.returncode == 1:
            real = [f for f in conflicted if f != CX]
            if real:
                raise SystemExit(f"CONFLICT at step {label} applying #{n}: {real}")
            cx += 1
            tree = with_cx(tree, c)
        cur = git("commit-tree", tree, "-p", cur, "-m", f"replay {label} {n}").stdout.strip()
    if len(g) > 1:
        land.append(f"{label} {cur}")
final = with_cx(git("rev-parse", f"{cur}^{{tree}}").stdout.strip(), shas[-1])
tip = git("rev-parse", "tip^{tree}").stdout.strip()
with open(outf, "w", encoding="utf-8", newline="\n") as fh:
    fh.write("\n".join(land) + "\n")
print(f"commits {len(shas)} -> {len(steps)}; conflicts outside the changelog 0; changelog-only conflict steps {cx}; "
      f"final tree equals tip (changelog from tip) = {final == tip}")
