"""Manual mutation sweep (PIT is not in the offline repository).

usage: python -I mutsweep.py <compiled git archive copy> <report file> --mutants <mutants.py> [mutant id ...] [--tests <surefire -Dtest value>]

mutants.py defines MUTANTS = [(id, path, old snippet, new snippet, "TestClassA,TestClassB"), ...]; see mutants-example.py.

The copy must have been built with
  mvnw -o -q -DskipTests test-compile dependency:build-classpath "-Dmdep.outputFile=cp.txt" "-Dmdep.includeScope=test"
For each mutant: replace one exact snippet in one source file (it must occur exactly once), compile only
that file with javac into a scratch directory, copy its class files over target/classes, run
"mvnw -o -q surefire:test -Dtest=<classes>" (no recompile), read the surefire XML reports, then put
the original class files back. KILLED = a test failed or erred; SURVIVED = every test passed.
"""
import glob
import os
import shutil
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET

M = "src/main/java/org/dbunit/"


def load_mutants(path):
    """Reads MUTANTS from a Python file: a list of (id, path, old, new, test classes) tuples; M is predefined."""
    scope = {"M": M}
    with open(path, encoding="utf-8") as f:
        exec(compile(f.read(), path, "exec"), scope)
    return scope["MUTANTS"]


MUTANTS = []


def run(cmd, cwd):
    return subprocess.run(cmd, cwd=cwd, capture_output=True, text=True, encoding="utf-8", errors="replace")


def surefire_counts(reports_dir):
    tests = failures = errors = 0
    names = []
    for path in glob.glob(os.path.join(reports_dir, "TEST-*.xml")):
        root = ET.parse(path).getroot()
        tests += int(root.get("tests", 0))
        failures += int(root.get("failures", 0))
        errors += int(root.get("errors", 0))
        for case in root.iter("testcase"):
            if case.find("failure") is not None or case.find("error") is not None:
                names.append(case.get("name"))
    return tests, failures, errors, names


def main():
    root, report = sys.argv[1], sys.argv[2]
    args = sys.argv[3:]
    if "--mutants" not in args:
        sys.exit("--mutants <mutants.py> is required")
    at = args.index("--mutants")
    global MUTANTS
    MUTANTS = load_mutants(args[at + 1])
    args = args[:at] + args[at + 2:]
    tests_override = None
    if "--tests" in args:
        at = args.index("--tests")
        tests_override = args[at + 1]
        args = args[:at] + args[at + 2:]
    wanted = set(args)
    java_home = os.environ["JAVA_HOME"]
    javac = os.path.join(java_home, "bin", "javac" + (".exe" if os.name == "nt" else ""))
    with open(os.path.join(root, "cp.txt"), encoding="utf-8") as f:
        deps = f.read().strip()
    classes = os.path.join(root, "target", "classes")
    reports_dir = os.path.join(root, "target", "surefire-reports")
    lines = []
    for mid, rel, old, new, tests in MUTANTS:
        if wanted and mid not in wanted:
            continue
        if tests_override:
            tests = tests_override
        src = os.path.join(root, rel)
        with open(src, "rb") as f:
            text = f.read().decode("utf-8")
        eol = "\r\n" if "\r\n" in text else "\n"
        o = old.replace("\n", eol)
        n = new.replace("\n", eol)
        count = text.count(o)
        if count != 1:
            lines.append(f"{mid} ANCHOR-{count} {rel}")
            print(lines[-1], flush=True)
            continue
        work = tempfile.mkdtemp(prefix="mut-")
        produced = []
        backup = os.path.join(work, "backup")
        try:
            mutated = os.path.join(work, "src", os.path.basename(rel))
            os.makedirs(os.path.dirname(mutated))
            with open(mutated, "wb") as f:
                f.write(text.replace(o, n).encode("utf-8"))
            out = os.path.join(work, "out")
            os.makedirs(out)
            compiled = run([javac, "-nowarn", "-proc:none", "-encoding", "UTF-8", "-d", out,
                            "-cp", classes + os.pathsep + deps, mutated], root)
            if compiled.returncode != 0:
                lines.append(f"{mid} COMPILE-ERROR {rel}: {compiled.stderr.strip()[:300]}")
                print(lines[-1], flush=True)
                continue
            for dirpath, _, files in os.walk(out):
                for name in files:
                    produced.append(os.path.relpath(os.path.join(dirpath, name), out))
            for p in produced:
                target = os.path.join(classes, p)
                if os.path.exists(target):
                    os.makedirs(os.path.dirname(os.path.join(backup, p)), exist_ok=True)
                    shutil.copy2(target, os.path.join(backup, p))
                shutil.copy2(os.path.join(out, p), target)
            shutil.rmtree(reports_dir, ignore_errors=True)
            start = time.time()
            maven = ["cmd", "/c", os.path.join(root, "mvnw.cmd")] if os.name == "nt" else ["sh", "./mvnw"]
            res = run(maven + ["-o", "-q", "surefire:test",
                       "-DargLine=",
                       "-Dtest=" + tests, "-Dsurefire.failIfNoSpecifiedTests=false"], root)
            took = time.time() - start
            t, fl, er, names = surefire_counts(reports_dir)
            if t == 0:
                verdict = "NO-TESTS-RAN"
            elif fl + er > 0:
                verdict = "KILLED"
            else:
                verdict = "SURVIVED"
            lines.append(f"{mid} {verdict} tests={t} failures={fl} errors={er} ({took:.0f}s) {rel} :: "
                         f"{old.strip()[:70]!r} -> {new.strip()[:40]!r} :: killed by {names[:3]}")
            if t == 0:
                lines.append("    maven: " + (res.stdout + res.stderr).strip()[-400:])
            print(lines[-1], flush=True)
        finally:
            for p in produced:
                original = os.path.join(backup, p)
                target = os.path.join(classes, p)
                if os.path.exists(original):
                    shutil.copy2(original, target)
                elif os.path.exists(target):
                    os.remove(target)
            shutil.rmtree(work, ignore_errors=True)
        with open(report, "w", encoding="utf-8") as f:
            f.write("\n".join(lines) + "\n")
    with open(report, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")


if __name__ == "__main__":
    main()
