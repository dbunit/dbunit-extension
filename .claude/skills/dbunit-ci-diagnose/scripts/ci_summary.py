"""Summarises a run of dbUnit's build workflow and classifies each failed job.

usage: ci_summary.py <repo dir> [--run <id> | --pr <n> | --sha <sha> | --branch <name>]
                     [--out <dir>] [--gh-repo dbunit/dbunit-extension]
                     [--workflow build-any-branch-with-all-dbs.yml]

Without a selector it takes the runs of the checkout's HEAD commit. It leaves out skipped runs:
the workflow skips the pull request run of a branch of this repository, as the push run builds
the same commit. When the commit has no other run (the workflow ignores pushes that change only
docs), it falls back to the newest run of the branch and says whether that run tested the same
code.

It prints one line per job, the cause of each failed job with the failing tests and the evidence
lines, and the Oracle license high water mark, which shows a connection leak in the ITs even on a
green run, or that the log has none. The logs of the failed jobs and the Oracle jobs are saved
under --out (default: a ci-logs folder in the system temp folder), without color codes or
timestamps. Read-only: it never re-runs or cancels anything.
"""
import json
import os
import re
import subprocess
import sys
import tempfile

ANSI = re.compile(r"\x1b\[[0-9;]*[A-Za-z]")
STAMP = re.compile(r"^\d{4}-\d\d-\d\dT[\d:.]+Z ?")
HWM_HEALTHY = 25
HWM_LEAK = 40

# (cause, regex, what it means and what to do). The first matching cause wins; the rest are
# listed as also seen.
SIGNATURES = [
    ("connection-leak", r"ORA-12516|ORA-12519|ORA-00020",
     "Oracle refused connections: an IT leaks JDBC connections, not an infrastructure flake. "
     "Find the IT that does not close a connection; see the high water mark."),
    ("registry-timeout", r"Unable to pull '[^']+' from registry|context deadline exceeded|"
                         r"TLS handshake timeout|net/http: request canceled",
     "The image registry timed out (icr.io for DB2). Infrastructure: re-run the job."),
    ("maven-wrapper", r"Could not find or load main class org\.apache\.maven\.wrapper\.MavenWrapperMain|"
                      r"ClassNotFoundException: org\.apache\.maven\.wrapper\.MavenWrapperMain",
     "The Maven wrapper's jar did not download, so ./mvnw could not start. Infrastructure: "
     "re-run the job. The jar-free wrapper script (distributionType=only-script) has no jar."),
    ("maven-download", r"status code: 429|Too Many Requests|Could not transfer artifact|"
                       r"Failed to read artifact descriptor|Connection reset by peer",
     "A Maven Central download failed. Infrastructure: re-run; if it repeats, check the cache "
     "steps of the workflow."),
    ("compile", r"COMPILATION ERROR|Compilation failure",
     "The code does not compile. Reproduce with ./mvnw clean test-compile."),
    ("checkstyle", r"maven-checkstyle-plugin.*([Vv]iolation|[Ff]ailed)|You have [1-9]\d* Checkstyle violation",
     "Checkstyle violations. Reproduce with ./mvnw checkstyle:check."),
    ("javadoc", r"maven-javadoc-plugin.*(error|failed)|javadoc: error",
     "Javadoc errors. Reproduce with ./mvnw javadoc:javadoc."),
    ("test-failure", r"<<< (FAILURE|ERROR)!|There are test failures",
     "Tests failed. Reproduce the failing class locally on the job's profile."),
    ("container-start", r"DOCKER> Error occurred during container startup|"
                        r"Wait timeout|Timeout after \d+ ms while waiting",
     "The database container did not start or did not get ready. Re-run once; if it repeats, "
     "read the container log in the job log."),
    ("runner", r"The runner has received a shutdown signal|lost communication with the server|"
               r"No space left on device",
     "The runner failed. Infrastructure: re-run."),
]


def gh(*args):
    out = subprocess.run(["gh", *args], capture_output=True)
    if out.returncode != 0:
        raise RuntimeError(out.stderr.decode("utf-8", "replace").strip())
    return out.stdout.decode("utf-8", "replace")


def gh_json_lines(path, jq):
    text = gh("api", "--paginate", path, "--jq", jq)
    return [json.loads(line) for line in text.splitlines() if line.strip()]


def git(repo, *args):
    return subprocess.run(["git", "-C", repo, *args], capture_output=True).stdout.decode("utf-8", "replace").strip()


def without_skipped(runs):
    return [r for r in runs if r["conclusion"] != "skipped"]


def is_docs(path):
    """Returns whether a push that changes only such files starts no run: the workflow's paths-ignore."""
    return path.startswith("src/site/") or path.endswith((".adoc", ".md"))


