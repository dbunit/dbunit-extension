"""Checks accuracy_ledger.py on a throwaway repository.

usage: test_accuracy_ledger.py <empty work dir>

Prints "every case behaves" and exits 0, or names the failing case and exits 1.
"""
import os
import subprocess
import sys

SCRIPT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "accuracy_ledger.py")
CHANGES = "src/changes/changes.xml"


def run(args, cwd, env=None):
    return subprocess.run(args, cwd=cwd, env=env, capture_output=True, text=True, encoding="utf-8")


def git(repo, *args, env=None):
    done = run(["git", *args], repo, env)
    if done.returncode:
        sys.exit(f"git {' '.join(args)} failed: {done.stderr}")
    return done.stdout.strip()


def write(repo, path, content):
    full = os.path.join(repo, path)
    os.makedirs(os.path.dirname(full) or repo, exist_ok=True)
    with open(full, "w", encoding="utf-8", newline="\n") as stream:
        stream.write(content)


def changes(*texts):
    body = "".join(f'<action issue="{issue}" type="fix">\n{words}\n</action>\n' for issue, words in texts)
    return f"<document>\n<release>\n{body}</release>\n</document>\n"


def commit(repo, message, **files):
    for path, content in files.items():
        write(repo, CHANGES if path == "changes" else path, content)
    git(repo, "add", "-A")
    git(repo, "commit", "-q", "-m", message)


def ledger_run(repo, ledger, command, base, *names):
    return run([sys.executable, "-I", "-X", "utf8", SCRIPT, command, repo, base, "HEAD", ledger, *names], repo)


def expect(case, condition, detail):
    if not condition:
        sys.exit(f"FAILED: {case}\n{detail}")


def main(work):
    repo = os.path.join(work, "repo")
    ledger = os.path.join(work, "checked.tsv")
    os.makedirs(repo)
    git(repo, "init", "-q")
    for key, value in (("user.name", "T"), ("user.email", "t@example.invalid"),
                       ("core.autocrlf", "false"), ("commit.gpgsign", "false")):
        git(repo, "config", key, value)
    commit(repo, "build: Base", changes=changes(("1", "Old.")))
    base = git(repo, "rev-parse", "HEAD")
    commit(repo, "fix: Add one\n\nRefs: 2", changes=changes(("1", "Old."), ("2", "One.")), **{"a.txt": "a\n"})
    commit(repo, "docs: Add two", **{"b.txt": "b\n"})

    first = ledger_run(repo, ledger, "status", base)
    expect("a new range is unchecked", first.returncode == 1 and "4 items, 4 unchecked" in first.stdout, first.stdout)
    expect("an action of the base is not listed", "Old." not in first.stdout, first.stdout)
    expect("an action names its owning commit",
           git(repo, "rev-parse", "HEAD~1")[:9] in first.stdout.split("a1\t")[1], first.stdout)

    ledger_run(repo, ledger, "record", base, "all")
    done = ledger_run(repo, ledger, "status", base)
    expect("recorded items are checked", done.returncode == 0, done.stdout)

    git(repo, "commit", "-q", "--amend", "--no-edit", "--date=2020-01-01T00:00:00")
    rebased = ledger_run(repo, ledger, "status", base)
    expect("a record survives a new SHA", rebased.returncode == 0, rebased.stdout)

    git(repo, "commit", "-q", "--amend", "-m", "docs: Add the second")
    reworded = ledger_run(repo, ledger, "status", base)
    expect("a reworded message is unchecked", "4 items, 1 unchecked" in reworded.stdout, reworded.stdout)

    ledger_run(repo, ledger, "record", base, "c2")
    commit(repo, "fixup! fix: Add one", **{"a.txt": "changed\n"})
    leftover = ledger_run(repo, ledger, "status", base)
    expect("a leftover fixup fails the status", "1 leftover commits" in leftover.stdout, leftover.stdout)
    refused = ledger_run(repo, ledger, "record", base, "c1")
    expect("a range with a leftover fixup cannot be recorded", refused.returncode != 0, refused.stdout)

    env = dict(os.environ, GIT_SEQUENCE_EDITOR="true")
    git(repo, "rebase", "-q", "--autosquash", base, env=env)
    squashed = ledger_run(repo, ledger, "status", base)
    expect("a changed patch is unchecked", "c1\tUNCHECKED" in squashed.stdout, squashed.stdout)
    expect("an untouched commit stays checked", "c2\tchecked" in squashed.stdout, squashed.stdout)
    expect("an action of an unchecked commit's issue is unchecked", "a1\tUNCHECKED" in squashed.stdout,
           squashed.stdout)

    commit(repo, "docs: Reword", changes=changes(("1", "Older."), ("2", "One.")))
    old = ledger_run(repo, ledger, "status", base)
    expect("a reworded action of the base is reported", "REMOVED OR REWORDED" in old.stdout, old.stdout)
    releases(work)
    print("every case behaves")


def release_changes(snapshot_description, *snapshot_actions):
    body = "".join(f'<action issue="{issue}" type="fix">{words}</action>\n' for issue, words in snapshot_actions)
    return (f'<document>\n<release version="2.0-SNAPSHOT" date="TBD" description="{snapshot_description}">\n'
            f'{body}</release>\n<release version="1.0" date="Jan 1, 2020" description="Old">\n'
            '<action issue="1" type="fix">Old.</action>\n</release>\n</document>\n')


def releases(work):
    repo = os.path.join(work, "releases")
    ledger = os.path.join(work, "releases.tsv")
    os.makedirs(repo)
    git(repo, "init", "-q")
    for key, value in (("user.name", "T"), ("user.email", "t@example.invalid"),
                       ("core.autocrlf", "false"), ("commit.gpgsign", "false")):
        git(repo, "config", key, value)
    commit(repo, "build: Base", changes=release_changes("Fixes to A", ("10", "A.")))
    base = git(repo, "rev-parse", "HEAD")
    commit(repo, "fix: B\n\nRefs: 11", changes=release_changes("Fixes to A", ("10", "A."), ("11", "B.")))

    first = ledger_run(repo, ledger, "status", base)
    expect("a release whose actions the range changes is an unchecked item",
           "d1\tUNCHECKED" in first.stdout and 'version="2.0-SNAPSHOT"' in first.stdout
           and "Fixes to A" in first.stdout, first.stdout)
    expect("a release the range does not change is not listed", 'version="1.0"' not in first.stdout, first.stdout)

    ledger_run(repo, ledger, "record", base, "c1", "a1", "d1")
    done = ledger_run(repo, ledger, "status", base)
    expect("a recorded release is checked", done.returncode == 0 and "d1\tchecked" in done.stdout, done.stdout)

    commit(repo, "fix: C\n\nRefs: 12", changes=release_changes("Fixes to A", ("10", "A."), ("11", "B."), ("12", "C.")))
    added = ledger_run(repo, ledger, "status", base)
    expect("a recorded release is unchecked again when an action is added to it", "d1\tUNCHECKED" in added.stdout,
           added.stdout)

    ledger_run(repo, ledger, "record", base, "all")
    commit(repo, "docs: Sum up", changes=release_changes("Fixes to A, B and C", ("10", "A."), ("11", "B."), ("12", "C.")))
    described = ledger_run(repo, ledger, "status", base)
    expect("a release whose description changes is unchecked again", "d1\tUNCHECKED" in described.stdout,
           described.stdout)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(os.path.abspath(sys.argv[1]))
