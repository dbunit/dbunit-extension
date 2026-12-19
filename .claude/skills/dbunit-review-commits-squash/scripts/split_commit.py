"""Splits commit N of base..tip by path, in the clone: first a commit with only N's changes to
the given paths, then N's full tree. Both halves keep N's message and author. The second half
keeps N's dates; the first half's author and committer times are N's, moved back by one random
offset of up to 15 minutes that keeps both after the times of N's parent. Every later commit
keeps its tree, message and metadata. Points refs/heads/<outref> at the result; point the
clone's tip at it to plan on the split history. Check both halves' times against any time rule
of the branch.

Use it only when a reorder needs part of a commit to sit elsewhere, and only when it saves a
commit overall: a split adds one. Moving a whole blocking commit is usually enough.

usage: python -I -X utf8 split_commit.py <clone> <N> <outref> <path> [<path>...]
"""
import os
import random
import subprocess
import sys

clone, N, outref, paths = os.path.abspath(sys.argv[1]), int(sys.argv[2]), sys.argv[3], sys.argv[4:]
IDX = os.path.join(clone, ".git", "split-index")
MAX_OFFSET = 15 * 60


def out(*a, env=None, inp=None):
    r = subprocess.run(["git", "-C", clone, *a], capture_output=True, env=env, input=inp, check=True)
    return r.stdout.decode("utf-8").strip()


def raw_times(rev):
    author, committer = out("show", "-s", "--format=%ad%x00%cd", "--date=raw", rev).split("\x00")
    return author.split(), committer.split()


def earlier_times(src, parent):
    """Gives N's author and committer dates moved back by one offset, both still after the parent's."""
    (at, az), (ct, cz) = raw_times(src)
    (pat, _), (pct, _) = raw_times(parent)
    room = min(int(at) - int(pat), int(ct) - int(pct)) - 1
    if room < 1:
        print(f"WARNING: no time between the parent and {src[:9]}: the first half keeps its times")
        return None
    offset = random.randint(1, min(room, MAX_OFFSET))
    return f"{int(at) - offset} {az}", f"{int(ct) - offset} {cz}"


def recommit(src, tree, parent, dates=None):
    an, ae, ad, cn, ce, cd = out("show", "-s", "--format=%an%x00%ae%x00%ad%x00%cn%x00%ce%x00%cd", "--date=raw", src).split("\x00")
    if dates:
        ad, cd = dates
    raw = subprocess.run(["git", "-C", clone, "cat-file", "commit", src], capture_output=True, check=True).stdout
    msg = raw[raw.index(b"\n\n") + 2:]
    env = dict(os.environ, GIT_AUTHOR_NAME=an, GIT_AUTHOR_EMAIL=ae, GIT_AUTHOR_DATE=ad,
               GIT_COMMITTER_NAME=cn, GIT_COMMITTER_EMAIL=ce, GIT_COMMITTER_DATE=cd)
    return out("commit-tree", tree, "-p", parent, "-F", "-", env=env, inp=msg)


shas = out("rev-list", "--reverse", "base..tip").split()
cur = out("rev-parse", shas[N - 1] + "^")
for i in range(N - 1, len(shas)):
    s = shas[i]
    if i == N - 1:
        env = dict(os.environ, GIT_INDEX_FILE=IDX)
        out("read-tree", cur, env=env)
        for p in paths:
            blob = out("rev-parse", f"{s}:{p}")
            out("update-index", "--cacheinfo", f"100644,{blob},{p}", env=env)
        cur = recommit(s, out("write-tree", env=env), cur, earlier_times(s, cur))
        print("first half", cur, out("show", "-s", "--format=author %ai, committer %ci", cur))
    cur = recommit(s, out("rev-parse", f"{s}^{{tree}}"), cur)
out("update-ref", f"refs/heads/{outref}", cur)
print(outref, cur, "tree equals tip:", out("rev-parse", f"{cur}^{{tree}}") == out("rev-parse", "tip^{tree}"))
