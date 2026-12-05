"""Compares the commit metadata of two histories, for verify_rewrite.sh.

Input files hold "git log --format='%B%x00%an <%ae> %ad%x01' --date=raw" output. It lists the
commits whose message is unchanged but whose author or author date changed, and any leftover
tmp, replay, fixup!, amend! or squash! commit in the new history.

usage: python -I -X utf8 compare_meta.py <old-meta> <new-meta>
"""
import sys


def read(path):
    out = {}
    for rec in open(path, encoding="utf-8").read().split("\x01"):
        if "\x00" in rec:
            msg, meta = rec.split("\x00", 1)
            out[msg.strip()] = meta.strip()
    return out


old, new = read(sys.argv[1]), read(sys.argv[2])
changed = [m.splitlines()[0] for m in new if m in old and new[m] != old[m]]
print(f"unchanged messages whose author or author date changed: {len(changed)}")
for s in changed:
    print("  " + s)
leftover = [m.splitlines()[0] for m in new if m.startswith(("tmp", "replay ", "fixup! ", "amend! ", "squash! "))]
print(f"leftover tmp, replay or fixup commits: {len(leftover)}")
for s in leftover:
    print("  " + s)
sys.exit(1 if changed or leftover else 0)
