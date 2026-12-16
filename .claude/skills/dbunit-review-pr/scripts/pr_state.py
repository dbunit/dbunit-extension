"""Collects the GitHub state of a dbUnit pull request for a readiness check or a review.

usage: pr_state.py <repo dir> <pr number> [--gh-repo dbunit/dbunit-extension] [--json <out file>]

Read-only. It fetches the pull request head as refs/pr/<n> (never checking it out), and prints
the pull request's facts, the merge rules of its base branch, the latest deciding review of
each reviewer, every unresolved review thread, the issues it closes, its commits with their
authors, and whether the local branch of the same name holds the same tree.
"""
import json
import re
import subprocess
import sys

THREADS_QUERY = """
query($owner: String!, $name: String!, $number: Int!, $endCursor: String) {
  repository(owner: $owner, name: $name) {
    pullRequest(number: $number) {
      reviewThreads(first: 100, after: $endCursor) {
        pageInfo { hasNextPage endCursor }
        nodes {
          id isResolved isOutdated path line originalLine
          comments(first: 30) { totalCount nodes { author { login } body createdAt url } }
        }
      }
    }
  }
}
"""

ISSUES_QUERY = """
query($owner: String!, $name: String!, $number: Int!) {
  repository(owner: $owner, name: $name) {
    pullRequest(number: $number) {
      closingIssuesReferences(first: 50) { nodes { number title state } }
    }
  }
}
"""


def run(args, check=True):
    out = subprocess.run(args, capture_output=True)
    if check and out.returncode != 0:
        raise RuntimeError(" ".join(args[:3]) + ": " + out.stderr.decode("utf-8", "replace").strip())
    return out.stdout.decode("utf-8", "replace")


def summary_line(body):
    """Returns the first line of a review comment that reads as text, without badges, markup or emoji."""
    text = re.sub(r"!\[[^\]]*\]\([^)]*\)", "", body.replace("\r", ""))
    text = re.sub(r"<[^>]+>", "", text)
    for line in text.split("\n"):
        if "|" in line:
            continue
        plain = re.sub(r"[*_`|#>\[\]]", "", line).strip()
        if len(re.findall(r"[A-Za-z]{2,}", plain)) >= 4:
            return plain[:110]
    return text.strip().split("\n")[0][:110]


