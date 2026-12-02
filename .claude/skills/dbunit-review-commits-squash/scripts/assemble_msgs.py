"""Writes each squashed commit's message file from a body you wrote plus its members' trailers.

<dir>/bodies.txt holds one block per group:
  @@@ NAME n n n [+co]
  type(scope): Subject

  Body without trailers.
The numbers are the members' positions in base..tip of the clone. "+co" adds a Co-Authored-By
line for the person running this (git config user.name and user.email, or SQUASH_COAUTHOR): use
it when a contributor stays the author of a group that holds your commit.

The footer gets the members' trailers (git interpret-trailers --parse), deduplicated, in one
block: BREAKING-CHANGE, then Refs, then the "+co" line, then the other trailers in the order
first seen. It writes <dir>/<NAME>.txt and checks the format rules of CLAUDE.md: a
Conventional Commits subject of 72 characters or fewer without a final period, a blank second
line, body lines of 72 characters or fewer, and "*" bullets.

usage: python -I -X utf8 assemble_msgs.py <clone> <dir>
Exit code 1 when a check fails; the files are written anyway so you can read them.
"""
import os
import re
import subprocess
import sys

clone, d = sys.argv[1], sys.argv[2]


def git(*a, inp=None):
    return subprocess.run(["git", "-C", clone, *a], capture_output=True, text=True, encoding="utf-8",
                          input=inp, check=True).stdout


shas = git("rev-list", "--reverse", "base..tip").split()
coauthor = os.environ.get("SQUASH_COAUTHOR") or \
    f"Co-Authored-By: {git('config', 'user.name').strip()} <{git('config', 'user.email').strip()}>"
SUBJECT = re.compile(r"^(feat|fix|docs|refactor|test|build|ci|perf)(\([a-z0-9-]+\))?!?: [A-Z0-9]")
src = open(os.path.join(d, "bodies.txt"), encoding="utf-8").read()
bad = 0
for part in re.split(r"^@@@ ", src, flags=re.M)[1:]:
    head, body = part.split("\n", 1)
    toks = head.split()
    name, nums, co = toks[0], [int(t) for t in toks[1:] if t.isdigit()], "+co" in toks
    breaking, refs, rest = [], [], []
    for n in nums:
        for line in git("interpret-trailers", "--parse", inp=git("show", "-s", "--format=%B", shas[n - 1])).splitlines():
            key = line.split(":", 1)[0].lower()
            bucket = breaking if key in ("breaking-change", "breaking change") else refs if key == "refs" else rest
            if line.lower() not in {l.lower() for l in breaking + refs + rest}:
                bucket.append(line)
    if co and coauthor.lower() not in {l.lower() for l in rest}:
        rest.insert(0, coauthor)
    footer = breaking + refs + rest
    msg = body.strip("\n") + ("\n\n" + "\n".join(footer) if footer else "") + "\n"
    with open(os.path.join(d, f"{name}.txt"), "w", encoding="utf-8", newline="\n") as fh:
        fh.write(msg)
    lines = msg.splitlines()
    problems = []
    if not SUBJECT.match(lines[0]):
        problems.append("subject is not type(scope): Capitalized")
    if len(lines[0]) > 72 or lines[0].endswith("."):
        problems.append(f"subject is {len(lines[0])} characters or ends with a period")
    if len(lines) > 1 and lines[1] != "":
        problems.append("no blank line after the subject")
    problems += [f"line {i + 1} is {len(l)} characters" for i, l in enumerate(lines) if len(l) > 72]
    problems += [f"line {i + 1} is a '-' bullet" for i, l in enumerate(lines) if l.startswith("- ")]
    bad += len(problems)
    print(f"{name}: members {nums}, footer {len(footer)} lines" + "".join(f"\n   {p}" for p in problems))
sys.exit(1 if bad else 0)
