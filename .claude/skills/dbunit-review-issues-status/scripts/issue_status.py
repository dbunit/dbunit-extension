"""Compare the GitHub state of the issues that commits reference with where those commits are.

Usage: python -I -X utf8 issue_status.py <repo dir> <out.json>
           [--since <tag>] [--main <ref>] [--branch <ref>]
           [--issue <n> [<n> ...]]
           [--gh-repo <owner/name>] [--project <number>] [--offline]

Reads every "Refs: <n>" line of the raw commit bodies (not git's trailer
parser, which drops a Refs line that a blank line separates from the other
trailers) and every issue= attribute of src/changes/changes.xml, buckets each
issue by where its commits are, and derives the GitHub state it should have:

  tag:<version>   in a release tag after --since: closed as completed,
                  milestone <version> of the earliest such tag
  main            on --main, in no release tag: closed as completed,
                  milestone <next minor>
  patch-branch    on a releases/X.Y.x branch after its last tag: closed as
                  completed, milestone <next patch>
  branch          only on --branch, not on --main: open, milestone
                  <the release the branch ships in>

The branch ships in the next patch of the release branch it was cut from, the
next minor when it was cut from --main, and in the newest release of its own
changes.xml when that is a later minor than the release branch's, as on the
work branch of a minor that starts at a patch tag. An issue whose commits ship
in several releases has the milestone of the earliest.

It then reads each issue from GitHub (unless --offline) and checks:

  state, close reason, milestone, assignee and type;
  labels: missing when the issue has none of the labels its commit scopes
    give (or, when no scope gives one, no area, db or format label at all,
    unless all its commits are docs, which need only the documentation label),
    or a type label all its commits' type gives; unexpected when an area,
    db, format, type or documentation label is one that no commit scope,
    type, changed package or file name supports;
  project: the issue is in the project (--project, default 5) with Status
    Done when delivered, In progress or In review when only on the branch;
  development: the issue links the pull request that merged its commits, or
    the branch or its open pull request when only on the branch; the fix for
    the open pull request is scripts/link_pr.py.

For each pull request an issue must be linked to that already has as many
issues linked by hand as GitHub allows, it prints an ALERT line.

It also checks the milestones in scope: issues closed in them that no commit
references, open issues in a released milestone, and a milestone still open
after its tag.

Writes the full result as JSON (LF line endings), with a suggested command
for each fixable problem, and prints one line per issue: where its commits
are, "+branch" when the branch also references it, "cx" when a changes.xml
release in scope lists it, its GitHub state, and its problems or notes. A
note is no mismatch: an issue closed in an earlier release that a commit
references for context or a follow-up, or a type that differs from the one
the commit types suggest.

With --issue, it checks only the issues named, prints the commands that fix
each, and skips the milestone checks: the check to run when the commit of an
issue lands on a branch.
"""
import argparse
import json
import os
import re
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from link_pr import limit_alert  # noqa: E402

TAG = re.compile(r"^dbunit-(\d+)\.(\d+)\.(\d+)$")
REFS = re.compile(r"^Refs:\s*(.+)$", re.MULTILINE)
NUM = re.compile(r"#?(\d+)")
RELEASE = re.compile(r'<release\s+version="([^"]+)"(.*?)</release>', re.DOTALL)
ACTION_ISSUE = re.compile(r'<action\b[^>]*\bissue="(\d+)"[^>]*>')
SUBJECT = re.compile(r"^(?:(?:fixup|amend|squash)! )*(\w+)(?:\(([^)]*)\))?(!?):")