def coverage(repo, run_sha, sha):
    """Returns a sentence that says whether the run of one commit tested the code of another."""
    diff = subprocess.run(["git", "-C", repo, "diff", "--name-only", "--no-renames", "-z", run_sha, sha],
                          capture_output=True)
    if diff.returncode != 0:
        return ("The local checkout lacks one of the two commits: fetch it, and compare their trees "
                "before trusting the run.")
    code = [p for p in diff.stdout.decode("utf-8", "replace").split("\0") if p and not is_docs(p)]
    if not code:
        return "Only docs differ between the two, so the run tested the same code."
    files = "1 other file differs" if len(code) == 1 else f"{len(code)} other files differ"
    return f"Besides docs, {files} between the two, such as {code[0]}, so the run did not test {sha[:9]}."


def find_runs(opts, repo):
    base = f"repos/{opts['gh_repo']}/actions/workflows/{opts['workflow']}/runs"
    fields = "{id, head_sha, head_branch, event, status, conclusion, created_at, html_url}"
    if opts.get("run"):
        run = json.loads(gh("api", f"repos/{opts['gh_repo']}/actions/runs/{opts['run']}"))
        return [run], None
    sha, branch = opts.get("sha"), opts.get("branch")
    if opts.get("pr"):
        pr = json.loads(gh("pr", "view", opts["pr"], "-R", opts["gh_repo"], "--json", "headRefOid,headRefName"))
        sha, branch = pr["headRefOid"], pr["headRefName"]
    if not sha and not branch:
        sha = git(repo, "rev-parse", "HEAD")
        branch = git(repo, "rev-parse", "--abbrev-ref", "HEAD")
    if sha and len(sha) < 40:
        sha = git(repo, "rev-parse", sha) or sha
    if sha:
        runs = without_skipped(gh_json_lines(f"{base}?head_sha={sha}&per_page=100", f".workflow_runs[] | {fields}"))
        if runs:
            return runs, None
    if branch:
        runs = without_skipped(gh_json_lines(f"{base}?branch={branch}&per_page=20", f".workflow_runs[] | {fields}"))
        if runs:
            runs.sort(key=lambda r: r["created_at"], reverse=True)
            latest = [r for r in runs if r["head_sha"] == runs[0]["head_sha"]]
            note = None
            if sha:
                note = (f"No run for {sha[:9]}: the workflow ignores pushes that change only src/site, "
                        f".adoc or .md files, or the commit is not pushed. Showing the newest run of "
                        f"{branch}, for {latest[0]['head_sha'][:9]}. " + coverage(repo, latest[0]["head_sha"], sha))
            return latest, note
    return [], f"No run found for {sha or branch}."


def short_name(name):
    m = re.match(r"^(ITs \([^,)]+, [^,)]+)", name)
    return m.group(1) + ")" if m else name


def clean_log(text):
    lines = []
    for line in text.splitlines():
        line = ANSI.sub("", line)
        lines.append(STAMP.sub("", line))
    return lines


def classify(lines):
    joined = "\n".join(lines)
    causes = []
    for cause, pattern, advice in SIGNATURES:
        if re.search(pattern, joined):
            causes.append((cause, advice))
    tests = []
    for line in lines:
        m = re.match(r"^\[ERROR\] (org\.dbunit\.[\w.$]+(?:\.\w+)?)[ -]+Time elapsed.*<<< (FAILURE|ERROR)!", line)
        if m and m.group(1) not in tests:
            tests.append(m.group(1))
    evidence = []
    for line in lines:
        if tests and re.match(r"^\[ERROR\] org\.dbunit\.\S+ -- Time elapsed", line):
            continue
        if re.search(r"ORA-\d{5}|<<< (FAILURE|ERROR)!|Failed to execute goal|Unable to pull|"
                     r"^\s*Failed to read artifact descriptor|"
                     r"COMPILATION ERROR|\.java:\[\d+,\d+\]|^\[ERROR\] +\S+:\d+ ", line):
            text = line.strip()[:220]
            if text not in evidence:
                evidence.append(text)
    return causes, tests, evidence


def high_water_mark(lines):
    for line in lines:
        m = re.search(r"License high water mark = (\d+)", line)
        if m:
            return int(m.group(1))
    return None


def expected_profiles(repo, sha):
    text = git(repo, "show", f"{sha}:database-profiles.txt") if sha else ""
    if not text and os.path.exists(os.path.join(repo, "database-profiles.txt")):
        with open(os.path.join(repo, "database-profiles.txt"), encoding="utf-8") as f:
            text = f.read()
    return [p.strip() for p in text.replace("\r", "").splitlines() if p.strip()]


