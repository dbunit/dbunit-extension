"""Collects the review feedback of a dbUnit pull request, ready to triage and fix.

usage: review_feedback.py <repo dir> <pr number> [--all] [--out <dir>] [--gh-repo dbunit/dbunit-extension]

Read-only on GitHub. It fetches the pull request head as refs/pr/<n> and prints, with every
page fetched:
* each unresolved review thread (with --all, the resolved ones too): its comments in order, the
  reviewer's own severity label when a bot gives one, whether it is outdated, and the commit of
  the pull request that last changed the line at the head, which a fix is a fixup! of;
* each review's summary text, where bots such as Sourcery and CodeRabbit put findings that are
  not on a line;
* the pull request's conversation comments.
With --out it writes feedback.json and replies.md, a reply draft with one section per thread for
post_replies.py.
"""
import json
import os
import re
import subprocess
import sys

THREADS_QUERY = """
query($owner: String!, $name: String!, $number: Int!, $endCursor: String) {
  repository(owner: $owner, name: $name) {
    pullRequest(number: $number) {
      reviewThreads(first: 50, after: $endCursor) {
        pageInfo { hasNextPage endCursor }
        nodes {
          id isResolved isOutdated path line originalLine startLine diffSide
          resolvedBy { login }
          comments(first: 50) {
            nodes {
              databaseId author { __typename login } body createdAt url
              originalCommit { oid } diffHunk
            }
          }
        }
      }
    }
  }
}
"""

KNOWN_BOTS = ("sourcery-ai", "coderabbitai", "chatgpt-codex-connector", "copilot-pull-request-reviewer",
              "github-actions", "dependabot")


def run(args, check=True):
    out = subprocess.run(args, capture_output=True)
    if check and out.returncode != 0:
        raise RuntimeError(" ".join(args[:3]) + ": " + out.stderr.decode("utf-8", "replace").strip())
    return out.stdout.decode("utf-8", "replace")


def git(repo, *args, check=False):
    return run(["git", "-C", repo, *args], check=check).strip()


def is_bot(author):
    if not author:
        return True
    return author.get("__typename") == "Bot" or author["login"].removesuffix("[bot]") in KNOWN_BOTS


def severity(body):
    """Returns the reviewer's own severity label, when a bot writes one."""
    codex = re.search(r"\bP(\d) Badge", body)
    if codex:
        return f"P{codex.group(1)}"
    rabbit = re.search(r"(Critical|Major|Minor|Trivial)\b", body.split("\n", 3)[0] if body else "")
    if rabbit:
        return rabbit.group(1)
    sourcery = re.match(r"\s*\**(issue|suggestion|nitpick|question|praise)\s*(\(([^)]*)\))?", body or "")
    if sourcery:
        return sourcery.group(1) + (f" ({sourcery.group(3)})" if sourcery.group(3) else "")
    return ""


NOISE_SUMMARY = re.compile(r"prompt for|ai agent|review (details|info)|configuration|additional context|learnings|"
                           r"files (selected|ignored|processed)|path-based|commits|individual comments|"
                           r"reviewed by|walkthrough|sequence diagram|estimated code review|poem|tips",
                           re.I)
INNERMOST_DETAILS = re.compile(r"<details>((?:(?!<details>).)*?)</details>", re.S)
NOISE_LINE = re.compile(r"^\s*(Useful\? React with|Help me be more useful|Thanks for using|.*Sourcery is free|"
                        r"- \[(X|Mastodon|LinkedIn|Facebook)\]\(|<sub>.*(Sourcery|CodeRabbit)).*$", re.M)


def unwrap_details(text):
    """Keeps the findings inside collapsed blocks and drops the blocks that hold only tooling text."""
    while True:
        match = INNERMOST_DETAILS.search(text)
        if not match:
            return text
        inner = match.group(1)
        summary = re.search(r"<summary>(.*?)</summary>", inner, re.S)
        title = re.sub(r"<[^>]+>", "", summary.group(1)).strip() if summary else ""
        body = inner[summary.end():] if summary else inner
        replacement = "" if NOISE_SUMMARY.search(title) else f"\n[{title}]\n{body}\n"
        text = text[:match.start()] + replacement + text[match.end():]


def plain(body, limit):
    text = re.sub(r"!\[[^\]]*\]\([^)]*\)", "", (body or "").replace("\r", ""))
    text = re.sub(r"<!--.*?-->", "", text, flags=re.S)
    text = unwrap_details(text)
    text = NOISE_LINE.sub("", text)
    text = re.sub(r"</?(sub|sup|summary|p|br|b|i|blockquote|details)\s*/?>", "", text)
    text = re.sub(r"(?m)^\s*(\*\*\*|---)\s*$", "", text)
    text = re.sub(r"\n{3,}", "\n\n", text).strip()
    return text if len(text) <= limit else text[:limit] + " [...]"


