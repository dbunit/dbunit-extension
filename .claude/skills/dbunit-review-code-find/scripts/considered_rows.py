import re, sys, io
# usage: considered_rows.py <doc.adoc> [keyword regex ...]   -> prints rows (7 cells) whose any cell matches a keyword; with no keyword lists every row (severity|status|rec|title)
path = sys.argv[1]
kws = [re.compile(k, re.I) for k in sys.argv[2:]]
text = open(path, encoding="utf-8", errors="replace").read().replace("\r\n", "\n")
sections = re.split(r"(?m)^(== .*)$", text)
if len(sections) == 1:
    sections = ["", "== all", text]
rows_out = []
for i in range(1, len(sections), 2):
    heading = sections[i].strip()
    body = sections[i + 1]
    m = re.search(r"(?ms)^\|===\n(.*?)^\|===", body)
    if not m:
        continue
    table = m.group(1)
    cells = []
    for line in table.split("\n"):
        if line.startswith("|"):
            cells.append(line[1:])
        elif cells:
            cells[-1] += "\n" + line
    # drop header row: first 7 cells when they look like headers
    start = 0
    if cells and cells[0].strip().lower().startswith("severity"):
        cells = cells[1:]
    rows = [cells[j:j + 7] for j in range(start, len(cells) - 6, 7)]
    for n, r in enumerate(rows, 1):
        rows_out.append((heading, n, [c.strip() for c in r]))

def show(h, n, r):
    title = r[3].split("\n")[0][:150] if len(r) > 3 else ""
    print(f"[{h[:12]} #{n}] sev={r[0][:10]!r} status={r[1][:30]!r} rec={r[2][:6]!r} :: {title}")

count = 0
for h, n, r in rows_out:
    blob = "\n".join(r)
    if not kws or any(k.search(blob) for k in kws):
        show(h, n, r)
        count += 1
print("rows total", len(rows_out), "shown", count)