# First match wins, on the path below org/dbunit/ of a src/main (or, for a
# commit without src/main files, src/test) Java file.
PATH_LABELS = [
    ("dataset/datatype/", "area: dataset/datatype"),
    ("dataset/filter/", "area: dataset/filter"),
    ("database/DatabaseSequenceFilter", "area: dataset/filter"),
    ("database/PrimaryKeyFilter", "area: dataset/filter"),
    ("dataset/json/", "format: json"),
    ("dataset/yaml/", "format: yaml"),
    ("dataset/csv/", "format: csv"),
    ("dataset/excel/", "format: xls"),
    ("dataset/xml/Flat", "format: flat-xml"),
    ("dataset/xml/Xml", "format: full-xml"),
    ("dataset/", "area: dataset"),
    ("ext/mariadb/", "db: mysql"),
    ("ext/mysql/", "db: mysql"),
    ("ext/db2/", "db: db2"),
    ("ext/h2/", "db: h2"),
    ("ext/hsqldb/", "db: hsqldb"),
    ("ext/mckoi/", "db: mckoi"),
    ("ext/mssql/", "db: mssql"),
    ("ext/netezza/", "db: netezza"),
    ("ext/oracle/", "db: oracle"),
    ("ext/postgresql/", "db: postgresql"),
    ("database/", "area: database"),
    ("operation/", "area: operation"),
    ("assertion/", "area: assertion"),
    ("ant/", "area: ant"),
    ("util/", "area: util"),
    ("junit/", "area: junit"),
    ("annotation/", "area: annotations"),
    ("spring/", "area: spring"),
]
# Labels a file name supports, wherever the file is.
NAME_LABELS = [
    (re.compile(r"(?i)json"), "format: json"),
    (re.compile(r"(?i)yaml|yml"), "format: yaml"),
    (re.compile(r"(?i)xls|excel"), "format: xls"),
    (re.compile(r"(?i)csv"), "format: csv"),
    (re.compile(r"(?i)flat-?xml|flat-?dtd"), "format: flat-xml"),
    (re.compile(r"(?<!Flat)Xml(DataSet|Producer)|(?i:full-xml)"), "format: full-xml"),
    (re.compile(r"(?i)datatype"), "area: dataset/datatype"),
    (re.compile(r"Filter"), "area: dataset/filter"),
    (re.compile(r"(?i)mysql|mariadb"), "db: mysql"),
    (re.compile(r"(?i)postgres"), "db: postgresql"),
    (re.compile(r"(?i)oracle"), "db: oracle"),
    (re.compile(r"(?i)mssql|sqlserver"), "db: mssql"),
    (re.compile(r"(?i)hsqldb"), "db: hsqldb"),
    (re.compile(r"(?i)derby"), "db: derby"),
    (re.compile(r"(?i)db2"), "db: db2"),
    (re.compile(r"(?i)mckoi"), "db: mckoi"),
    (re.compile(r"(?i)netezza"), "db: netezza"),
    (re.compile(r"(?i)(^|[/_.-])h2([/_.-]|$)|H2[A-Z]"), "db: h2"),
]
AREA_PREFIXES = ("area: ", "db: ", "format: ")
SCOPE_LABELS = {
    "db2": "db: db2", "h2": "db: h2", "hsqldb": "db: hsqldb", "mariadb": "db: mysql",
    "mckoi": "db: mckoi", "mssql": "db: mssql", "mysql": "db: mysql", "netezza": "db: netezza",
    "oracle": "db: oracle", "postgresql": "db: postgresql", "annotations": "area: annotations",
    "assertion": "area: assertion", "database": "area: database", "dataset": "area: dataset",
    "operation": "area: operation", "util": "area: util", "ant": "area: ant", "junit": "area: junit",
    "spring": "area: spring", "log": "area: logging",
}
TYPE_LABELS = {"perf": "type: performance", "refactor": "type: refactor", "test": "type: test",
               "build": "type: build", "ci": "type: ci", "docs": "documentation"}
# Never reported as unexpected: they say something the commits cannot show.
NEUTRAL_LABELS = {"area: ext", "area: logging", "type: regression", "dependencies", "github_actions",
                  "java", "from-sourceforge", "good first issue", "help wanted", "question",
                  "skip-changelog"}
# Wrong on an issue the commits delivered.
NOT_DONE_LABELS = {"wontfix", "invalid", "duplicate"}
DATASET_FAMILY = ("area: dataset", "format: ")
DONE = "Done"
WORKING = ("In progress", "In review")


def git(repo, *args, check=True):
    result = subprocess.run(["git", "-C", repo, *args], capture_output=True,
                            text=True, encoding="utf-8", errors="replace")
    if check and result.returncode != 0:
        sys.exit(f"git {' '.join(args)} failed: {result.stderr.strip()}")
    return result.stdout


def gh(*args):
    result = subprocess.run(["gh", *args], capture_output=True, text=True,
                            encoding="utf-8", errors="replace")
    if result.returncode != 0:
        sys.exit(f"gh {' '.join(args[:3])} failed: {result.stderr.strip()}")
    return result.stdout


def graphql(query):
    return json.loads(gh("api", "graphql", "-f", f"query={query}"))["data"]


