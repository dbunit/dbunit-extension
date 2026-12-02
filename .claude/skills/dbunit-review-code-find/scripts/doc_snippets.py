import os, re, subprocess, sys, shutil, collections
# usage: doc_snippets.py <site_asciidoc_dir> <classes_dir> <cp_file> <workdir> <report>
site, classes, cpfile, work, report = sys.argv[1:6]
javac = os.path.join(os.environ["JAVA_HOME"], "bin", "javac" + (".exe" if os.name == "nt" else ""))
cp = open(cpfile, encoding="utf-8").read().strip()

# imports: every dbunit package that has classes, plus the usual test libraries
pkgs = set()
for root, _, files in os.walk(os.path.join(classes, "org", "dbunit")):
    if any(f.endswith(".class") for f in files):
        rel = os.path.relpath(root, classes).replace(os.sep, ".")
        pkgs.add(rel)
imports = ["import " + p + ".*;" for p in sorted(pkgs)]
imports += ["import java.sql.*;", "import java.util.*;", "import java.io.*;", "import java.math.*;", "import java.net.*;",
            "import java.nio.file.*;", "import javax.sql.*;", "import java.util.function.*;",
            "import org.junit.jupiter.api.*;", "import org.junit.jupiter.api.extension.*;",
            "import org.junit.jupiter.params.*;", "import org.junit.jupiter.params.provider.*;",
            "import static org.assertj.core.api.Assertions.*;",
            "import org.springframework.test.context.*;", "import org.springframework.test.context.junit.jupiter.*;",
            "import org.springframework.transaction.annotation.*;", "import org.springframework.context.annotation.*;",
            "import org.springframework.jdbc.datasource.*;", "import org.springframework.test.annotation.*;",
            "import org.springframework.beans.factory.annotation.*;"]
header = "\n".join(imports) + "\n"

blocks = []
for dirpath, _, files in os.walk(site):
    for f in sorted(files):
        if not f.endswith(".adoc"):
            continue
        path = os.path.join(dirpath, f)
        lines = open(path, encoding="utf-8", errors="replace").read().splitlines()
        i = 0
        while i < len(lines):
            if re.match(r"^\[source,\s*java\]\s*$", lines[i]):
                j = i + 1
                if j < len(lines) and lines[j].strip() == "----":
                    k = j + 1
                    body = []
                    while k < len(lines) and lines[k].strip() != "----":
                        body.append(lines[k])
                        k += 1
                    blocks.append((os.path.relpath(path, site).replace(os.sep, "/"), j + 2, "\n".join(body)))
                    i = k
            i += 1

shutil.rmtree(work, ignore_errors=True)
os.makedirs(os.path.join(work, "src"))
os.makedirs(os.path.join(work, "out"))

def clean(text):
    out = []
    for ln in text.splitlines():
        if re.match(r"^\s*(\.\.\.|…)\s*$", ln):
            continue
        ln = re.sub(r"\{\s*(\.\.\.|…)\s*\}", "{ }", ln)
        ln = re.sub(r"=\s*(\.\.\.|…)\s*;", "= null;", ln)
        out.append(ln)
    return "\n".join(out)

def has_top_level_type(text):
    depth = 0
    for ln in text.splitlines():
        code = re.sub(r"//.*$", "", ln)
        if depth == 0 and re.match(r"^\s*(@\w+(\([^)]*\))?\s*)*(public\s+|abstract\s+|final\s+|static\s+)*(class|interface|enum|@interface)\s+\w+", code):
            return True
        depth += code.count("{") - code.count("}")
    return False

index = []
for n, (page, line, text) in enumerate(blocks):
    text = clean(text)
    variants = {}
    variants["A"] = header + f"public class SnA{n} {{ void m() throws Exception {{\n{text}\n}} }}\n"
    variants["B"] = header + f"public class SnB{n} {{\n{text}\n}}\n"
    if has_top_level_type(text):
        unit = re.sub(r"(?m)^(\s*)public\s+(?=(abstract\s+|final\s+|static\s+)*(class|interface|enum|@interface))", r"\1", text)
        variants["C"] = header + unit + "\n"
    for v, src in variants.items():
        name = f"Sn{v}{n}.java" if v != "C" else f"SnC{n}.java"
        with open(os.path.join(work, "src", name), "w", encoding="utf-8") as fh:
            fh.write(src)
    index.append((n, page, line, sorted(variants)))

files = [os.path.join(work, "src", f) for f in sorted(os.listdir(os.path.join(work, "src")))]
argfile = os.path.join(work, "args.txt")
with open(argfile, "w", encoding="utf-8") as fh:
    fh.write("-proc:none\n-Xlint:none\n-Xmaxerrs\n100000\n-XDshould-stop.ifError=FLOW\n-encoding\nUTF-8\n-d\n" + os.path.join(work, "out").replace("\\", "/") + "\n")
    fh.write("-cp\n\"" + (classes + os.pathsep + cp).replace("\\", "/") + "\"\n")
    for f in files:
        fh.write("\"" + f.replace("\\", "/") + "\"\n")
res = subprocess.run([javac, "@" + argfile], capture_output=True)
log = res.stdout.decode("utf-8", "replace") + res.stderr.decode("utf-8", "replace")
open(os.path.join(work, "javac.log"), "w", encoding="utf-8").write(log)

# group errors per file
errs = collections.defaultdict(list)
cur = None
lines = log.splitlines()
i = 0
hdr = len(header.splitlines())
while i < len(lines):
    m = re.match(r"^(.*[\\/])?(Sn[ABC]\d+)\.java:(\d+): error: (.*)$", lines[i])
    if m:
        cur = [m.group(2), int(m.group(3)), m.group(4), []]
        errs[m.group(2)].append(cur)
        i += 1
        # collect up to 6 detail lines
        while i < len(lines) and not re.match(r"^(.*[\\/])?Sn[ABC]\d+\.java:\d+: ", lines[i]) and len(cur[3]) < 6:
            if lines[i].strip():
                cur[3].append(lines[i].rstrip())
            i += 1
        continue
    i += 1

out = []
for n, page, line, vs in index:
    best = None
    for v in vs:
        name = f"Sn{v}{n}"
        e = errs.get(name, [])
        syntax = [x for x in e if re.search(r"expected|illegal start|not a statement|reached end of file|class, interface, enum, or record expected|invalid method declaration", x[2])]
        score = len(e) + 5 * len(syntax)
        if best is None or score < best[0]:
            best = (score, v, name, e)
    score, v, name, e = best
    sem = [x for x in e if x[2].startswith(("cannot find symbol", "incompatible types", "no suitable", "cannot be applied", "package ", "method ", "constructor ", "cannot be dereferenced", "non-static", "does not override", "is not abstract", "reference to", "incomparable", "bad operand", "unreported"))]
    out.append(f"## {page}:{line} (variant {v}, errors {len(e)}, semantic {len(sem)})")
    for x in e[:12]:
        out.append(f"   L{x[1] - hdr - (1 if v in 'AB' else 0)}: {x[2]}")
        for d in x[3]:
            if d.strip().startswith(("symbol", "location", "required", "found", "reason")):
                out.append("        " + d.strip())
open(report, "w", encoding="utf-8").write("\n".join(out) + "\n")
print("blocks", len(blocks), "files", len(files), "javac exit", res.returncode)
