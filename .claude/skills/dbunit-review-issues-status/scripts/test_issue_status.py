"""Checks issue_status.py on a throwaway repository.

usage: test_issue_status.py <empty work dir>

Prints "every case behaves" and exits 0, or names the failing case and exits 1. It runs the script
with --offline, so it needs no GitHub access.
"""
import json
import os
import subprocess
import sys

SCRIPTS = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(SCRIPTS, "issue_status.py")
sys.path.insert(0, SCRIPTS)
import issue_status  # noqa: E402

CHANGES = "src/changes/changes.xml"


def run(args, cwd):
    return subprocess.run(args, cwd=cwd, capture_output=True, text=True, encoding="utf-8")


def git(repo, *args):
    done = run(["git", *args], repo)
    if done.returncode:
        sys.exit(f"git {' '.join(args)} failed: {done.stderr}")
    return done.stdout.strip()


def commit(repo, message, release=None, action=None):
    """Commits a new file, and with a release, a changes.xml whose newest release it is."""
    name = "File" + git(repo, "rev-list", "--count", "--all") + ".java"
    with open(os.path.join(repo, name), "w", encoding="utf-8", newline="\n") as stream:
        stream.write("class File {}\n")
    if release:
        os.makedirs(os.path.join(repo, os.path.dirname(CHANGES)), exist_ok=True)
        with open(os.path.join(repo, CHANGES), "w", encoding="utf-8", newline="\n") as stream:
            entry = f'<action dev="jeffjensen" type="fix" issue="{action}">Fix.</action>' if action else ""
            stream.write(f'<document>\n<release version="{release}" date="TBD">\n{entry}\n</release>\n</document>\n')
    git(repo, "add", "-A")
    git(repo, "commit", "-q", "-m", message)


def collect(repo, branch, *options):
    out = os.path.join(os.path.dirname(repo), "out.json")
    done = run([sys.executable, "-I", "-X", "utf8", SCRIPT, repo, out, "--since", "dbunit-3.5.0",
                "--main", "main", "--branch", branch, "--offline", *options], repo)
    if done.returncode:
        sys.exit(f"issue_status.py failed on {branch}: {done.stderr or done.stdout}")
    with open(out, encoding="utf-8") as stream:
        result = json.load(stream)
    return done.stdout, {entry["number"]: entry for entry in result["issues"]}


def expect(name, actual, wanted):
    if actual != wanted:
        print(f"FAILED: {name}\n  expected {wanted}\n  but was  {actual}")
        sys.exit(1)


def state(issues, number):
    expected = issues[number]["expected"]
    return expected["state"], expected["milestone"]


def build(work):
    repo = os.path.join(work, "repo")
    os.makedirs(repo)
    git(repo, "init", "-q", "-b", "main")
    for key, value in (("user.name", "Jeff Jensen"), ("user.email", "jeff@example.org"),
                       ("core.autocrlf", "false"), ("commit.gpgsign", "false"), ("tag.gpgsign", "false")):
        git(repo, "config", key, value)
    commit(repo, "chore: Base", "3.5.0")
    git(repo, "tag", "dbunit-3.5.0")

    git(repo, "switch", "-q", "-c", "releases/3.5.x")
    commit(repo, "fix: Released in the patch\n\nRefs: 13", "3.5.1")
    git(repo, "tag", "dbunit-3.5.1")
    git(repo, "switch", "-q", "-c", "minor-from-tag")
    commit(repo, "build: Set project version to 3.6.0-SNAPSHOT", "3.6.0-SNAPSHOT")
    commit(repo, "feat: On the minor's branch\n\nRefs: 14")
    git(repo, "switch", "-q", "releases/3.5.x")
    commit(repo, "fix: Landed on the release branch\n\nRefs: 20", "3.5.2-SNAPSHOT")

    git(repo, "switch", "-q", "main")
    commit(repo, "fix: On main\n\nRefs: 12", "3.6.0-SNAPSHOT")
    commit(repo, "feat: Only on main\n\nRefs: 15")
    git(repo, "switch", "-q", "-c", "feature")
    commit(repo, "feat: On a branch from main\n\nRefs: 10")

    git(repo, "switch", "-q", "-c", "patch-fixes", "releases/3.5.x")
    commit(repo, "fix(dataset): On a branch from the release branch\n\nRefs: 11", "3.5.2-SNAPSHOT", "11")
    commit(repo, "fix: Main's fix, carried\n\nRefs: 12")
    commit(repo, "fix: Follow up\n\nRefs: 13")
    commit(repo, "docs(site): Show the notes\n\nRefs: 16")
    commit(repo, "docs(dataset): Describe the formats\n\nRefs: 17")
    commit(repo, "build: Update a plugin\n\nRefs: 18")
    return repo