def version_of(tag):
    match = TAG.match(tag)
    return tuple(int(part) for part in match.groups()) if match else None


def vstr(version):
    return ".".join(str(part) for part in version)


def is_ancestor(repo, older, newer):
    result = subprocess.run(["git", "-C", repo, "merge-base", "--is-ancestor", older, newer])
    return result.returncode == 0


def ref_exists(repo, ref):
    result = subprocess.run(["git", "-C", repo, "rev-parse", "--verify", "--quiet", ref + "^{commit}"],
                            capture_output=True)
    return result.returncode == 0


def commits(repo, rev_range):
    out = git(repo, "log", "-z", "--format=%H%x1f%an%x1f%s%x1f%B", rev_range)
    found = []
    for record in out.split("\0"):
        record = record.strip("\n")
        if not record:
            continue
        sha, author, subject, body = record.split("\x1f", 3)
        numbers = []
        for line in REFS.findall(body):
            numbers.extend(int(n) for n in NUM.findall(line))
        match = SUBJECT.match(subject)
        found.append({"sha": sha, "short": sha[:9], "author": author, "subject": subject,
                      "type": match.group(1) if match else "",
                      "scope": match.group(2) or "" if match else "",
                      "breaking": bool(match and match.group(3)),
                      "refs": sorted(set(numbers))})
    return found


def file_labels(repo, sha):
    """Returns the labels a commit's changed files support: by package, and by file name."""
    names = [n for n in git(repo, "diff-tree", "--no-commit-id", "--name-only", "-r", sha).splitlines() if n]
    labels = set()
    for name in names:
        for root in ("src/main/java/org/dbunit/", "src/test/java/org/dbunit/"):
            if name.startswith(root):
                rest = name[len(root):]
                label = next((lab for prefix, lab in PATH_LABELS if rest.startswith(prefix)), None)
                if label:
                    labels.add(label)
        labels.update(label for pattern, label in NAME_LABELS if pattern.search(name))
        if name.startswith("src/site/"):
            labels.add("documentation")
    return labels


def changes_xml(repo, ref):
    out = git(repo, "show", f"{ref}:src/changes/changes.xml", check=False)
    releases = {}
    for version, inner in RELEASE.findall(out):
        releases[version] = sorted({int(n) for n in ACTION_ISSUE.findall(inner)})
    return releases


def branch_release(repo, branch, main, next_minor, release_branches):
    """Returns the version of the release that the branch ships in.

    release_branches maps each release branch to the version of its next patch. The branch was cut
    from the ref that leaves the fewest of its commits out, --main on a tie.
    """
    def own_commits(base):
        return int(git(repo, "rev-list", "--count", f"{base}..{branch}"))

    base = min([main, *release_branches], key=own_commits)
    if base == main:
        return next_minor
    patch = release_branches[base]
    recorded = [version_of("dbunit-" + version.removesuffix("-SNAPSHOT"))
                for version in changes_xml(repo, branch)]
    newest = max((version for version in recorded if version), default=patch)
    return newest if newest[:2] > patch[:2] else patch


def plan_ranges(repo, since, main, branch):
    tags = {}
    for tag in git(repo, "tag", "--list", "dbunit-*").split():
        version = version_of(tag)
        if version:
            tags[version] = tag
    since_version = version_of(since)
    if not since_version:
        sys.exit(f"--since {since} is not a dbunit-X.Y.Z tag")
    later = sorted(v for v in tags if v > since_version)
    minors_on_main = [v for v in sorted(tags) if v[2] == 0 and v >= since_version
                      and is_ancestor(repo, tags[v], main)]
    if not minors_on_main:
        sys.exit(f"no dbunit-X.Y.0 tag at or after {since} is an ancestor of {main}")
    ranges = []
    for version in later:
        if version[2] == 0:
            older = [v for v in sorted(tags) if v[2] == 0 and v < version]
        else:
            older = [v for v in sorted(tags) if v[:2] == version[:2] and v < version]
        start = tags[older[-1]] if older else since
        ranges.append({"bucket": f"tag:{vstr(version)}", "version": vstr(version),
                       "range": f"{start}..{tags[version]}"})
    latest_minor = minors_on_main[-1]
    next_minor = (latest_minor[0], latest_minor[1] + 1, 0)
    ranges.append({"bucket": "main", "version": vstr(next_minor),
                   "range": f"{tags[latest_minor]}..{main}"})
    patch_lines = sorted({v[:2] for v in later if v[2] > 0} | {latest_minor[:2]})
    release_branches = {}
    for line in patch_lines:
        remote = main.split("/")[0] + "/" if "/" in main else ""
        release_branch = f"{remote}releases/{line[0]}.{line[1]}.x"
        if not ref_exists(repo, release_branch):
            continue
        line_tags = [v for v in tags if v[:2] == line]
        last = max(line_tags)
        release_branches[release_branch] = (line[0], line[1], last[2] + 1)
        ranges.append({"bucket": "patch-branch", "version": vstr(release_branches[release_branch]),
                       "range": f"{tags[last]}..{release_branch}"})
    ships_in = next_minor
    if branch and not is_ancestor(repo, branch, main):
        ships_in = branch_release(repo, branch, main, next_minor, release_branches)
        ranges.append({"bucket": "branch", "version": vstr(ships_in),
                       "range": f"{main}..{branch}"})
    return ranges, vstr(next_minor), vstr(ships_in)


