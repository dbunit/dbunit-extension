import re, sys
rep = open(sys.argv[1], encoding="utf-8").read().splitlines()
blocks = []
cur = None
for ln in rep:
    if ln.startswith("## "):
        cur = [ln, []]
        blocks.append(cur)
    elif ln.startswith("   L"):
        cur[1].append([ln.strip(), []])
    elif ln.strip() and cur and cur[1]:
        cur[1][-1][1].append(ln.strip())
shown = 0
for head, errs in blocks:
    keep = []
    for msg, det in errs:
        text = msg + " " + " ".join(det)
        if "cannot find symbol" in msg and re.search(r"symbol:\s+variable ", text):
            continue
        keep.append((msg, det))
    if keep:
        shown += 1
        print(head)
        for msg, det in keep[:6]:
            print("   ", msg, "|", " ; ".join(det))
print("blocks with non-variable errors:", shown, "of", len(blocks))