def owner_commit(repo, ref, merge_base, path, line):
    """Returns (sha, author, subject, in pull request) of the commit that last changed the line at the head."""
    blame = git(repo, "blame", "--porcelain", "-L", f"{line},{line}", ref, "--", path)
    if not blame:
        return None
    sha = blame.split()[0]
    in_pr = subprocess.run(["git", "-C", repo, "merge-base", "--is-ancestor", merge_base, sha],
                           capture_output=True).returncode == 0 and sha != merge_base
    info = git(repo, "log", "-1", "--format=%h%x09%an%x09%s", sha).split("\t")
    return info[0], info[1], info[2], in_pr


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 2
    repo, number = argv[0], argv[1].lstrip("#")
    gh_repo = argv[argv.index("--gh-repo") + 1] if "--gh-repo" in argv else "dbunit/dbunit-extension"
    out_dir = argv[argv.index("--out") + 1] if "--out" in argv else None
    show_all = "--all" in argv
    owner, name = gh_repo.split("/")

    pr = json.loads(run(["gh", "pr", "view", number, "-R", gh_repo, "--json",
                         "number,title,author,state,baseRefName,headRefName,headRefOid,url"]))
    ref = f"refs/pr/{number}"
    # fetch.prune=true deletes a ref fetched by an abbreviated refspec: qualify it, and do not prune.
    git(repo, "fetch", "-q", "--no-prune", "origin", f"+refs/pull/{number}/head:{ref}", check=True)
    git(repo, "fetch", "-q", "--no-prune", "origin", pr["baseRefName"])
    merge_base = git(repo, "merge-base", f"origin/{pr['baseRefName']}", ref, check=True)
    print(f"{pr['number']}: {pr['title']}  ({pr['state']}, author {pr['author']['login']})")
    print(f"head {pr['headRefOid'][:9]} as {ref}, merge base {merge_base[:9]}")
    local = git(repo, "rev-parse", "--verify", "-q", pr["headRefName"])
    if local and local != pr["headRefOid"]:
        print(f"NOTE local {pr['headRefName']} is {local[:9]}, not the head: the threads below are about the "
              f"head; read the code at the local branch before fixing")

    threads = [json.loads(line) for line in run(
        ["gh", "api", "graphql", "--paginate", "-f", f"query={THREADS_QUERY}", "-F", f"owner={owner}",
         "-F", f"name={name}", "-F", f"number={number}",
         "--jq", ".data.repository.pullRequest.reviewThreads.nodes[]"]).splitlines() if line.strip()]
    shown = [t for t in threads if show_all or not t["isResolved"]]
    print(f"\n== review threads: {len(threads)}, {sum(not t['isResolved'] for t in threads)} unresolved")
    for index, thread in enumerate(shown, 1):
        comments = thread["comments"]["nodes"]
        first = comments[0] if comments else {}
        line = thread["line"] or thread["originalLine"]
        state = "RESOLVED by " + (thread.get("resolvedBy") or {}).get("login", "?") if thread["isResolved"] \
            else "unresolved"
        flags = [state]
        if thread["isOutdated"]:
            flags.append("outdated: the line changed since the comment; read the code at the head")
        label = severity(first.get("body", ""))
        if label:
            flags.append(f"reviewer label {label}")
        print(f"\n[T{index}] {thread['path']}:{line}  {'; '.join(flags)}")
        print(f"     thread {thread['id']}  {first.get('url', '')}")
        if thread.get("diffSide") == "LEFT":
            print("     on a removed line: the base file holds it, no commit of the head owns it")
        elif thread["line"]:
            owner_info = owner_commit(repo, ref, merge_base, thread["path"], thread["line"])
            if owner_info:
                sha, author, subject, in_pr = owner_info
                where = "in this pull request" if in_pr else "on the base, not in this pull request"
                print(f"     line last changed by {sha} {author} | {subject[:70]} ({where})")
                thread["owner"] = {"sha": sha, "author": author, "subject": subject, "in_pr": in_pr}
        for comment in comments:
            who = (comment.get("author") or {}).get("login", "?")
            kind = "bot" if is_bot(comment.get("author")) else "person"
            print(f"     --- {who} ({kind}) {comment['createdAt'][:10]}")
            for text_line in plain(comment["body"], 1500).split("\n"):
                print(f"     {text_line}")

    reviews = json.loads(run(["gh", "api", "--paginate", "--slurp", f"repos/{gh_repo}/pulls/{number}/reviews"]))
    reviews = [r for page in reviews for r in page if (r.get("body") or "").strip()]
    print(f"\n== review summaries with text: {len(reviews)}")
    for review in reviews:
        print(f"--- {review['user']['login']} {review['state']} {review['submitted_at'][:10]}  {review['html_url']}")
        for text_line in plain(review["body"], 12000).split("\n"):
            print(f"    {text_line}")

    conversation = json.loads(run(["gh", "api", "--paginate", "--slurp", f"repos/{gh_repo}/issues/{number}/comments"]))
    conversation = [c for page in conversation for c in page]
    print(f"\n== conversation comments: {len(conversation)}")
    for comment in conversation:
        print(f"--- {comment['user']['login']} {comment['created_at'][:10]}  {comment['html_url']}")
        for text_line in plain(comment["body"], 1500).split("\n"):
            print(f"    {text_line}")

    if out_dir:
        os.makedirs(out_dir, exist_ok=True)
        with open(os.path.join(out_dir, "feedback.json"), "w", encoding="utf-8") as f:
            json.dump({"pr": pr, "merge_base": merge_base, "threads": threads, "reviews": reviews,
                       "conversation": conversation}, f, indent=1)
        drafts = os.path.join(out_dir, "replies.md")
        existing = ""
        if os.path.exists(drafts):
            with open(drafts, encoding="utf-8") as f:
                existing = f.read()
        unresolved = [t for t in threads if not t["isResolved"]]
        new = [(i, t) for i, t in enumerate(unresolved, 1) if f"## {t['id']}" not in existing]
        with open(drafts, "a", encoding="utf-8") as f:
            if not existing:
                f.write(f"# Replies for pull request {number}. One section per thread; post_replies.py posts\n"
                        "# the sections whose body is not empty. `resolve: yes` resolves the thread after the\n"
                        "# reply. A `## pr` section is posted as one conversation comment. A line starting\n"
                        "# with # before a section's text is a note and is not posted.\n")
            for index, thread in new:
                f.write(f"\n## {thread['id']}\n# T{index} {thread['path']}:"
                        f"{thread['line'] or thread['originalLine']}\nresolve: no\n\n")
        print(f"\n{'wrote' if not existing else 'updated'} {drafts}: {len(new)} new thread sections")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