def released_before(milestone, since):
    """Tells whether a milestone is a release at or before the base, or a legacy title such as v2.6.*."""
    if not milestone:
        return False
    version = version_of("dbunit-" + milestone)
    if version is None:
        return True
    return version <= version_of(since)


def expected_type(types):
    if "fix" in types:
        return "Bug"
    if "feat" in types:
        return "Feature"
    return "Task"


def expected_labels(repo, entry_commits):
    """Returns the labels of which the issue needs one, the labels it needs, and the labels the commits support."""
    scope_counts = {}
    allowed = set()
    for commit in entry_commits:
        scope_label = SCOPE_LABELS.get(commit["scope"])
        if scope_label:
            scope_counts[scope_label] = scope_counts.get(scope_label, 0) + 1
        allowed |= file_labels(repo, commit["sha"])
    any_of = sorted(scope_counts, key=lambda label: -scope_counts[label])
    types = {commit["type"] for commit in entry_commits}
    required = set()
    if len(types) == 1 and next(iter(types)) in TYPE_LABELS:
        required.add(TYPE_LABELS[next(iter(types))])
    if any(commit["breaking"] for commit in entry_commits):
        required.add("type: breaking-change")
    allowed |= set(any_of) | required | {TYPE_LABELS[t] for t in types if t in TYPE_LABELS}
    return any_of, sorted(required), sorted(allowed)


def check_labels(entry, now):
    """Returns the labels the issue misses and the labels that seem wrong for it."""
    any_of, allowed = entry["labelsAnyOf"], set(entry["labelsAllowed"])
    labels = set(now["labels"])
    in_family = lambda label: label.startswith(DATASET_FAMILY) or label.startswith("area: dataset/")
    has_dataset_family = any(in_family(label) for label in labels)
    missing = []
    if any_of:
        satisfied = [label for label in any_of
                     if label in labels or (label == "area: dataset" and has_dataset_family)]
        if not satisfied:
            missing.append(any_of[0] if len(any_of) == 1 else "one of " + ", ".join(any_of))
    elif TYPE_LABELS["docs"] not in entry["labelsRequired"] \
            and not any(label.startswith(AREA_PREFIXES) for label in labels):
        missing.append("an area, db or format label")
    missing.extend(label for label in entry["labelsRequired"] if label not in labels)
    unexpected = []
    for label in sorted(labels - allowed):
        if label in NEUTRAL_LABELS:
            continue
        if label in NOT_DONE_LABELS:
            unexpected.append(label)
            continue
        if not label.startswith(AREA_PREFIXES + ("type: ", "documentation")):
            continue
        if label == "area: dataset" and any(in_family(a) for a in allowed):
            continue
        unexpected.append(label)
    return missing, unexpected


