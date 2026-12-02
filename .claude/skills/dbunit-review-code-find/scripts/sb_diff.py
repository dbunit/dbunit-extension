import sys, collections
import xml.etree.ElementTree as ET
# usage: sb_diff.py <head.xml> <base.xml>
head, base = sys.argv[1:3]

def load(p):
    root = ET.parse(p).getroot()
    out = []
    for b in root.iter("BugInstance"):
        t = b.get("type")
        cat = b.get("category")
        pri = int(b.get("priority", "3"))
        rank = int(b.get("rank", "20"))
        cls = None
        meth = None
        field = None
        line = None
        src = None
        for ch in b:
            if ch.tag == "Class" and cls is None:
                cls = ch.get("classname")
            elif ch.tag == "Method" and meth is None:
                meth = ch.get("name")
            elif ch.tag == "Field" and field is None:
                field = ch.get("name")
            elif ch.tag == "SourceLine" and line is None:
                line = ch.get("start")
                src = ch.get("sourcepath")
        out.append(dict(type=t, cat=cat, pri=pri, rank=rank, cls=cls, meth=meth, field=field, line=line, src=src))
    return out

H = load(head)
B = load(base)
print("head bugs", len(H), "base bugs", len(B))

def key(b):
    outer = b["cls"].split("$")[0] if b["cls"] else None
    return (b["type"], outer, b["meth"], b["field"])

base_counts = collections.Counter(key(b) for b in B)
head_counts = collections.Counter(key(b) for b in H)
base_classes = set((b["cls"] or "").split("$")[0] for b in B)

new = []
seen = collections.Counter()
for b in H:
    k = key(b)
    seen[k] += 1
    if seen[k] > base_counts.get(k, 0):
        new.append(b)

print("new keys (not in baseline, count-aware):", len(new))
by_cat = collections.Counter((b["cat"], b["type"]) for b in new)
print("--- new by category/type")
for (c, t), n in sorted(by_cat.items(), key=lambda x: (x[0][0], -x[1])):
    print(f"{n:4d} {c:15s} {t}")

print("--- new with rank <= 12 (scariest) or CORRECTNESS/MT_CORRECTNESS, excluding EI_EXPOSE*, MS_*")
skip = ("EI_EXPOSE", "MS_", "CT_CONSTRUCTOR_THROW", "SIC_INNER", "NP_NULL_ON_SOME_PATH_FROM_RETURN_VALUE_BAD", "SE_")
for b in sorted(new, key=lambda b: (b["rank"], b["cls"] or "")):
    if any(b["type"].startswith(s) for s in skip):
        continue
    if b["rank"] <= 12 or b["cat"] in ("CORRECTNESS", "MT_CORRECTNESS"):
        print(f"rank{b['rank']:2d} p{b['pri']} {b['cat']:14s} {b['type']:45s} {b['cls']}.{b['meth']} {b['field'] or ''} line {b['line']} {b['src']}")
