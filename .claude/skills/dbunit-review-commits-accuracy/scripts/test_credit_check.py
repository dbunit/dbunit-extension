"""Checks credit_check.py on a throwaway repository.

usage: test_credit_check.py <empty work dir>

Prints "every case behaves" and exits 0, or names the failing case and exits 1. It runs the check
with --offline, so it needs no GitHub access.
"""
import os
import re
import subprocess
import sys

SCRIPT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "credit_check.py")
CHANGES = "src/changes/changes.xml"
JEFF = ("Jeff Jensen", "jeff@example.org")
CONTRIB = ("A Contributor", "111+contrib@users.noreply.github.com")
JACOB = ("Jacob", "222+jacob@users.noreply.github.com")
CLAUDE = ("Claude", "noreply@anthropic.com")
STRANGER = ("Stranger", "stranger@example.org")
BOT = ("github-actions[bot]", "41898282+github-actions[bot]@users.noreply.github.com")
POM = """<project>
  <developers>
    <developer>
      <id>jeffjensen</id>
      <name>Jeff Jensen</name>
    </developer>
  </developers>
</project>
"""


def run(args, cwd, env=None):
    return subprocess.run(args, cwd=cwd, env=env, capture_output=True, text=True, encoding="utf-8")


def git(repo, *args, env=None):
    done = run(["git", *args], repo, env)
    if done.returncode:
        sys.exit(f"git {' '.join(args)} failed: {done.stderr}")
    return done.stdout.strip()


def write(repo, path, content):
    full = os.path.join(repo, path)
    os.makedirs(os.path.dirname(full) or repo, exist_ok=True)
    with open(full, "w", encoding="utf-8", newline="\n") as stream:
        stream.write(content)


ACTIONS = []


def action(issue, dev, due_to):
    ACTIONS.append(f'<action dev="{dev}" type="fix" issue="{issue}" system="github" due-to="{due_to}">\n'
                   f"Fix {issue}.\n</action>\n")


def bot_action(text):
    ACTIONS.append(f'<action dev="dependabot" type="update" due-to="Dependabot">{text}</action>\n')


def commit(repo, author, message, code=None):
    write(repo, CHANGES, "<document>\n<release>\n" + "".join(ACTIONS) + "</release>\n</document>\n")
    if code:
        write(repo, "Code.java", code)
    git(repo, "add", "-A")
    env = dict(os.environ, GIT_AUTHOR_NAME=author[0], GIT_AUTHOR_EMAIL=author[1],
               GIT_COMMITTER_NAME=JEFF[0], GIT_COMMITTER_EMAIL=JEFF[1])
    git(repo, "commit", "-q", "--allow-empty", "-m", message, env=env)


def problems(repo, base, *options):
    done = run([sys.executable, "-I", "-X", "utf8", SCRIPT, repo, base, "HEAD", "--offline", *options], repo)
    found = set(re.findall(r"^(CREDIT|UNKNOWN) +\S+ issue=(\d+)", done.stdout, re.M))
    return done, found


def clean(found, issue):
    return all(number != issue for _, number in found)


def expect(name, ok, detail=""):
    if not ok:
        print(f"FAILED: {name}\n{detail}")
        sys.exit(1)


def main(work):
    repo = os.path.join(work, "repo")
    os.makedirs(repo)
    git(repo, "init", "-q")
    git(repo, "config", "core.autocrlf", "false")
    write(repo, "pom.xml", POM)
    action("100", "jeffjensen", "jeffjensen")
    commit(repo, JEFF, "chore: Base")
    base = git(repo, "rev-parse", "HEAD")

    action("1", "jeffjensen", "contrib")
    commit(repo, CONTRIB, "fix: One\n\nRefs: 1")
    action("2", "contrib", "contrib")
    commit(repo, CONTRIB, "fix: Two\n\nRefs: 2")
    action("3", "jeffjensen", "jacob")
    commit(repo, JACOB, "fix: Three\n\nRefs: 3")
    action("4", "jeffjensen", "jeffjensen")
    commit(repo, CLAUDE, "fix: Four\n\nRefs: 4")
    commit(repo, CONTRIB, "fix: Five and seven\n\nRefs: 5\nRefs: 7", code="class Code {}\n")
    action("5", "jeffjensen", "contrib")
    action("7", "jeffjensen", "jeffjensen")
    commit(repo, JEFF, "fix: Record five and seven at the bottom")
    action("8", "jeffjensen", "stranger")
    commit(repo, STRANGER, "fix: Eight\n\nRefs: 8")
    bot_action("Update a from 1 to 2 (#9).")
    commit(repo, BOT, "build(deps): Bump a from 1 to 2")
    bot_action("Update b from 1 to 2 (#10).")
    commit(repo, JEFF, "build(deps): Bump b from 1 to 2")

    done, found = problems(repo, base, "--committers", "jeffjensen,jacob")
    expect("the check exits 1 on a problem", done.returncode == 1, done.stdout + done.stderr)
    expect("a contributor without push rights is due-to, and the committer is dev",
           clean(found, "1"), done.stdout)
    expect("a contributor without push rights is not dev", ("CREDIT", "2") in found, done.stdout)
    expect("a committer who wrote the change is dev", ("CREDIT", "3") in found, done.stdout)
    expect("a commit Claude wrote counts as its committer's", clean(found, "4"), done.stdout)
    expect("an action placed by a later commit credits the commit that references its issue",
           clean(found, "5") and ("CREDIT", "7") in found, done.stdout)
    expect("a name with no login is reported", ("UNKNOWN", "8") in found, done.stdout)
    expect("the base's actions are not checked", clean(found, "100"), done.stdout)
    expect("an action of the Dependabot changelog workflow that a bot wrote is not checked",
           "github-actions[bot]" not in done.stdout, done.stdout)
    expect("an action in the Dependabot format that a person wrote is still checked",
           re.search(r"^CREDIT +\S+ issue=\? \(owner \w+ Jeff Jensen\)", done.stdout, re.M) is not None,
           done.stdout)

    done, found = problems(repo, base)
    expect("offline, dev may be the author or the committer",
           clean(found, "2") and clean(found, "3"), done.stdout)
    expect("offline, due-to is still checked", ("CREDIT", "7") in found, done.stdout)
    print("every case behaves")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(os.path.abspath(sys.argv[1]))
