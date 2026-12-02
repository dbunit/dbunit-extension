"""Undoes a moved commit's changelog wording on a changelog text, for a build_order.py override.

When a commit moves past commits whose changelog it rewords, those commits must get their
original changelog with its wording undone. pairs.tsv lists each edit as
"<text after the edit><TAB><text before the edit>", one per line. Each text after the edit is
replaced only where it occurs exactly once; one that is absent (a later commit rewrote that
sentence) is left alone and reported.

Example from a real reorder: moving "Remove ConnectionPreservingOperationListener" after the
commit that removed its last user needed two such pairs; its third edit was already gone.

usage: python -I -X utf8 changelog_reverse.py <pairs.tsv> < changelog > changelog.reversed
"""
import sys

pairs = []
for line in open(sys.argv[1], encoding="utf-8"):
    line = line.rstrip("\r\n")
    if line and not line.startswith("#"):
        after, before = line.split("\t", 1)
        pairs.append((after, before))
text = sys.stdin.buffer.read().decode("utf-8")
for after, before in pairs:
    count = text.count(after)
    if count > 1:
        sys.exit(f"ambiguous text, found {count} times: {after[:50]}")
    if count == 1:
        text = text.replace(after, before)
        sys.stderr.write(f"undone: {after[:50]}\n")
    else:
        sys.stderr.write(f"absent, left alone: {after[:50]}\n")
sys.stdout.buffer.write(text.encode("utf-8"))
