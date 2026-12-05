import subprocess, sys, zipfile, os, re, collections
# usage: api_compat.py <old.jar> <new_classes_dir> <out.txt>
old_jar, new_dir, out = sys.argv[1:4]
javap = os.path.join(os.environ["JAVA_HOME"], "bin", "javap" + (".exe" if os.name == "nt" else ""))

with zipfile.ZipFile(old_jar) as z:
    old_classes = sorted(n[:-6].replace("/", ".") for n in z.namelist()
                         if n.endswith(".class") and n.startswith("org/dbunit/") and "module-info" not in n)

def run_javap(cp, classes):
    result = {}
    batch = 60
    for i in range(0, len(classes), batch):
        part = classes[i:i + batch]
        raw = subprocess.run([javap, "-protected", "-cp", cp] + part, capture_output=True).stdout.decode("utf-8", "replace")
        current = None
        for line in raw.splitlines():
            line = line.rstrip("\r")
            if line.startswith("Compiled from"):
                continue
            m = re.match(r"^(public |protected |abstract |final |static |sealed |non-sealed )*(class|interface|enum|@interface|record) (\S+)", line)
            if line and not line.startswith(" ") and not line.startswith("}") and m:
                current = m.group(3).split("<")[0]
                result[current] = {"header": line.strip(), "members": set()}
                continue
            if current and line.startswith("  "):
                result[current]["members"].add(line.strip())
    return result

old = run_javap(old_jar, old_classes)
new = run_javap(new_dir, old_classes)

lines = []
removed_classes = [c for c in old_classes if c not in new]
lines.append("## classes of the old jar missing at HEAD (or non-public/non-protected now): %d" % len(removed_classes))
for c in removed_classes:
    lines.append("  " + c)

changed_headers = []
member_removed = collections.OrderedDict()
member_added_abstract = collections.OrderedDict()
for c in old_classes:
    if c not in new or c not in old:
        continue
    o, n = old[c], new[c]
    if o["header"] != n["header"]:
        changed_headers.append((c, o["header"], n["header"]))
    gone = sorted(o["members"] - n["members"])
    if gone:
        member_removed[c] = gone
    is_iface = " interface " in (" " + n["header"] + " ")
    is_abstract = "abstract class" in n["header"]
    added = sorted(n["members"] - o["members"])
    if is_iface or is_abstract:
        abstract_added = [m for m in added if (is_iface and " default " not in m and " static " not in m and "(" in m and not m.startswith("public static"))
                          or (is_abstract and m.startswith(("public abstract", "protected abstract")))]
        if abstract_added:
            member_added_abstract[c] = abstract_added

lines.append("")
lines.append("## changed class headers (modifiers, extends, implements): %d" % len(changed_headers))
for c, a, b in changed_headers:
    lines.append("  " + c)
    lines.append("     old: " + a)
    lines.append("     new: " + b)

lines.append("")
lines.append("## classes whose old-jar public/protected members changed or vanished: %d" % len(member_removed))
for c, gone in member_removed.items():
    lines.append("  " + c)
    for g in gone:
        lines.append("     - " + g)

lines.append("")
lines.append("## new abstract members of interfaces / abstract classes (breaks implementors): %d" % len(member_added_abstract))
for c, added in member_added_abstract.items():
    lines.append("  " + c)
    for a in added:
        lines.append("     + " + a)

with open(out, "w", encoding="utf-8") as fh:
    fh.write("\n".join(lines) + "\n")
print("old classes", len(old_classes), "removed", len(removed_classes), "headers changed", len(changed_headers),
      "classes with removed/changed members", len(member_removed), "new abstract", len(member_added_abstract))
