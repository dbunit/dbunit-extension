"""Prints blame_deps.py output, one line per commit:
  n sha author Refs | subject | deps <n>:<lines> ... | cx <n> ...
A "*" after a dependency number marks a commit of another author.

usage: python -I -X utf8 deps_view.py <blame-deps.json> [min lines, default 1]
"""
import json
import sys

d = json.load(open(sys.argv[1], encoding="utf-8"))
least = int(sys.argv[2]) if len(sys.argv) > 2 else 1
order = d["order"]
c = d["commits"]
idx = {s: i + 1 for i, s in enumerate(order)}
for s in order:
    v = c[s]
    deps = sorted(((k, n) for k, n in v["deps"].items() if n >= least), key=lambda kv: idx[kv[0]])
    cx = sorted(v["cx"], key=lambda k: idx[k])
    ds = " ".join(f"{idx[k]}{'*' if c[k]['author'] != v['author'] else ''}:{n}" for k, n in deps)
    print(f"{idx[s]:3} {s} {v['author'][:12]:12} R{','.join(v['refs']) or '-'} | {v['subject'][:60]}"
          f" | deps {ds} | cx {' '.join(str(idx[k]) for k in cx)}")