def fetch_issues(gh_repo, numbers):
    owner, name = gh_repo.split("/")
    fields = ("__typename ... on Issue { id number title state stateReason url "
              "milestone { title number state } assignees(first: 10) { nodes { login } } "
              "issueType { name } labels(first: 30) { nodes { name } } "
              "linkedBranches(first: 10) { nodes { ref { name } } } "
              "closedByPullRequestsReferences(first: 10, includeClosedPrs: true) "
              "{ nodes { number state headRefName } } "
              "projectItems(first: 10) { nodes { id project { number } "
              "fieldValueByName(name: \"Status\") { ... on ProjectV2ItemFieldSingleSelectValue { name } } } } }")
    result = {}
    numbers = sorted(numbers)
    for start in range(0, len(numbers), 25):
        chunk = numbers[start:start + 25]
        parts = " ".join(f"i{n}: issueOrPullRequest(number: {n}) {{ {fields} }}" for n in chunk)
        data = graphql(f'query {{ repository(owner: "{owner}", name: "{name}") {{ {parts} }} }}')
        for key, node in data["repository"].items():
            number = int(key[1:])
            if node is None:
                result[number] = {"number": number, "kind": "missing"}
            elif node["__typename"] != "Issue":
                result[number] = {"number": number, "kind": "pull request"}
            else:
                result[number] = {
                    "number": number, "kind": "issue", "id": node["id"], "url": node["url"],
                    "title": node["title"], "state": node["state"], "stateReason": node["stateReason"],
                    "milestone": (node["milestone"] or {}).get("title"),
                    "assignees": [a["login"] for a in node["assignees"]["nodes"]],
                    "type": (node["issueType"] or {}).get("name"),
                    "labels": [label["name"] for label in node["labels"]["nodes"]],
                    "branches": [b["ref"]["name"] for b in node["linkedBranches"]["nodes"] if b["ref"]],
                    "pullRequests": [p["number"] for p in node["closedByPullRequestsReferences"]["nodes"]],
                    "projectItems": [{"id": item["id"], "project": item["project"]["number"],
                                      "status": (item["fieldValueByName"] or {}).get("name")}
                                     for item in node["projectItems"]["nodes"]],
                }
    return result


def fetch_commit_pulls(gh_repo, shas):
    owner, name = gh_repo.split("/")
    result = {}
    shas = sorted(set(shas))
    for start in range(0, len(shas), 40):
        chunk = shas[start:start + 40]
        parts = " ".join(
            f'c{i}: object(oid: "{sha}") {{ ... on Commit {{ associatedPullRequests(first: 5) '
            f'{{ nodes {{ number state headRefName }} }} }} }}' for i, sha in enumerate(chunk))
        data = graphql(f'query {{ repository(owner: "{owner}", name: "{name}") {{ {parts} }} }}')
        for i, sha in enumerate(chunk):
            node = data["repository"][f"c{i}"]
            nodes = (node or {}).get("associatedPullRequests", {}).get("nodes", [])
            result[sha] = [{"number": p["number"], "state": p["state"], "head": p["headRefName"]}
                           for p in nodes if p["state"] == "MERGED"]
    return result


def fetch_link_alerts(gh_repo, targets):
    """Returns an ALERT line for each pull request to link that is at GitHub's limit of links by hand."""
    owner, name = gh_repo.split("/")
    alerts = []
    pulls = sorted(targets)
    for start in range(0, len(pulls), 40):
        chunk = pulls[start:start + 40]
        parts = " ".join(f"p{n}: pullRequest(number: {n}) {{ body closingIssuesReferences(first: 100) "
                         f"{{ nodes {{ number }} }} }}" for n in chunk)
        data = graphql(f'query {{ repository(owner: "{owner}", name: "{name}") {{ {parts} }} }}')
        for number in chunk:
            node = data["repository"][f"p{number}"]
            linked = [issue["number"] for issue in node["closingIssuesReferences"]["nodes"]]
            alert = limit_alert(number, node["body"], linked, targets[number])
            if alert:
                alerts.append(alert)
    return alerts


def fetch_project(owner, number):
    data = graphql(f'query {{ organization(login: "{owner}") {{ projectV2(number: {number}) {{ id title '
                   f'field(name: "Status") {{ ... on ProjectV2SingleSelectField {{ id options {{ id name }} }} }} }} }} }}')
    project = data["organization"]["projectV2"]
    return {"number": number, "id": project["id"], "title": project["title"],
            "statusField": project["field"]["id"],
            "options": {o["name"]: o["id"] for o in project["field"]["options"]}}


def fetch_milestones(gh_repo):
    out = gh("api", "--paginate", f"repos/{gh_repo}/milestones?state=all&per_page=100",
             "--jq", ".[] | [.number, .title, .state] | @tsv")
    milestones = {}
    for line in out.splitlines():
        number, title, state = line.split("\t")
        milestones[title] = {"number": int(number), "state": state}
    return milestones