def main(argv):
    if not argv or argv[0].startswith("--"):
        print(__doc__)
        return 2
    repo = argv[0]
    opts = {"gh_repo": "dbunit/dbunit-extension", "workflow": "build-any-branch-with-all-dbs.yml",
            "out": os.path.join(tempfile.gettempdir(), "ci-logs")}
    i = 1
    while i < len(argv):
        key = argv[i].lstrip("-").replace("-", "_")
        opts[key] = argv[i + 1]
        i += 2
    runs, note = find_runs(opts, repo)
    if note:
        print("NOTE: " + note)
    if not runs:
        return 1
    os.makedirs(opts["out"], exist_ok=True)
    summary = []
    for run in runs:
        print(f"\nRun {run['id']} ({run['event']}, {run['head_branch']} {run['head_sha'][:9]}): "
              f"{run['status']} {run.get('conclusion') or ''}  {run.get('html_url', '')}")
        if run["conclusion"] == "skipped":
            print(f"  It skipped every job. When it is the pull request run of a branch of this repository, "
                  f"the push run builds the commit: --sha {run['head_sha'][:9]}")
            continue
        jobs = gh_json_lines(f"repos/{opts['gh_repo']}/actions/runs/{run['id']}/jobs?per_page=100",
                             ".jobs[] | {id, name, status, conclusion}")
        jobs.sort(key=lambda j: short_name(j["name"]))
        names = " ".join(j["name"] for j in jobs)
        if any(j["name"] == "ITs" and j["conclusion"] == "skipped" for j in jobs):
            # GitHub lists a skipped matrix as one job, without its profiles.
            print("  NOT RUN  the ITs of every database profile, as the job that they need did not succeed")
        else:
            for profile in expected_profiles(repo, run["head_sha"]):
                if profile not in names:
                    print(f"  MISSING  no job for profile {profile} of database-profiles.txt")
        run_info = {"run": run, "jobs": []}
        for job in jobs:
            state = job["conclusion"] or job["status"]
            print(f"  {state:<10} {short_name(job['name'])}")
            info = {"job": job}
            is_oracle = "oracle-" in job["name"]
            if job["conclusion"] in ("failure", "timed_out") or (is_oracle and job["status"] == "completed"):
                try:
                    raw = gh("api", "--allow-escape-sequences",
                             f"repos/{opts['gh_repo']}/actions/jobs/{job['id']}/logs")
                except RuntimeError as e:
                    print(f"             log not available: {e}")
                    run_info["jobs"].append(info)
                    continue
                lines = clean_log(raw)
                path = os.path.join(opts["out"], f"job-{job['id']}.log")
                with open(path, "w", encoding="utf-8") as f:
                    f.write("\n".join(lines))
                info["log"] = path
                hwm = high_water_mark(lines)
                if hwm is not None:
                    verdict = "healthy" if hwm <= HWM_HEALTHY else "LEAK: an IT keeps connections open" if hwm >= HWM_LEAK else "higher than usual"
                    print(f"             License high water mark = {hwm} ({verdict}; a run without a leak "
                          f"shows about 14 on Oracle 23 and 20 on Oracle 18)")
                    info["high_water_mark"] = hwm
                elif is_oracle:
                    print("             License high water mark: NOT IN THE LOG, so this run does not show whether "
                          "an IT leaks connections; compare another run")
                if job["conclusion"] in ("failure", "timed_out"):
                    causes, tests, evidence = classify(lines)
                    if job["conclusion"] == "timed_out":
                        causes.insert(0, ("timeout", "The job hit its timeout. Find the step that hung in the log."))
                    if not causes:
                        causes = [("unknown", "No known signature. Read the log.")]
                    print(f"             cause: {causes[0][0]}: {causes[0][1]}")
                    for cause, _ in causes[1:]:
                        print(f"             also seen: {cause}")
                    for test in tests[:15]:
                        print(f"             failed: {test}")
                    if len(tests) > 15:
                        print(f"             ... {len(tests) - 15} more failed tests")
                    for line in evidence[:6]:
                        print(f"             | {line}")
                    print(f"             log: {path}")
                    info.update(causes=causes, tests=tests, evidence=evidence)
            elif job["conclusion"] == "cancelled":
                info["causes"] = [("cancelled", "Cancelled, usually by a newer push to the same ref.")]
            run_info["jobs"].append(info)
        summary.append(run_info)
    with open(os.path.join(opts["out"], "summary.json"), "w", encoding="utf-8") as f:
        json.dump(summary, f, indent=1)
    print(f"\nsummary: {os.path.join(opts['out'], 'summary.json')}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
