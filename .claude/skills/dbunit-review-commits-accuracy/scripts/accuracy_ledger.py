"""Keeps the record of which commits and changes.xml actions have passed an accuracy review.

usage: accuracy_ledger.py status <repo> <base> <head> <ledger>
       accuracy_ledger.py record <repo> <base> <head> <ledger> <item>...

A commit is recorded by its patch id and a hash of its message, and an action by a hash of its
element, never by a SHA, so a record survives a rebase or an autosquash that leaves both as they
were. A recorded action is unchecked again while a commit that names its issue is unchecked,
because that commit may have made the action untrue.

A release element whose actions or description the range adds or changes is an item too (d1, d2),
recorded by a hash of its version, its description and all its actions. It is unchecked again
whenever an action of the release is added or reworded or its description changes, so that its
description is judged again against all of the release's actions.

status lists every commit and every action the range adds or changes, and exits 1 when one is
unchecked or a fixup!, amend! or squash! commit is left. record takes the item names status
prints (c1, c4-c9, a2, d1) or all, and appends them to the ledger. It refuses a range with a
leftover commit, whose commits are not the ones that will land.
"""
import hashlib
import re
import subprocess
import sys
from collections import Counter

CHANGES_XML = "src/changes/changes.xml"
ACTION_RE = re.compile(r"<action\b(?:[^>]*?/>|.*?</action>)", re.S)
RELEASE_RE = re.compile(r"<release\b([^>]*)>(.*?)</release>", re.S)
ATTRIBUTE_RE = re.compile(r'([\w-]+)="([^"]*)"')
COMMENT_RE = re.compile(r"<!--.*?-->", re.S)
LEFTOVER = ("fixup! ", "amend! ", "squash! ")


def git(repo, *args, data=None):
    run = subprocess.run(["git", "-C", repo, *args], input=data, capture_output=True, check=True)
    return run.stdout


def text(repo, *args):
    return git(repo, *args).decode("utf-8", "replace")


def digest(value):
    return hashlib.sha256(value.encode("utf-8")).hexdigest()[:20]


def commit_key(repo, sha, message):
    patch = git(repo, "show", "--format=commit %H", "--no-renames", "--no-color", "--no-ext-diff", sha)
    out = git(repo, "patch-id", "--stable", data=patch).decode().split()
    patch_id = out[0] if out else "empty"
    return f"commit\t{patch_id}\t{digest(message.rstrip())}"


def commits(repo, base, head):
    raw = text(repo, "log", "--reverse", "--format=%H%x1f%B%x1e", f"{base}..{head}")
    result = []
    for record in raw.split("\x1e"):
        record = record.strip("\n")
        if not record:
            continue
        sha, message = record.split("\x1f", 1)
        message = message.replace("\r\n", "\n")
        result.append({
            "sha": sha,
            "subject": message.split("\n", 1)[0],
            "issues": set(re.findall(r"^Refs: (\d+)\s*$", message, re.M)),
            "key": commit_key(repo, sha, message),
        })
    return result


def changes_content(repo, ref):
    """Returns changes.xml at the ref with its comments blanked out, line numbers kept."""
    try:
        content = text(repo, "show", f"{ref}:{CHANGES_XML}").replace("\r\n", "\n")
    except subprocess.CalledProcessError:
        return ""
    return COMMENT_RE.sub(lambda m: "\n" * m.group(0).count("\n"), content)


def actions(repo, ref):
    """Returns (normalized element, first line, last line) for each action at the ref."""
    content = changes_content(repo, ref)
    result = []
    for match in ACTION_RE.finditer(content):
        first = content.count("\n", 0, match.start()) + 1
        last = first + match.group(0).count("\n")
        result.append((" ".join(match.group(0).split()), first, last))
    return result


def releases(repo, ref):
    """Returns (key, version, description, action count, first line) for each release at the ref."""
    content = changes_content(repo, ref)
    result = []
    for match in RELEASE_RE.finditer(content):
        attributes = dict(ATTRIBUTE_RE.findall(match.group(1)))
        version = attributes.get("version", "")
        description = attributes.get("description", "")
        elements = [" ".join(element.split()) for element in ACTION_RE.findall(match.group(2))]
        key = f"release\t{digest(chr(31).join([version, description, *elements]))}"
        first = content.count("\n", 0, match.start()) + 1
        result.append((key, version, description, len(elements), first))
    return result


