"""Checks the runs ci_summary.py picks and what it says of them, on canned runs and a throwaway repository.

usage: test_ci_summary.py <empty work dir>

Prints "every case behaves" and exits 0, or names the failing case and exits 1. The runs are
canned, so it needs no GitHub access.
"""
import contextlib
import io
import json
import os
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ci_summary  # noqa: E402


def git(repo, *args):
    done = subprocess.run(["git", *args], cwd=repo, capture_output=True, text=True, encoding="utf-8")
    if done.returncode:
        sys.exit(f"git {' '.join(args)} failed: {done.stderr}")
    return done.stdout.strip()


def commit(repo, *names):
    for name in names:
        path = os.path.join(repo, name)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "a", encoding="utf-8", newline="\n") as stream:
            stream.write("line\n")
    git(repo, "add", "-A")
    git(repo, "commit", "-q", "-m", "docs: Change " + names[0])
    return git(repo, "rev-parse", "HEAD")


def run_of(number, sha, event="push", conclusion="success"):
    return {"id": number, "head_sha": sha, "head_branch": "work", "event": event, "conclusion": conclusion,
            "status": "completed" if conclusion else "in_progress",
            "created_at": f"2026-12-16T00:00:{number:02}Z", "html_url": ""}


def expect(name, actual, wanted):
    if actual != wanted:
        print(f"FAILED: {name}\n  expected {wanted}\n  but was  {actual}")
        sys.exit(1)


def find(repo, runs, sha):
    """Returns the ids of the runs picked for a pull request with this head, and the note."""

    def lines(path, _):
        key, value = path.split("?")[1].split("&")[0].split("=")
        field = {"head_sha": "head_sha", "branch": "head_branch"}[key]
        return [run for run in runs if run[field] == value]

    ci_summary.gh_json_lines = lines
    ci_summary.gh = lambda *args: json.dumps({"headRefOid": sha, "headRefName": "work"})
    picked, note = ci_summary.find_runs({"gh_repo": "o/r", "workflow": "w.yml", "pr": "1"}, repo)
    return [run["id"] for run in picked], note or ""


def summarise(repo, work, run, job="compile-and-unit-test", conclusion="success"):
    """Returns what the script prints for one run, named by its id, with one job."""
    ci_summary.gh = lambda *args: json.dumps(run)
    ci_summary.gh_json_lines = lambda *args: [{"id": 1, "name": job, "status": "completed", "conclusion": conclusion}]
    printed = io.StringIO()
    with contextlib.redirect_stdout(printed):
        ci_summary.main([repo, "--run", str(run["id"]), "--out", os.path.join(work, "logs")])
    return printed.getvalue()


def main(work):
    repo = os.path.join(work, "repo")
    os.makedirs(repo)
    git(repo, "init", "-q", "-b", "main")
    for key, value in (("user.name", "Jeff Jensen"), ("user.email", "jeff@example.org"),
                       ("core.autocrlf", "false"), ("commit.gpgsign", "false")):
        git(repo, "config", key, value)
    with open(os.path.join(repo, "database-profiles.txt"), "w", encoding="utf-8", newline="\n") as stream:
        stream.write("h2-1-4\n")
    code = commit(repo, "src/main/java/A.java")
    docs = commit(repo, "src/site/site.xml", "README.md", "docs/designs/a.adoc")
    more = commit(repo, "src/main/java/B.java", "README.md")

    skipped = run_of(2, code, "pull_request", "skipped")
    expect("the push run stands for the skipped pull request run",
           find(repo, [run_of(1, code), skipped], code), ([1], ""))
    expect("a push run in progress counts",
           find(repo, [run_of(1, code, conclusion=None), skipped], code), ([1], ""))
    expect("the pull request run of a fork counts",
           find(repo, [run_of(1, code, "pull_request", "failure")], code), ([1], ""))

    ids, note = find(repo, [run_of(1, code), run_of(3, docs, "pull_request", "skipped")], docs)
    expect("a head that changes only docs takes the run of the commit before", ids, [1])
    expect("its note says that the run tested the same code", "Only docs differ" in note, True)

    ids, note = find(repo, [run_of(1, code), run_of(3, more, "pull_request", "skipped")], more)
    expect("a head that changes code takes the newest run there is", ids, [1])
    expect("its note names the code that the run did not test",
           "1 other file differs" in note and "src/main/java/B.java" in note, True)

    _, note = find(repo, [run_of(1, "0" * 40)], docs)
    expect("the note says when a commit is not in the checkout", "lacks one of the two commits" in note, True)

    expect("a skipped run alone is no run", find(repo, [skipped], code)[0], [])

    printed = summarise(repo, work, skipped)
    expect("a skipped run named by its id misses no profile", "MISSING" in printed, False)
    expect("it points to the push run", f"--sha {code[:9]}" in printed, True)
    expect("a run that lacks a profile's job is told", "MISSING" in summarise(repo, work, run_of(1, code)), True)
    printed = summarise(repo, work, run_of(1, code, conclusion="failure"), "ITs", "skipped")
    expect("ITs skipped with the job they need miss no profile", "MISSING" in printed, False)
    expect("but the summary says that they did not run", "NOT RUN" in printed, True)

    extension = "Unresolveable build extension: Plugin org.example:plugin:1.0 or one of its dependencies could not be resolved:"
    causes, _, evidence = ci_summary.classify(
        ["[ERROR] " + extension, "\tFailed to read artifact descriptor for org.example:plugin:jar:1.0"])
    expect("a refused build extension is a failed download", [cause for cause, _ in causes], ["maven-download"])
    expect("its evidence names the artifact", evidence,
           ["Failed to read artifact descriptor for org.example:plugin:jar:1.0"])
    causes, _, _ = ci_summary.classify(
        ["[ERROR] " + extension, "\tCould not find artifact org.example:plugin:jar:1.0 in central"])
    expect("a build extension that does not exist is none", causes, [])

    print("every case behaves")


if __name__ == "__main__":
    if len(sys.argv) != 2 or os.path.isdir(sys.argv[1]) and os.listdir(sys.argv[1]):
        sys.exit(__doc__)
    main(os.path.abspath(sys.argv[1]))
