"""Link issues to an open pull request by adding "Closes #<n>" lines to its description.

Usage: python -I -X utf8 link_pr.py <pull request> <issue> [<issue> ...]
           [--gh-repo <owner/name>] [--apply]

Without --apply it only prints the description it would write. It refuses a
pull request that is not open or does not target the default branch, because
GitHub ignores closing keywords there. It keeps the description as it is and
appends a "Closes #<n>" line for each issue that no closing keyword of the
description names yet. GitHub then lists the pull request under the issue's
Development, and closes the issue when the pull request merges.

It prints an ALERT line when the pull request already has as many issues
linked by hand (from its Development sidebar, not by a closing keyword) as
GitHub allows, HAND_LINK_LIMIT. GitHub documents that limit for links made by
hand only; after --apply the script checks that every Closes line linked.
"""
import argparse
import json
import os
import re
import subprocess
import sys
import tempfile

KEYWORD = re.compile(r"(?i)\b(?:close[sd]?|fix(?:e[sd])?|resolve[sd]?)\s*:?\s+#(\d+)\b")
HAND_LINK_LIMIT = 10


def hand_links(body, linked):
    """Returns the linked issues that no closing keyword of the description names: those linked by hand."""
    named = {int(n) for n in KEYWORD.findall(body or "")}
    return sorted(set(linked) - named)


def limit_alert(pull, body, linked, merged):
    """Returns an ALERT line when a pull request has as many issues linked by hand as GitHub allows."""
    by_hand = hand_links(body, linked)
    if len(by_hand) < HAND_LINK_LIMIT:
        return None
    if merged:
        advice = "a link made on an issue page will fail; unlink one of them first, or leave the issue unlinked"
    else:
        advice = "link more issues with Closes lines (link_pr.py); GitHub documents the limit for links by hand only"
    return (f"ALERT: pull request {pull} has {len(by_hand)} issues linked by hand, GitHub's limit of "
            f"{HAND_LINK_LIMIT} ({', '.join(map(str, by_hand))}): {advice}")


def gh(*args):
    result = subprocess.run(["gh", *args], capture_output=True, text=True,
                            encoding="utf-8", errors="replace")
    if result.returncode != 0:
        sys.exit(f"gh {' '.join(args[:3])} failed: {result.stderr.strip()}")
    return result.stdout


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("pull", type=int)
    parser.add_argument("issues", type=int, nargs="+")
    parser.add_argument("--gh-repo", default="dbunit/dbunit-extension")
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()

    pull = json.loads(gh("pr", "view", str(args.pull), "-R", args.gh_repo,
                         "--json", "state,baseRefName,body,closingIssuesReferences"))
    default = gh("repo", "view", args.gh_repo, "--json", "defaultBranchRef",
                 "--jq", ".defaultBranchRef.name").strip()
    if pull["state"] != "OPEN":
        sys.exit(f"pull request {args.pull} is {pull['state']}; link it on the issue page instead")
    if pull["baseRefName"] != default:
        sys.exit(f"pull request {args.pull} targets {pull['baseRefName']}, not {default}: "
                 "GitHub ignores closing keywords there")

    body = (pull["body"] or "").replace("\r\n", "\n")
    named = {int(n) for n in KEYWORD.findall(body)}
    linked = {issue["number"] for issue in pull["closingIssuesReferences"]}
    alert = limit_alert(args.pull, body, linked, merged=False)
    if alert:
        print(alert)
    to_add = [n for n in dict.fromkeys(args.issues) if n not in named]
    if not to_add:
        print(f"every issue is already named by a closing keyword of pull request {args.pull}")
        return
    already = sorted(set(to_add) & linked)
    if already:
        print(f"linked by hand already, adding a keyword anyway: {', '.join(map(str, already))}")
    lines = "\n".join(f"Closes #{n}" for n in to_add)
    new_body = f"{body.rstrip()}\n\n{lines}\n" if body.strip() else f"{lines}\n"
    print(f"--- description of pull request {args.pull} {'to write' if not args.apply else 'written'} ---")
    print(new_body)
    if not args.apply:
        return
    handle, path = tempfile.mkstemp(suffix=".md")
    try:
        with os.fdopen(handle, "w", encoding="utf-8", newline="\n") as out:
            out.write(new_body)
        gh("pr", "edit", str(args.pull), "-R", args.gh_repo, "--body-file", path)
    finally:
        os.remove(path)
    after = json.loads(gh("pr", "view", str(args.pull), "-R", args.gh_repo, "--json", "closingIssuesReferences"))
    now = {issue["number"] for issue in after["closingIssuesReferences"]}
    missing = [n for n in to_add if n not in now]
    if missing:
        print(f"not yet listed as closing issues: {', '.join(map(str, missing))}; rerun issue_status.py to check")
    else:
        print("every issue is now linked")


if __name__ == "__main__":
    main()