def owners(repo, base, head, first, last):
    """Returns the SHAs of the range's commits that own a line of the span."""
    blame = text(repo, "blame", "--porcelain", f"-L{first},{last}", f"{base}..{head}", "--", CHANGES_XML)
    found = re.findall(r"^([0-9a-f]{40}) \d+ \d+", blame, re.M)
    in_range = set(text(repo, "rev-list", f"{base}..{head}").split())
    return [sha for sha in dict.fromkeys(found) if sha in in_range]


def collect(repo, base, head, ledger):
    try:
        with open(ledger, encoding="utf-8") as stream:
            recorded = {line.rstrip("\r\n") for line in stream}
    except FileNotFoundError:
        recorded = set()
    items = []
    unchecked_issues = set()
    for number, commit in enumerate(commits(repo, base, head), 1):
        checked = commit["key"] in recorded
        if not checked:
            unchecked_issues |= commit["issues"]
        leftover = commit["subject"].startswith(LEFTOVER)
        items.append({"name": f"c{number}", "key": commit["key"], "checked": checked,
                      "leftover": leftover, "label": f"{commit['sha'][:9]} {commit['subject']}"})
    old = Counter(element for element, _, _ in actions(repo, base))
    number = 0
    for element, first, last in actions(repo, head):
        if old[element] > 0:
            old[element] -= 1
            continue
        number += 1
        key = f"action\t{digest(element)}"
        issue = re.search(r'\bissue="(\d+)"', element)
        checked = key in recorded and not (issue and issue.group(1) in unchecked_issues)
        shas = " ".join(sha[:9] for sha in owners(repo, base, head, first, last))
        items.append({"name": f"a{number}", "key": key, "checked": checked, "leftover": False,
                      "label": f"{CHANGES_XML}:{first} owners [{shas}] {element}"})
    removed = [element for element, count in old.items() for _ in range(count)]
    old_releases = Counter(key for key, _, _, _, _ in releases(repo, base))
    number = 0
    for key, version, description, count, first in releases(repo, head):
        if old_releases[key] > 0:
            old_releases[key] -= 1
            continue
        number += 1
        items.append({"name": f"d{number}", "key": key, "checked": key in recorded, "leftover": False,
                      "label": f'{CHANGES_XML}:{first} release version="{version}" ({count} actions): '
                               f'does description="{description}" still sum up its themes?'})
    return items, removed


def status(repo, base, head, ledger):
    items, removed = collect(repo, base, head, ledger)
    for item in items:
        state = "checked" if item["checked"] else "UNCHECKED"
        note = " (leftover)" if item["leftover"] else ""
        print(f"{item['name']}\t{state}{note}\t{item['label']}")
    for element in removed:
        print(f"-\tREMOVED OR REWORDED action of the base\t{element}")
    unchecked = sum(not item["checked"] for item in items)
    leftovers = sum(item["leftover"] for item in items)
    print(f"{len(items)} items, {unchecked} unchecked, {leftovers} leftover commits")
    return 1 if unchecked or leftovers else 0


def selected(items, names):
    if names == ["all"]:
        return items
    wanted = []
    for name in names:
        span = re.fullmatch(r"([cad])(\d+)(?:-\1(\d+))?", name)
        if not span:
            sys.exit(f"not an item name: {name}")
        kind, first, last = span.group(1), int(span.group(2)), int(span.group(3) or span.group(2))
        wanted += [f"{kind}{n}" for n in range(first, last + 1)]
    by_name = {item["name"]: item for item in items}
    missing = [name for name in wanted if name not in by_name]
    if missing:
        sys.exit(f"no such item: {' '.join(missing)}")
    return [by_name[name] for name in wanted]


def record(repo, base, head, ledger, names):
    items, _ = collect(repo, base, head, ledger)
    if any(item["leftover"] for item in items):
        sys.exit("the range has leftover commits: record on the dryrun-squash history")
    chosen = selected(items, names)
    with open(ledger, "a", encoding="utf-8", newline="\n") as stream:
        for item in chosen:
            stream.write(item["key"] + "\n")
    print(f"recorded {len(chosen)} items")
    return 0


def main(argv):
    if len(argv) == 5 and argv[0] == "status":
        return status(*argv[1:])
    if len(argv) >= 6 and argv[0] == "record":
        return record(*argv[1:5], argv[5:])
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main(sys.argv[1:]))
