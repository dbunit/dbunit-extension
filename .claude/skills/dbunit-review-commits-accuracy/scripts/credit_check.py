"""Checks whom a dbUnit branch credits for each change it records in changes.xml.

usage: python -I -X utf8 credit_check.py <repo> <base> <head> [--gh-repo dbunit/dbunit-extension]
                                         [--offline] [--committers <login>,<login>]

Each changes.xml action whose <action> line a commit of base..head wrote has an owning commit: the
commit that wrote that line when its message has a Refs line for the action's issue, else the
oldest commit of the range that has one. The second case is an action placed in a later commit's
fixup! so that it lands at the bottom of the list. The maintainer's rules:
* due-to is the GitHub login of whoever made the change: the author of the owning commit.
* dev is the committer who brought the change in: the author's own login when the author can push
  to the repository (a committer, such as jacobjdev), else the login of whoever committed it.
* The issue the action names is assigned to the logins its actions credit with due-to.
* A commit that an AI agent wrote (author Claude) is credited to whoever committed it.
* An action of the Dependabot changelog workflow (dev="dependabot") that a bot's commit wrote keeps
  the format its generator writes, and is not checked.

A login comes from a users.noreply.github.com address, else from the <id> of the pom.xml
<developer> whose <name> is the git name. A name with neither is reported as unknown.

Run it on the history as it lands (after the autosquash, or on dryrun-squash): a fixup! commit owns
the lines it changes until it is squashed. --offline skips the GitHub queries: it does not check
the assignees, and as it cannot tell a committer from a contributor, it accepts either the author's
or the committer's login as dev. --committers names the logins that can push, instead of asking
GitHub. It prints one line per problem with its fix and exits 1 when there is one.
"""
import json
import re
import subprocess
import sys

CHANGES = "src/changes/changes.xml"
AI_AUTHORS = ("Claude",)
BOT_DEV = "dependabot"
PUSH = ("admin", "maintain", "write")


def git(repo, *args):
    return subprocess.run(["git", "-C", repo, *args], capture_output=True, text=True,
                          encoding="utf-8", check=True).stdout


def gh(*args):
    r = subprocess.run(["gh", *args], capture_output=True, text=True, encoding="utf-8")
    return r.stdout if r.returncode == 0 else None


def developers(repo, head):
    pom = git(repo, "show", f"{head}:pom.xml")
    found = {}
    for block in re.findall(r"<developer>(.*?)</developer>", pom, re.S):
        dev_id = re.search(r"<id>\s*(.*?)\s*</id>", block)
        name = re.search(r"<name>\s*(.*?)\s*</name>", block)
        if dev_id and name:
            found[name.group(1)] = dev_id.group(1)
    return found


def login_of(name, email, devs):
    m = re.match(r"(?:\d+\+)?([^@]+)@users\.noreply\.github\.com$", email)
    if m:
        return m.group(1)
    return devs.get(name)


def refs_by_commit(repo, base, head):
    """Maps each commit of the range, oldest first, to the issue numbers of its Refs lines."""
    out = git(repo, "log", "--reverse", "-z", "--format=%H%x1f%B", f"{base}..{head}")
    result = {}
    for entry in out.split("\x00"):
        if "\x1f" in entry:
            sha, body = entry.strip("\n").split("\x1f", 1)
            result[sha] = set(re.findall(r"(?m)^Refs:\s*#?(\d+)\s*$", body))
    return result


def written_actions(repo, base, head):
    """Maps the line number of each <action> line written by base..head to (commit, line)."""
    blame = git(repo, "blame", "--porcelain", f"{base}..{head}", "--", CHANGES)
    result, commit, line_no = {}, None, None
    boundary = set()
    for line in blame.splitlines():
        m = re.match(r"^([0-9a-f]{40}) \d+ (\d+)", line)
        if m:
            commit, line_no = m.group(1), int(m.group(2))
        elif line == "boundary":
            boundary.add(commit)
        elif line.startswith("\t") and "<action " in line and commit not in boundary:
            result[line_no] = (commit, line[1:])
    return result


def owner_of(writer, issue, refs):
    if issue is None or issue in refs.get(writer, ()):
        return writer
    return next((sha for sha, issues in refs.items() if issue in issues), writer)


def main(argv):
    offline = "--offline" in argv
    gh_repo = "dbunit/dbunit-extension"
    committers = None
    args = []
    rest = iter(argv)
    for a in rest:
        if a == "--gh-repo":
            gh_repo = next(rest)
        elif a == "--committers":
            committers = set(next(rest).split(","))
        elif not a.startswith("--"):
            args.append(a)
    if len(args) != 3:
        print(__doc__)
        return 2
    repo, base, head = args
    devs = developers(repo, head)
    refs = refs_by_commit(repo, base, head)
    actions = written_actions(repo, base, head)
    rights = {}
    problems = 0
    credited = {}
    for line_no, (writer, text) in sorted(actions.items()):
        attrs = dict(re.findall(r'([\w-]+)="([^"]*)"', text))
        sha = owner_of(writer, attrs.get("issue"), refs)
        an, ae, cn, ce = git(repo, "show", "-s", "--format=%an%x00%ae%x00%cn%x00%ce", sha).strip().split("\x00")
        if attrs.get("dev") == BOT_DEV and an.endswith("[bot]"):
            continue
        if an in AI_AUTHORS:
            an, ae = cn, ce
        author = login_of(an, ae, devs)
        committer = login_of(cn, ce, devs)
        placed = "" if sha == writer else f", placed by {writer[:9]}"
        where = f"{CHANGES}:{line_no} issue={attrs.get('issue', '?')} (owner {sha[:9]} {an}{placed})"
        if author is None:
            print(f"UNKNOWN  {where}: no login for '{an}' <{ae}>; check dev and due-to by hand")
            problems += 1
            continue
        brought_in = committer or author
        if committers is not None:
            want_dev = {author} if author in committers else {brought_in}
        elif offline:
            want_dev = {author, brought_in}
        else:
            if author not in rights:
                out = gh("api", f"repos/{gh_repo}/collaborators/{author}/permission", "--jq", ".permission")
                rights[author] = (out or "").strip()
            want_dev = {author} if rights[author] in PUSH else {brought_in}
        wrong = []
        if attrs.get("due-to") != author:
            wrong.append(f"due-to {attrs.get('due-to')}, expected {author}")
        if attrs.get("dev") not in want_dev:
            wrong.append(f"dev {attrs.get('dev')}, expected {' or '.join(sorted(want_dev))}")
        if wrong:
            print(f"CREDIT   {where}: {'; '.join(wrong)}; fix in a fixup! of {writer[:9]}")
            problems += 1
        if attrs.get("issue"):
            credited.setdefault(attrs["issue"], set()).add(author)
    if not offline:
        for issue, logins in sorted(credited.items(), key=lambda kv: int(kv[0])):
            out = gh("issue", "view", issue, "-R", gh_repo, "--json", "assignees")
            if out is None:
                print(f"UNKNOWN  issue {issue}: GitHub did not answer")
                problems += 1
                continue
            now = {a["login"] for a in json.loads(out)["assignees"]}
            if now != logins:
                edit = [f"--add-assignee {x}" for x in sorted(logins - now)]
                edit += [f"--remove-assignee {x}" for x in sorted(now - logins)]
                print(f"ASSIGNEE issue {issue}: {', '.join(sorted(now)) or 'none'}, expected "
                      f"{', '.join(sorted(logins))}: gh issue edit {issue} -R {gh_repo} {' '.join(edit)}")
                problems += 1
    print(f"{problems} problem(s); actions checked: {len(actions)}, issues: {len(credited)}")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
