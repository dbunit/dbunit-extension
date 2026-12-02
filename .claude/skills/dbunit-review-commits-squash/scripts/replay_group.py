"""Dry run of each group alone, with git merge-tree in the clone (plumbing only: no ref moves,
only dangling objects).

The run covers the group's span first..last, starting from the first member's original parent.
An early landing applies the members first and then the other commits of the span; a late
landing applies the others first. A conflict in the changelog alone is resolved with that
commit's own changelog, because the build step word-merges it later. Success means no other
conflict, and the tree at the end of the span equals the last member's original tree (changelog
aside).

usage: python -I -X utf8 replay_group.py <clone> <plan.txt>
env:   SQUASH_CHANGELOG  changelog path (default src/changes/changes.xml)
"""
import os
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from plan import read_plan  # noqa: E402

clone, planf = os.path.abspath(sys.argv[1]), sys.argv[2]
ENV = dict(os.environ, GIT_INDEX_FILE=os.path.join(clone, ".git", "replay-index"))
CX = os.environ.get("SQUASH_CHANGELOG", "src/changes/changes.xml")


def git(*a, env=None):
    r = subprocess.run(["git", "-C", clone, *a], capture_output=True, text=True,
                       encoding="utf-8", errors="replace", env=env)
    if r.returncode not in (0, 1):
        raise SystemExit(f"git {a} failed: {r.stderr}")
    return r


def with_cx(tree, src_commit):
    git("read-tree", tree, env=ENV)
    blob = git("rev-parse", f"{src_commit}:{CX}").stdout.strip()
    git("update-index", "--cacheinfo", f"100644,{blob},{CX}", env=ENV)
    return git("write-tree", env=ENV).stdout.strip()


shas = git("rev-list", "--reverse", "base..tip").stdout.split()
for grp in read_plan(planf):
    name, late, g = grp["name"], grp["late"], grp["members"]
    first, last = g[0], g[-1]
    others = [n for n in range(first, last + 1) if n not in g]
    order = (others + g) if late else (g + others)
    cur = git("rev-parse", f"{shas[first - 1]}^").stdout.strip()
    bad, cx = None, 0
    for n in order:
        c = shas[n - 1]
        r = git("merge-tree", "--write-tree", "--name-only", "--no-messages", f"--merge-base={c}^", cur, c)
        out = r.stdout.splitlines()
        tree, conflicted = out[0], sorted(set(out[1:]))
        if r.returncode == 1:
            real = [f for f in conflicted if f != CX]
            if real:
                bad = (n, real)
                break
            cx += 1
            tree = with_cx(tree, c)
        cur = git("commit-tree", tree, "-p", cur, "-m", f"replay {name} {n}").stdout.strip()
    land = "late" if late else "early"
    if bad:
        print(f"{name} {g} {land}: CONFLICT applying #{bad[0]}: {', '.join(bad[1])}")
        continue
    final = with_cx(git("rev-parse", f"{cur}^{{tree}}").stdout.strip(), shas[last - 1])
    orig = git("rev-parse", f"{shas[last - 1]}^{{tree}}").stdout.strip()
    print(f"{name} {g} {land}: clean, changelog-only conflicts={cx}, span end tree equals original={final == orig}")
