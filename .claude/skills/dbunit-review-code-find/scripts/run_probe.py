"""Runs a single-file Java probe against a compiled snapshot (see snapshot.sh).

usage: python -I run_probe.py --build <snapshot dir> --probe <Probe.java> [--classes <dir or jar>] [--extra <dir>]
                               [--java-home <JDK>] [--release <N>] [-- probe arguments...]

The probe runs from its own folder, which is first on the class path, so datasets next to it load by
relative name. --classes replaces <snapshot>/target/classes, for example with a released jar for a
baseline run. --extra goes first on the class path, for example a class directory compiled from a
mutated source. --java-home defaults to JAVA_HOME. Logging goes through logback-probe.xml when the probe
folder holds one (WARN and above, one line each).

--release N compiles the probe with javac --release N (from JAVA_HOME) into a temporary folder and runs the
compiled class with the --java-home JDK, as a JDK 8 cannot launch a .java file. With --release 8 the logback
jars are left off the class path, as logback 1.6 needs Java 11.
"""
import argparse
import os
import shutil
import subprocess
import sys
import tempfile


def main():
    argv = sys.argv[1:]
    probe_args = []
    if "--" in argv:
        at = argv.index("--")
        probe_args = argv[at + 1:]
        argv = argv[:at]
    parser = argparse.ArgumentParser(description="Run a single-file Java probe against a compiled snapshot.")
    parser.add_argument("--build", required=True, help="snapshot dir with target/classes and cp.txt")
    parser.add_argument("--probe", required=True, help="path of the probe .java file")
    parser.add_argument("--classes", default="", help="replaces <build>/target/classes")
    parser.add_argument("--extra", default="", help="put first on the class path")
    parser.add_argument("--java-home", default=os.environ.get("JAVA_HOME", ""))
    parser.add_argument("--release", default="", help="compile with javac --release N first")
    args = parser.parse_args(argv)

    probe = os.path.abspath(args.probe)
    probe_dir = os.path.dirname(probe)
    classes = args.classes or os.path.join(args.build, "target", "classes")
    with open(os.path.join(args.build, "cp.txt"), encoding="utf-8") as f:
        deps = f.read().strip()
    parts = [probe_dir, classes, os.path.join(args.build, "target", "test-classes"), deps]
    if args.extra:
        parts.insert(0, args.extra)
    class_path = os.pathsep.join(parts)
    suffix = ".exe" if os.name == "nt" else ""

    java_name = "java" + suffix
    java = os.path.join(args.java_home, "bin", java_name) if args.java_home else java_name
    command = [java]
    logback = os.path.join(probe_dir, "logback-probe.xml")
    if os.path.exists(logback) and args.release != "8":
        command.append("-Dlogback.configurationFile=" + logback)
    if not args.release:
        command += ["-cp", class_path, probe] + probe_args
        return subprocess.call(command, cwd=probe_dir)

    if args.release == "8":
        entries = [e for e in class_path.split(os.pathsep) if "logback" not in os.path.basename(e)]
        class_path = os.pathsep.join(entries)
    javac_home = os.environ.get("JAVA_HOME", "")
    javac = os.path.join(javac_home, "bin", "javac" + suffix) if javac_home else "javac" + suffix
    out = tempfile.mkdtemp(prefix="probe-")
    try:
        compiled = subprocess.call([javac, "--release", args.release, "-proc:none", "-Xlint:-options", "-encoding", "UTF-8",
                                    "-d", out, "-cp", class_path, probe], cwd=probe_dir)
        if compiled != 0:
            return compiled
        main_class = os.path.splitext(os.path.basename(probe))[0]
        command += ["-cp", out + os.pathsep + class_path, main_class] + probe_args
        return subprocess.call(command, cwd=probe_dir)
    finally:
        shutil.rmtree(out, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
