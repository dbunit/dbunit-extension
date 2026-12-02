"""Splits commit N of base..tip by path, in the clone: first a commit with only N's changes to
the given paths, then N's full tree. Both halves keep N's message, author and dates; every
later commit keeps its tree, message and metadata. Points refs/heads/<outref> at the result.

Use it only when a reorder needs part of a commit to sit elsewhere, and only when it saves a
commit overall: a split adds one. Moving a whole blocking commit is usually enough.

usage: python -I -X utf8 split_commit.py <clone> <N> <outref> <path> [<path>...]
"""
import os
import subprocess
import sys

clone, N, outref, paths = os.path.abspath(sys.argv[1]), int(sys.argv[2]), sys.argv[3], sys.argv[4:]
IDX = os.path.join(clone, ".git", "split-index")


def out(*a, env=None, inp=None):
    r = subprocess.run(["git", "-C", clone, *a], capture_output=True, env=env, input=inp, check=True)
    return r.stdout.decode("utf-8").strip()


def recommit(src, tree, parent):
    an, ae, ad, cn, ce, cd = out("show", "-s", "--format=%an%x00%ae%x00%ad%x00%cn%x00%ce%x00%cd", "--date=raw", src).split("\x00")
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
        cur = recommit(s, out("write-tree", env=env), cur)
    cur = recommit(s, out("rev-parse", f"{s}^{{tree}}"), cur)
out("update-ref", f"refs/heads/{outref}", cur)
print(outref, cur, "tree equals tip:", out("rev-parse", f"{cur}^{{tree}}") == out("rev-parse", "tip^{tree}"))
