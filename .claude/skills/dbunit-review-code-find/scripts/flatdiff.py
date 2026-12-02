import subprocess, sys, re
# usage: flatdiff.py <repo> <from> <to> <outprefix> <pathspec...>
repo, a, b, out = sys.argv[1:5]
paths = sys.argv[5:]
raw = subprocess.run(["git", "-C", repo, "diff", "-U0", "-M40%", a, b, "--"] + paths,
                     capture_output=True).stdout.decode("utf-8", "replace")
added, removed = [], []
path = None
newl = oldl = 0
for line in raw.splitlines():
    if line.startswith("+++ "):
        path = line[6:] if line.startswith("+++ b/") else None
        continue
    if line.startswith("--- "):
        continue
    m = re.match(r"@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@", line)
    if m:
        oldl = int(m.group(1)); newl = int(m.group(2)); continue
    if path is None:
        continue
    if line.startswith("+"):
        added.append(f"{path}:{newl}:{line[1:].rstrip(chr(13))}"); newl += 1
    elif line.startswith("-"):
        removed.append(f"{path}:{oldl}:{line[1:].rstrip(chr(13))}"); oldl += 1
with open(out + "-added.txt", "w", encoding="utf-8") as f:
    f.write("\n".join(added) + "\n")
with open(out + "-removed.txt", "w", encoding="utf-8") as f:
    f.write("\n".join(removed) + "\n")
print(out, len(added), len(removed))