def graphql_pages(query, owner, name, number):
    text = run(["gh", "api", "graphql", "--paginate", "-f", f"query={query}", "-F", f"owner={owner}",
                "-F", f"name={name}", "-F", f"number={number}",
                "--jq", ".data.repository.pullRequest.reviewThreads.nodes[]"])
    return [json.loads(line) for line in text.splitlines() if line.strip()]


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 2
    repo, number = argv[0], argv[1].lstrip("#")
    gh_repo = argv[argv.index("--gh-repo") + 1] if "--gh-repo" in argv else "dbunit/dbunit-extension"
    owner, name = gh_repo.split("/")
    pr = json.loads(run(["gh", "pr", "view", number, "-R", gh_repo, "--json",
                         "number,title,author,state,isDraft,baseRefName,headRefName,headRefOid,headRepositoryOwner,"
                         "mergeStateStatus,mergeable,reviewDecision,reviews,commits,body,url,statusCheckRollup"]))
    print(f"{pr['number']}: {pr['title']}")
    print(f"{pr['url']}")
    print(f"author {pr['author']['login']}, {pr['state']}{' draft' if pr['isDraft'] else ''}, "
          f"{pr['headRepositoryOwner']['login']}:{pr['headRefName']} -> {pr['baseRefName']}, head {pr['headRefOid'][:9]}")
    print(f"merge state {pr['mergeStateStatus']}, mergeable {pr['mergeable']}, "
          f"review decision {pr['reviewDecision'] or 'none'}")

    ref = f"refs/pr/{number}"
    fetched = subprocess.run(["git", "-C", repo, "fetch", "-q", "--no-prune", "origin", f"+refs/pull/{number}/head:{ref}"],
                             capture_output=True).returncode == 0
    base_ref = f"origin/{pr['baseRefName']}"
    run(["git", "-C", repo, "fetch", "-q", "--no-prune", "origin", pr["baseRefName"]], check=False)
    if fetched:
        merge_base = run(["git", "-C", repo, "merge-base", base_ref, ref], check=False).strip()
        print(f"fetched as {ref}; base for reviews and checks: {merge_base[:9]} ({base_ref})")
        local = run(["git", "-C", repo, "rev-parse", "--verify", "-q", pr["headRefName"]], check=False).strip()
        if local:
            same_tree = run(["git", "-C", repo, "rev-parse", f"{local}^{{tree}}"]).strip() == \
                run(["git", "-C", repo, "rev-parse", f"{ref}^{{tree}}"]).strip()
            if local == pr["headRefOid"]:
                print(f"local {pr['headRefName']} is the pull request head")
            elif same_tree:
                print(f"local {pr['headRefName']} ({local[:9]}) has the same tree as the head: rewritten, not pushed")
            else:
                ahead = run(["git", "-C", repo, "rev-list", "--count", f"{ref}..{local}"]).strip()
                print(f"local {pr['headRefName']} ({local[:9]}) differs from the head: {ahead} of its commits are "
                      f"not in the head (rewritten or new, not pushed); a review of the head does not cover them")
    else:
        print(f"could not fetch pull/{number}/head")

    protection = json.loads(run(["gh", "api", f"repos/{gh_repo}/branches/{pr['baseRefName']}/protection"],
                                check=False) or "{}")
    settings = json.loads(run(["gh", "api", f"repos/{gh_repo}", "--jq",
                               "{allow_rebase_merge, allow_squash_merge, allow_merge_commit}"]))
    if protection.get("url"):
        reviews_needed = (protection.get("required_pull_request_reviews") or {}).get("required_approving_review_count", 0)
        status_checks = protection.get("required_status_checks") or {}
        checks = status_checks.get("contexts") or []
        print(f"rules of {pr['baseRefName']}: {reviews_needed} approvals, "
              f"conversation resolution {'required' if (protection.get('required_conversation_resolution') or {}).get('enabled') else 'not required'}, "
              f"linear history {'required' if (protection.get('required_linear_history') or {}).get('enabled') else 'not required'}, "
              f"required checks: {', '.join(checks) or 'none'}, "
              f"up-to-date branch {'required' if status_checks.get('strict') else 'not required'}")
    else:
        print(f"rules of {pr['baseRefName']}: no branch protection readable (none, or no admin rights)")
    methods = [m for m, key in (("rebase", "allow_rebase_merge"), ("squash", "allow_squash_merge"),
                                ("merge commit", "allow_merge_commit")) if settings.get(key)]
    print(f"merge methods allowed: {', '.join(methods)}")

    print("\n== checks")
    failing = skipped = 0
    for check in pr["statusCheckRollup"] or []:
        state = check.get("conclusion") or check.get("state") or check.get("status")
        if state == "SKIPPED":
            skipped += 1
        elif state not in ("SUCCESS", "NEUTRAL"):
            failing += 1
            print(f"  {state}: {check.get('workflowName', '')} {check.get('name') or check.get('context')}")
    print(f"  {len(pr['statusCheckRollup'] or [])} checks, {failing} not green, {skipped} skipped" if pr["statusCheckRollup"] else "  none")

    print("\n== reviews (latest deciding review per reviewer; a later comment does not clear it)")
    latest, commented = {}, {}
    for review in pr["reviews"]:
        login = review["author"]["login"]
        if review["state"] in ("APPROVED", "CHANGES_REQUESTED", "DISMISSED"):
            latest[login] = review
        elif review["state"] == "COMMENTED":
            commented[login] = review
    for login in sorted(set(latest) | set(commented)):
        decided = latest.get(login)
        state = f"{decided['state']} {decided['submittedAt'][:10]}" if decided else "no deciding review"
        last_comment = f", last comment {commented[login]['submittedAt'][:10]}" if login in commented else ""
        print(f"  {login}: {state}{last_comment}")
    if not latest and not commented:
        print("  none")
    for login, review in latest.items():
        if review["state"] == "CHANGES_REQUESTED":
            print(f"  CHANGES REQUESTED by {login} still stands")

    print("\n== review threads")
    threads = graphql_pages(THREADS_QUERY, owner, name, number)
    open_threads = [t for t in threads if not t["isResolved"]]
    print(f"  {len(threads)} threads, {len(open_threads)} unresolved")
    for thread in open_threads:
        first = thread["comments"]["nodes"][0] if thread["comments"]["nodes"] else {}
        last = thread["comments"]["nodes"][-1] if thread["comments"]["nodes"] else {}
        where = f"{thread['path']}:{thread['line'] or thread['originalLine']}"
        flags = " outdated" if thread["isOutdated"] else ""
        body = summary_line(first.get("body") or "")
        print(f"  - {where}{flags} ({(first.get('author') or {}).get('login', '?')}, "
              f"{thread['comments']['totalCount']} comments, last by {(last.get('author') or {}).get('login', '?')})")
        print(f"    {body}")
        print(f"    {first.get('url', '')}  thread {thread['id']}")

    print("\n== issues it closes")
    issues = json.loads(run(["gh", "api", "graphql", "-f", f"query={ISSUES_QUERY}", "-F", f"owner={owner}",
                             "-F", f"name={name}", "-F", f"number={number}", "--jq",
                             ".data.repository.pullRequest.closingIssuesReferences.nodes"]))
    for issue in issues:
        print(f"  {issue['number']} {issue['state']} {issue['title'][:90]}")
    if not issues:
        print("  none")

    print("\n== commits")
    if fetched and merge_base:
        log = run(["git", "-C", repo, "log", "--format=%h%x09%an%x09%s", f"{merge_base}..{ref}"]).splitlines()
        authors = {}
        for line in log:
            author = line.split("\t")[1]
            authors[author] = authors.get(author, 0) + 1
        print(f"  {len(log)} commits; authors: " + ", ".join(f"{a} ({n})" for a, n in sorted(authors.items())))
        for line in log:
            sha, _, subject = line.split("\t", 2)
            if subject.startswith(("fixup! ", "amend! ", "squash! ")):
                print(f"  leftover: {sha} {subject[:80]}")
    else:
        print(f"  {len(pr['commits'])} commits (GitHub lists at most 100)")

    if "--json" in argv:
        with open(argv[argv.index("--json") + 1], "w", encoding="utf-8") as f:
            json.dump({"pr": pr, "threads": threads, "closing_issues": issues, "protection": protection}, f, indent=1)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
