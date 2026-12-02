import re, sys
# usage: considered_row.py <doc.adoc> <row number 1-based>   -> prints the 7 cells of that row (full)
path, want = sys.argv[1], int(sys.argv[2])
text = open(path, encoding="utf-8", errors="replace").read().replace("\r\n", "\n")
m = re.search(r"(?ms)^\|===\n(.*?)^\|===", text)
cells = []
for line in m.group(1).split("\n"):
    if line.startswith("|"):
        cells.append(line[1:])
    elif cells:
        cells[-1] += "\n" + line
if cells[0].strip().lower().startswith("severity"):
    cells = cells[1:]
row = cells[(want - 1) * 7:(want - 1) * 7 + 7]
names = ["Severity", "Status", "Recommendation", "Title", "Description", "Reasons to Do", "Reasons Not"]
for n, c in zip(names, row):
    print("## " + n)
    print(c.strip())
    print()