def main(work):
    repo = build(work)

    _, issues = collect(repo, "feature")
    expect("a branch from main ships in the next minor release", state(issues, 10), ("OPEN", "3.6.0"))
    expect("main alone ships in the next minor release", state(issues, 12), ("CLOSED", "3.6.0"))

    printed, issues = collect(repo, "patch-fixes")
    expect("a branch from a release branch ships in its next patch", state(issues, 11), ("OPEN", "3.5.2"))
    expect("its SNAPSHOT action is of that patch", issues[11]["changes"], ["3.5.2@patch-fixes"])
    expect("a fix of main carried to the branch ships there first", state(issues, 12), ("CLOSED", "3.5.2"))
    expect("a follow-up leaves a released issue in its release", state(issues, 13), ("CLOSED", "3.5.1"))
    expect("a fix on the release branch ships in its next patch", state(issues, 20), ("CLOSED", "3.5.2"))
    expect("an issue only on main keeps the next minor release", state(issues, 15), ("CLOSED", "3.6.0"))
    expect("the summary names the branch's release",
           "main..patch-fixes  -> milestone 3.5.2" in printed, True)

    _, issues = collect(repo, "minor-from-tag")
    expect("a minor's branch from a patch tag ships in the minor", state(issues, 14), ("OPEN", "3.6.0"))

    printed, issues = collect(repo, "patch-fixes", "--issue", "11", "99")
    expect("--issue keeps only the issues it names", sorted(issues), [11])
    expect("--issue names an issue nothing references",
           "#99: no commit or changes.xml action in scope references it" in printed, True)

    _, issues = collect(repo, "patch-fixes")
    ctx = {"gh_repo": "o/r", "owner": "o", "branchName": None, "branchPull": None, "commitPulls": {},
           "linkTargets": {}, "project": {"number": 5, "id": "P", "statusField": "S",
                                          "options": {"Done": "d", "In progress": "p"}}}
    now = {"kind": "issue", "state": "OPEN", "stateReason": None, "milestone": "3.5.2", "type": "Bug",
           "assignees": ["jeffjensen"], "labels": ["area: dataset"], "branches": [], "pullRequests": [],
           "url": "u", "projectItems": [{"id": "I", "project": 5, "status": "In progress"}]}
    expect("an issue in the branch's release has no problem",
           issue_status.check_issue(issues[11], now, ctx), ([], []))
    now["milestone"] = "3.6.0"
    expect("an issue in the next minor release moves to the branch's release",
           issue_status.check_issue(issues[11], now, ctx),
           (["milestone 3.6.0, expected 3.5.2"], ['gh issue edit 11 -R o/r --milestone "3.5.2"']))

    def missing_labels(number, *labels):
        return issue_status.check_labels(issues[number], {"labels": list(labels)})[0]

    expect("a docs issue needs no area label", missing_labels(16, "documentation"), [])
    expect("a docs issue needs the documentation label", missing_labels(16), ["documentation"])
    expect("a docs issue needs the area of its commit scope", missing_labels(17, "documentation"), ["area: dataset"])
    expect("an issue without docs or scopes needs some area label", missing_labels(18, "type: build"),
           ["an area, db or format label"])

    print("every case behaves")


if __name__ == "__main__":
    if len(sys.argv) != 2 or os.path.isdir(sys.argv[1]) and os.listdir(sys.argv[1]):
        sys.exit(__doc__)
    main(os.path.abspath(sys.argv[1]))
