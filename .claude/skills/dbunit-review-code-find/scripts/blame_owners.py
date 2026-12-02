"""Names the commit a change to some lines should fold into, for a finding's "Commit as" row.

usage: python -I blame_owners.py <repo> <tip> <base, usually main> <file> <first line> [last line] [--context N]

Blames the lines at <tip> (plus N context lines on each side, default 0), maps each owning commit to its
position in `git rev-list --reverse <base>..<tip>`, and prints every owner with the latest branch owner last.
An owner that is not in the range is on <base>: a change to only such lines is an ordinary commit, not a fixup.
The latest owner is the target that folds cleanly; the commit that logically caused the defect is the floor.
Only the autosquash dry run proves it, so run that after committing.
"""
import subprocess
import sys


def git(repo, *args):
    return subprocess.run(["git", "-C", repo] + list(args), capture_output=True, text=True,
                          encoding="utf-8", errors="replace", check=True).stdout


def main():
    args = sys.argv[1:]
    context = 0
    if "--context" in args:
        at = args.index("--context")
        context = int(args[at + 1])
        args = args[:at] + args[at + 2:]
    repo, tip, base, path, first = args[:5]
    last = args[5] if len(args) > 5 else first
    lo = max(1, int(first) - context)
    hi = int(last) + context
    order = git(repo, "rev-list", "--reverse", f"{base}..{tip}").split()
    position = {sha: i + 1 for i, sha in enumerate(order)}
    porcelain = git(repo, "blame", "--porcelain", "-L", f"{lo},{hi}", tip, "--", path)
    owners = {}
    for line in porcelain.splitlines():
        parts = line.split(" ")
        if len(parts) >= 3 and len(parts[0]) == 40 and all(c in "0123456789abcdef" for c in parts[0]):
            sha = parts[0]
            owners.setdefault(sha, []).append(int(parts[2]))
    rows = []
    for sha, lines in owners.items():
        subject = git(repo, "log", "-1", "--format=%h %an: %s", sha).strip()
        rows.append((position.get(sha, 0), sha, min(lines), max(lines), subject))
    rows.sort()
    for pos, sha, a, b, subject in rows:
        where = f"branch #{pos}" if pos else "on base"
        print(f"{where:>12}  lines {a}-{b}  {subject}")
    branch = [r for r in rows if r[0]]
    if branch:
        print(f"latest branch owner: {branch[-1][4]}")
    else:
        print("all lines are owned by the base: an ordinary commit")


if __name__ == "__main__":
    main()
