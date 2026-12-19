"""Checks the changed list of build_order.py on throwaway repositories, after a split.

usage: test_build_order.py <empty work dir>

Prints "every case behaves" and exits 0, or names the failing case and exits 1. It runs
make_clone.sh with Git's bash, which on Windows is not the bash on the PATH.
"""
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
FAILURES = []


def run(args, cwd, env=None):
    return subprocess.run(args, cwd=cwd, env=env, capture_output=True, text=True, encoding="utf-8")


def git(repo, *args, env=None):
    done = run(["git", *args], repo, env)
    if done.returncode:
        sys.exit(f"git {' '.join(args)} failed: {done.stderr}")
    return done.stdout.strip()


def git_bash():
    if os.name != "nt":
        return "bash"
    root = os.path.normpath(os.path.join(run(["git", "--exec-path"], ".").stdout.strip(), "..", "..", ".."))
    for candidate in (os.path.join(root, "bin", "bash.exe"), os.path.join(root, "usr", "bin", "bash.exe")):
        if os.path.exists(candidate):
            return candidate
    sys.exit(f"no bash.exe under {root}")


def script(name, *args, cwd):
    done = run([sys.executable, "-I", "-X", "utf8", os.path.join(HERE, name), *args], cwd)
    if done.returncode:
        sys.exit(f"{name} failed: {done.stderr}")
    return done.stdout


def write(repo, path, content):
    with open(os.path.join(repo, path), "w", encoding="utf-8", newline="\n") as stream:
        stream.write(content)


def commit(repo, message, files, when):
    for path, content in files.items():
        write(repo, path, content)
    env = dict(os.environ, GIT_AUTHOR_NAME="Jeff Jensen", GIT_AUTHOR_EMAIL="jeff@example.org",
               GIT_COMMITTER_NAME="Jeff Jensen", GIT_COMMITTER_EMAIL="jeff@example.org",
               GIT_AUTHOR_DATE=f"{when} -0600", GIT_COMMITTER_DATE=f"{when + 100} -0600")
    git(repo, "add", "-A")
    git(repo, "commit", "-q", "-m", message, env=env)
    return git(repo, "rev-parse", "HEAD")


def branch(work, name, commits):
    """Makes a repository with a base commit and the given commits, and a clone by make_clone.sh."""
    repo = os.path.join(work, name)
    os.makedirs(repo)
    git(repo, "init", "-q")
    git(repo, "config", "core.autocrlf", "false")
    base = commit(repo, "base", {"x.txt": "x0\n", "w.txt": "w0\n"}, 1_700_000_000)
    for i, (message, files) in enumerate(commits, 1):
        commit(repo, message, files, 1_700_000_000 + i * 10_000)
    clone = os.path.join(work, f"{name}-clone")
    done = run([git_bash(), os.path.join(HERE, "make_clone.sh"), repo, clone, base, "HEAD"], work)
    if done.returncode:
        sys.exit(f"make_clone.sh failed: {done.stdout}{done.stderr}")
    return repo, clone


def build(work, clone, outref, order):
    with open(os.path.join(work, f"{outref}-order.txt"), "w", encoding="utf-8", newline="\n") as stream:
        stream.write(order)
    msgdir = os.path.join(work, "msgs")
    os.makedirs(msgdir, exist_ok=True)
    printed = script("build_order.py", clone, f"{outref}-order.txt", msgdir, outref, cwd=work)
    with open(os.path.join(work, f"{outref}-changed.txt"), encoding="utf-8") as stream:
        changed = stream.read().split()
    built = git(clone, "rev-list", "--reverse", f"base..{outref}").split()
    return printed, changed, built


def split_after_group(work):
    """A split half after the first group has a tree the branch never had."""
    _, clone = branch(work, "after", [("one", {"x.txt": "x1\n"}), ("two", {"y.txt": "y2\n"}),
                                       ("three", {"z.txt": "z3\n", "w.txt": "w3\n"})])
    script("split_commit.py", clone, "3", "split", "w.txt", cwd=work)
    git(clone, "update-ref", "refs/heads/tip", "refs/heads/split")
    _, changed, built = build(work, clone, "after-built", "G: 1 2 @by=1\n3\n4\n")
    check("after a group: the split half is listed", changed == [built[1]], f"{changed} vs {built}")


def split_before_group(work):
    """A split half before the first group is reused as it is, and still has a new tree."""
    _, clone = branch(work, "before", [("one", {"x.txt": "x1\n", "w.txt": "w1\n"}),
                                        ("two", {"y.txt": "y2\n"}), ("three", {"z.txt": "z3\n"})])
    script("split_commit.py", clone, "1", "split", "w.txt", cwd=work)
    git(clone, "update-ref", "refs/heads/tip", "refs/heads/split")
    _, changed, built = build(work, clone, "before-built", "1\n2\nG: 3 4 @by=3\n")
    check("before a group: the reused split half is listed", changed == [built[0]], f"{changed} vs {built}")


def clone_without_orig(work):
    """A clone made before make_clone.sh kept the branch compares with the tip, and says so."""
    _, clone = branch(work, "old", [("one", {"x.txt": "x1\n"}), ("two", {"y.txt": "y2\n"})])
    git(clone, "update-ref", "-d", "refs/heads/orig")
    printed, changed, _ = build(work, clone, "old-built", "G: 1 2 @by=1\n")
    check("without orig: nothing listed", changed == [], str(changed))
    check("without orig: a note says so", "NOTE" in printed, printed)


def check(name, condition, detail=""):
    if not condition:
        FAILURES.append(f"{name}: {detail}")


def main():
    work = os.path.abspath(sys.argv[1])
    os.makedirs(work, exist_ok=True)
    if os.listdir(work):
        sys.exit(f"{work} is not empty")
    split_after_group(work)
    split_before_group(work)
    clone_without_orig(work)


main()
if FAILURES:
    print("\n".join(FAILURES))
    sys.exit(1)
print("every case behaves")
