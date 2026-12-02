"""Word-level three-way merge of a changelog, for build_order.py.

A changelog action is one long line that several commits rewrite, so a line merge conflicts
where a word merge does not. It first runs git merge-file on word tokens. If that conflicts, it
replays each base-to-theirs hunk on ours as a unique text replacement; hunks fewer than 40
tokens apart are joined, because finer placement swapped words in long one-line actions.

usage: python -I -X utf8 word_merge.py <base> <ours> <theirs> > <merged>
Exit code 1 when a hunk cannot be placed.
"""
import difflib
import os
import re
import subprocess
import sys
import tempfile

TOKEN = re.compile(r"\n|[^\S\n]+|[^\s]+")


def toks(path):
    return TOKEN.findall(open(path, "rb").read().decode("utf-8"))


base, ours, theirs = sys.argv[1:4]
d = tempfile.mkdtemp()
paths = []
for name, p in (("o", ours), ("b", base), ("t", theirs)):
    q = os.path.join(d, name)
    with open(q, "w", encoding="utf-8", newline="\n") as fh:
        fh.write("".join(t.replace("\n", "\\N") + "\n" for t in toks(p)))
    paths.append(q)
r = subprocess.run(["git", "merge-file", "-p", *paths], capture_output=True)
if r.returncode == 0:
    merged = "".join(l.replace("\\N", "\n") for l in r.stdout.decode("utf-8").split("\n"))
    sys.stdout.buffer.write(merged.encode("utf-8"))
    sys.exit(0)

tb, tt = toks(base), toks(theirs)
text = open(ours, "rb").read().decode("utf-8")
raw = [o for o in difflib.SequenceMatcher(None, tb, tt, autojunk=False).get_opcodes() if o[0] != "equal"]
ops = []
for o in raw:
    if ops and o[1] - ops[-1][2] < 40:
        p = ops[-1]
        ops[-1] = ("replace", p[1], o[2], p[3], o[4])
    else:
        ops.append(o)
for tag, i1, i2, j1, j2 in reversed(ops):
    placed = False
    for ctx in [0] + list(range(2, 40, 2)):
        if ctx == 0 and i2 - i1 < 9:
            continue
        for lc, rc in ((ctx, ctx), (ctx, 0), (0, ctx)):
            old = "".join(tb[max(0, i1 - lc):i1] + tb[i1:i2] + tb[i2:i2 + rc])
            if old.strip() and text.count(old) == 1:
                text = text.replace(old, "".join(tb[max(0, i1 - lc):i1] + tt[j1:j2] + tb[i2:i2 + rc]))
                placed = True
                break
        if placed:
            break
    if not placed:
        sys.stderr.write(f"cannot place hunk {tag} {i1}-{i2}\n")
        sys.exit(1)
sys.stderr.write(f"fallback replay of {len(ops)} hunks\n")
sys.stdout.buffer.write(text.encode("utf-8"))
