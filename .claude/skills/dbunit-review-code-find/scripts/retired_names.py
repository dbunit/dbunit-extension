import subprocess, re, sys, os
# usage: retired_names.py <repo> <base> <snapshot_dir> <out_file>
repo, base, snap, out = sys.argv[1:5]

raw = subprocess.run(
    ["git", "-C", repo, "log", "-p", "-M", "-U0", "--no-color", "--format=COMMIT %h %s", base + "..HEAD", "--", "src/main"],
    capture_output=True).stdout.decode("utf-8", "replace")

type_decl = re.compile(r"^-\s*(?:@\w+(?:\([^)]*\))?\s+)*(?:public|protected|private|abstract|static|final|sealed|\s)*\s*(?:class|interface|enum|@interface|record)\s+(\w+)")
method_decl = re.compile(r"^-\s*(?:@\w+(?:\([^)]*\))?\s+)*(?:public|protected|private|static|final|abstract|synchronized|default|\s)+[\w<>\[\],.? ]+\s+(\w+)\s*\(")
const_decl = re.compile(r"^-\s*(?:public|protected|private)\s+static\s+final\s+[\w<>\[\],.? ]+\s+(\w+)\s*=")
attr_decl = re.compile(r"^-\s+[\w<>\[\].]+\s+(\w+)\(\)\s*(?:default\s+[^;]+)?;")

names = {}
commit = None
for line in raw.splitlines():
    if line.startswith("COMMIT "):
        commit = line[7:]
        continue
    if not line.startswith("-") or line.startswith("---"):
        continue
    for rx in (type_decl, method_decl, const_decl, attr_decl):
        m = rx.match(line)
        if m:
            n = m.group(1)
            if len(n) >= 6 and n not in ("equals", "hashCode", "toString"):
                names.setdefault(n, commit)
            break

# whole HEAD text of src/main (code, javadoc, comments) to test "still present"
blob_parts = []
for root, _, files in os.walk(os.path.join(snap, "src", "main")):
    for f in files:
        if f.endswith((".java", ".xml", ".properties")):
            with open(os.path.join(root, f), encoding="utf-8", errors="replace") as fh:
                blob_parts.append(fh.read())
blob = "\n".join(blob_parts)

retired = []
for n, c in sorted(names.items()):
    if not re.search(r"\b" + re.escape(n) + r"\b", blob):
        retired.append((n, c))

with open(out, "w", encoding="utf-8") as fh:
    fh.write("# identifiers declared on a REMOVED line somewhere in the range (git log -p, -M) that no longer occur anywhere in src/main at the snapshot\n")
    fh.write("# name<TAB>first commit that removed a declaration of it\n")
    for n, c in retired:
        fh.write(f"{n}\t{c}\n")
print("declared-on-removed-line names:", len(names), "retired (absent from src/main now):", len(retired))