def milestone_issues(gh_repo, number):
    out = gh("api", "--paginate", f"repos/{gh_repo}/issues?milestone={number}&state=all&per_page=100",
             "--jq", ".[] | select(.pull_request == null) | [.number, .state, (.state_reason // \"\"), .title] | @tsv")
    rows = []
    for line in out.splitlines():
        number_text, state, reason, title = line.split("\t", 3)
        rows.append({"number": int(number_text), "state": state, "stateReason": reason, "title": title})
    return rows


def open_pull_for(gh_repo, branch_name):
    out = gh("pr", "list", "-R", gh_repo, "--state", "open", "--head", branch_name,
             "--json", "number", "--jq", ".[].number")
    numbers = [int(n) for n in out.split()]
    return numbers[0] if numbers else None


def check_issue(entry, now, ctx):
    """Returns the problems and the commands that fix the mechanical ones."""
    number, repo_flag = entry["number"], f"-R {ctx['gh_repo']}"
    expected = entry["expected"]
    problems, fixes = [], []
    if now["kind"] != "issue":
        return [f"#{number} is a {now['kind']}, not an issue"], []
    if expected["state"] and now["state"] != expected["state"]:
        problems.append(f"state {now['state']}, expected {expected['state']}")
        if expected["state"] == "CLOSED":
            fixes.append(f"gh issue close {number} {repo_flag} --reason completed")
        else:
            fixes.append(f"gh issue reopen {number} {repo_flag}")
    elif expected["state"] == "CLOSED" and now["stateReason"] != "COMPLETED":
        problems.append(f"closed as {now['stateReason']}, expected COMPLETED")
        fixes.append(f"gh api -X PATCH repos/{ctx['gh_repo']}/issues/{number} "
                     f"-f state=closed -f state_reason=completed")
    edit = []
    if expected["milestone"] and now["milestone"] != expected["milestone"]:
        problems.append(f"milestone {now['milestone']}, expected {expected['milestone']}")
        edit.append(f'--milestone "{expected["milestone"]}"')
    if not now["assignees"]:
        problems.append("no assignee")
    if not now["type"]:
        problems.append(f"no type, expected {expected['type']}")
        edit.append(f"--type {expected['type']}")
    elif expected["type"] and now["type"] != expected["type"]:
        entry["typeNote"] = f"type {now['type']}, commits suggest {expected['type']}"

    missing, unexpected = check_labels(entry, now)
    if missing:
        problems.append("label missing: " + ", ".join(missing))
        edit.extend(f'--add-label "{label}"' for label in missing if not label.startswith(("one of", "an ")))
    if unexpected:
        problems.append("label unexpected: " + ", ".join(unexpected))
        edit.extend(f'--remove-label "{label}"' for label in unexpected)
    if edit:
        fixes.append(f"gh issue edit {number} {repo_flag} " + " ".join(edit))

    project = ctx["project"]
    items = [item for item in now["projectItems"] if item["project"] == project["number"]]
    wanted = (DONE,) if expected["state"] == "CLOSED" else WORKING
    if not items:
        problems.append(f"not in project {project['number']}")
        fixes.append(f"gh project item-add {project['number']} --owner {ctx['owner']} --url {now['url']}"
                     f"  # then set Status {wanted[0]}")
    elif items[0]["status"] not in wanted:
        problems.append(f"project Status {items[0]['status']}, expected {' or '.join(wanted)}")
        fixes.append(f"gh project item-edit --id {items[0]['id']} --project-id {project['id']} "
                     f"--field-id {project['statusField']} "
                     f"--single-select-option-id {project['options'][wanted[0]]}")

    if entry["where"] == "branch":
        if ctx["branchName"] is not None:
            linked = ctx["branchName"] in now["branches"] or (ctx["branchPull"] in now["pullRequests"])
            if not linked:
                target = f"pull request {ctx['branchPull']} or branch {ctx['branchName']}" if ctx["branchPull"] \
                    else f"branch {ctx['branchName']}"
                problems.append(f"development: not linked to {target}")
                if ctx["branchPull"]:
                    fixes.append(f"python -I -X utf8 scripts/link_pr.py {ctx['branchPull']} {number} --apply")
                    ctx["linkTargets"][ctx["branchPull"]] = False
    else:
        merged = sorted({p["number"] for c in entry["commits"] if c["bucket"] != "branch"
                         for p in ctx["commitPulls"].get(c["sha"], [])})
        heads = {p["head"] for c in entry["commits"] for p in ctx["commitPulls"].get(c["sha"], [])}
        linked = set(merged) & set(now["pullRequests"]) or heads & set(now["branches"])
        if merged and not linked:
            problems.append("development: not linked to merged pull request "
                            + ", ".join(str(n) for n in merged))
            for pull in merged:
                ctx["linkTargets"][pull] = True
    return problems, fixes


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("repo")
    parser.add_argument("out")
    parser.add_argument("--since")
    parser.add_argument("--main", default="origin/main")
    parser.add_argument("--branch", default="HEAD")
    parser.add_argument("--gh-repo", default="dbunit/dbunit-extension")
    parser.add_argument("--project", type=int, default=5)
    parser.add_argument("--issue", type=int, nargs="+", default=[])
    parser.add_argument("--offline", action="store_true")
    args = parser.parse_args()

    since = args.since
    if not since:
        minors = [t for t in git(args.repo, "tag", "--list", "dbunit-*.0").split()
                  if version_of(t) and is_ancestor(args.repo, t, args.main)]
        since = max(minors, key=version_of)
    ranges, next_minor, ships_in = plan_ranges(args.repo, since, args.main, args.branch)

    issues = {}
    for spec in ranges:
        for commit in commits(args.repo, spec["range"]):
            for number in commit["refs"]:
                entry = issues.setdefault(number, {"number": number, "commits": [], "changes": []})
                entry["commits"].append({**commit, "bucket": spec["bucket"], "version": spec["version"]})

    in_scope_versions = {s["version"] for s in ranges}
    for ref, next_release in ((args.main, next_minor), (args.branch, ships_in)):
        for version, numbers in changes_xml(args.repo, ref).items():
            release = next_release if version.endswith("-SNAPSHOT") else version
            if release not in in_scope_versions:
                continue
            for number in numbers:
                entry = issues.setdefault(number, {"number": number, "commits": [], "changes": []})
                mark = f"{release}@{ref}"
                if mark not in entry["changes"]:
                    entry["changes"].append(mark)

    unreferenced = [n for n in args.issue if n not in issues]
    if args.issue:
        issues = {n: entry for n, entry in issues.items() if n in args.issue}

    for entry in issues.values():
        buckets = {c["bucket"] for c in entry["commits"]}
        versions = [version_of("dbunit-" + c["version"]) for c in entry["commits"]]
        delivered = [c for c in entry["commits"] if c["bucket"] != "branch"]
        if any(bucket.startswith("tag:") for bucket in buckets):
            where = "released"
        elif "main" in buckets:
            where = "main"
        elif "patch-branch" in buckets:
            where = "patch-branch"
        elif "branch" in buckets:
            where = "branch"
        else:
            where = "changes.xml only"
        entry["where"] = where
        entry["alsoOnBranch"] = where not in ("branch", "changes.xml only") and "branch" in buckets
        entry["expected"] = {
            "state": "OPEN" if where == "branch" else ("CLOSED" if delivered else None),
            "stateReason": "COMPLETED" if delivered else None,
            "milestone": vstr(min(versions)) if versions else None,
            "type": expected_type({c["type"] for c in (delivered or entry["commits"])}) if entry["commits"] else None,
        }
        labels = expected_labels(args.repo, entry["commits"])
        entry["labelsAnyOf"], entry["labelsRequired"], entry["labelsAllowed"] = labels

    result = {"since": since, "nextMinor": next_minor, "ranges": ranges, "issues": [],
              "milestones": [], "unreferencedClosed": [], "openInReleased": []}

    if not args.offline:
        owner = args.gh_repo.split("/")[0]
        branch_name = git(args.repo, "rev-parse", "--abbrev-ref", args.branch).strip()
        if branch_name in ("", "HEAD"):
            print(f"NOTE: --branch {args.branch} names no branch, so the branch's pull request and the "
                  f"Development links of its issues are not checked; pass the branch name.")
            branch_name = None
        ctx = {"gh_repo": args.gh_repo, "owner": owner, "branchName": branch_name,
               "branchPull": open_pull_for(args.gh_repo, branch_name) if branch_name else None,
               "project": fetch_project(owner, args.project), "linkTargets": {},
               "commitPulls": fetch_commit_pulls(args.gh_repo, [c["sha"] for e in issues.values()
                                                                for c in e["commits"] if c["bucket"] != "branch"])}
        result["context"] = {k: v for k, v in ctx.items() if k not in ("commitPulls", "linkTargets")}
        github = fetch_issues(args.gh_repo, list(issues))
        milestones = fetch_milestones(args.gh_repo)
        for number, entry in issues.items():
            now = github.get(number, {"kind": "missing"})
            entry["github"] = now
            if entry["where"] == "changes.xml only":
                entry["problems"], entry["fixes"] = ["in changes.xml, but no commit in scope references it"], []
                continue
            if now.get("state") == "CLOSED" and released_before(now.get("milestone"), since):
                entry["notes"] = [f"closed in earlier release {now['milestone']}: a follow-up or context reference"]
                entry["problems"], entry["fixes"] = [], []
                continue
            entry["problems"], entry["fixes"] = check_issue(entry, now, ctx)

        result["alerts"] = fetch_link_alerts(args.gh_repo, ctx["linkTargets"])
        referenced = set(issues)
        released = {s["version"] for s in ranges if s["bucket"].startswith("tag:")}
        in_scope = set() if args.issue else released | {next_minor, ships_in}
        for title in sorted(in_scope, key=lambda t: version_of("dbunit-" + t)):
            milestone = milestones.get(title)
            if not milestone:
                result["milestones"].append({"title": title, "problem": "no such milestone"})
                continue
            if title in released and milestone["state"] == "open":
                result["milestones"].append({"title": title, "number": milestone["number"],
                                             "problem": "still open, but its release is tagged",
                                             "fix": f"gh api -X PATCH repos/{args.gh_repo}/milestones/"
                                                    f"{milestone['number']} -f state=closed"})
            for row in milestone_issues(args.gh_repo, milestone["number"]):
                if row["number"] in referenced:
                    continue
                if row["state"] == "closed" and row["stateReason"] == "completed":
                    result["unreferencedClosed"].append({**row, "milestone": title})
                elif row["state"] == "open" and title in released:
                    result["openInReleased"].append({**row, "milestone": title})

    result["issues"] = [issues[n] for n in sorted(issues)]
    with open(args.out, "w", encoding="utf-8", newline="\n") as handle:
        json.dump(result, handle, indent=1)
        handle.write("\n")

    print(f"since {since}, next minor {next_minor}")
    for spec in ranges:
        print(f"  {spec['bucket']:<14} {spec['range']}  -> milestone {spec['version']}")
    if "context" in result:
        ctx = result["context"]
        print(f"  branch {ctx['branchName']}, open pull request {ctx['branchPull']}, "
              f"project {ctx['project']['number']} {ctx['project']['title']}")
    matching = 0
    for entry in result["issues"]:
        now = entry.get("github", {})
        flag = "; ".join(entry.get("problems", []))
        if not flag and entry.get("notes"):
            flag = "note: " + "; ".join(entry["notes"])
        if not flag and entry.get("typeNote"):
            flag = "note: " + entry["typeNote"]
        if not flag and "github" in entry:
            matching += 1
            continue
        state = f"{now.get('state', '?')}/{now.get('stateReason') or '-'} ms={now.get('milestone')}" if now else ""
        extra = " +branch" if entry["alsoOnBranch"] else ""
        recorded = "cx" if entry["changes"] else "--"
        print(f"#{entry['number']:<5} {entry['where']:<16}{extra:<8} {recorded} {state:<30} {flag}")
        if args.issue:
            for fix in entry.get("fixes", []):
                print(f"       {fix}")
    for number in unreferenced:
        print(f"#{number}: no commit or changes.xml action in scope references it")
    if "context" in result:
        print(f"{matching} of {len(result['issues'])} issues match")
    else:
        print(f"{len(result['issues'])} issues collected, not compared (offline)")
    for row in result["milestones"]:
        print(f"milestone {row['title']}: {row['problem']}")
    for alert in result.get("alerts", []):
        print(alert)
    for row in result["unreferencedClosed"]:
        print(f"#{row['number']} closed in {row['milestone']}, no commit references it: {row['title']}")
    for row in result["openInReleased"]:
        print(f"#{row['number']} open in released {row['milestone']}: {row['title']}")


if __name__ == "__main__":
    main()
