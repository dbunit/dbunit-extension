"""Checks split_commit.py on a throwaway repository.

usage: test_split_commit.py <empty work dir>

Prints "every case behaves" and exits 0, or names the failing case and exits 1.
"""
import os
import subprocess
import sys

SCRIPT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "split_commit.py")
FAILURES = []


def run(args, cwd, env=None):
    return subprocess.run(args, cwd=cwd, env=env, capture_output=True, text=True, encoding="utf-8")


def git(repo, *args, env=None):
    done = run(["git", *args], repo, env)
    if done.returncode:
        sys.exit(f"git {' '.join(args)} failed: {done.stderr}")
    return done.stdout.strip()


def write(repo, path, content):
    with open(os.path.join(repo, path), "w", encoding="utf-8", newline="\n") as stream:
        stream.write(content)


def commit(repo, message, author_time, committer_time):
    env = dict(os.environ, GIT_AUTHOR_NAME="Jeff Jensen", GIT_AUTHOR_EMAIL="jeff@example.org",
               GIT_COMMITTER_NAME="Jeff Jensen", GIT_COMMITTER_EMAIL="jeff@example.org",
               GIT_AUTHOR_DATE=f"{author_time} -0600", GIT_COMMITTER_DATE=f"{committer_time} -0600")
    git(repo, "add", "-A")
    git(repo, "commit", "-q", "-m", message, env=env)
    return git(repo, "rev-parse", "HEAD")


def times(repo, rev):
    author, committer = git(repo, "show", "-s", "--format=%at %ct", rev).split()
    return int(author), int(committer)


def check(name, condition, detail=""):
    if not condition:
        FAILURES.append(f"{name}: {detail}")


def no_room_case(repo, parent):
    """A commit with its parent's times leaves no time between them: the first half keeps them."""
    git(repo, "checkout", "-q", "--detach", parent)
    write(repo, "a.txt", "a4\n")
    write(repo, "b.txt", "b4\n")
    same = commit(repo, "same times", *times(repo, parent))
    git(repo, "update-ref", "refs/heads/tip", same)
    done = run([sys.executable, "-I", "-X", "utf8", SCRIPT, repo, "4", "split-same", "b.txt"], repo)
    if done.returncode:
        sys.exit(f"split_commit.py failed: {done.stderr}")
    half = git(repo, "rev-list", "--reverse", "base..split-same").split()[3]
    check("without room the first half keeps the commit's times", times(repo, half) == times(repo, same),
          f"{times(repo, half)} != {times(repo, same)}")
    check("without room the script warns", "WARNING" in done.stdout, done.stdout)
    git(repo, "update-ref", "refs/heads/tip", parent)


def main():
    repo = os.path.abspath(sys.argv[1])
    os.makedirs(repo, exist_ok=True)
    if os.listdir(repo):
        sys.exit(f"{repo} is not empty")
    git(repo, "init", "-q")
    git(repo, "config", "core.autocrlf", "false")
    write(repo, "a.txt", "a0\n")
    write(repo, "b.txt", "b0\n")
    base = commit(repo, "base", 1_700_000_000, 1_700_000_100)
    write(repo, "a.txt", "a1\n")
    first = commit(repo, "one", 1_700_010_000, 1_700_010_500)
    write(repo, "a.txt", "a2\n")
    write(repo, "b.txt", "b2\n")
    second = commit(repo, "two", 1_700_020_000, 1_700_020_500)
    write(repo, "a.txt", "a3\n")
    third = commit(repo, "three", 1_700_030_000, 1_700_030_500)
    git(repo, "update-ref", "refs/heads/base", base)
    git(repo, "update-ref", "refs/heads/tip", third)
    no_room_case(repo, third)

    done = run([sys.executable, "-I", "-X", "utf8", SCRIPT, repo, "2", "split", "b.txt"], repo)
    if done.returncode:
        sys.exit(f"split_commit.py failed: {done.stderr}")
    shas = git(repo, "rev-list", "--reverse", "base..split").split()
    check("four commits", len(shas) == 4, str(len(shas)))
    if len(shas) != 4:
        return
    half, rest, later = shas[1], shas[2], shas[3]

    check("first half holds only the given path",
          git(repo, "show", f"{half}:b.txt") == "b2" and git(repo, "show", f"{half}:a.txt") == "a1")
    check("second half has the commit's tree",
          git(repo, "rev-parse", f"{rest}^{{tree}}") == git(repo, "rev-parse", f"{second}^{{tree}}"))
    check("the tip's tree stays",
          git(repo, "rev-parse", f"{later}^{{tree}}") == git(repo, "rev-parse", f"{third}^{{tree}}"))
    check("both halves keep the message", git(repo, "log", "-1", "--format=%s", half) == "two"
          and git(repo, "log", "-1", "--format=%s", rest) == "two")

    parent_times, own_times = times(repo, first), times(repo, second)
    half_times, rest_times = times(repo, half), times(repo, rest)
    check("second half keeps the commit's times", rest_times == own_times, f"{rest_times} != {own_times}")
    check("first half's times differ from the second half's",
          half_times[0] != rest_times[0] and half_times[1] != rest_times[1], f"{half_times} vs {rest_times}")
    check("first half's author time lies between its parent's and the commit's",
          parent_times[0] < half_times[0] < own_times[0], f"{parent_times[0]} < {half_times[0]} < {own_times[0]}")
    check("first half's committer time lies between its parent's and the commit's",
          parent_times[1] < half_times[1] < own_times[1], f"{parent_times[1]} < {half_times[1]} < {own_times[1]}")
    check("first half's committer time is not before its author time",
          half_times[1] >= half_times[0], f"{half_times}")
    check("a later commit keeps its times", times(repo, later) == times(repo, third))


main()
if FAILURES:
    print("\n".join(FAILURES))
    sys.exit(1)
print("every case behaves")
