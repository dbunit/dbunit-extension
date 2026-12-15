"""Proves every rule of check_rules.py: each fires on a commit that breaks it, and none fires on
a commit that follows them all.

usage: test_check_rules.py <empty work dir>

It builds a throwaway git repository in <work dir> with a good and a bad branch, runs
check_rules.py on each and prints what is missing or unexpected. Exit 0 means every rule
behaved. Run it after every change to check_rules.py, and give a new rule a bad and a good case.
"""
import json
import os
import shutil
import subprocess
import sys
import time

here = os.path.dirname(os.path.abspath(__file__))
checker = os.path.join(here, "check_rules.py")
claude_md = os.path.join(here, "..", "..", "..", "..", "CLAUDE.md")
root = sys.argv[1]
repo = os.path.join(root, "repo%d" % time.time())
os.makedirs(repo)
def g(*a): return subprocess.run(["git", "-C", repo, *a], capture_output=True, text=True, check=True).stdout
def w(path, text, mode="w"):
    p = os.path.join(repo, path); os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, mode, encoding="utf-8", newline="") as f: f.write(text)
def commit(msg): g("add", "-A"); g("-c", "core.autocrlf=false", "commit", "-q", "--allow-empty", "-m", msg)
def plant(path, data):
    """Stages the bytes as the blob of path with no conversion; the working tree never sees it."""
    sha = subprocess.run(["git", "-C", repo, "hash-object", "-w", "--no-filters", "--stdin"], input=data,
                         capture_output=True, check=True).stdout.decode().strip()
    g("update-index", "--add", "--cacheinfo", f"100644,{sha},{path}")
ATTRIBUTES = b"* text=auto\n*.bat text eol=crlf\n*.csv -text\n"
g("init", "-q"); g("config", "user.name", "T"); g("config", "user.email", "t@t"); g("config", "core.autocrlf", "false")
shutil.copy(claude_md, os.path.join(repo, "CLAUDE.md"))
CX = '''<?xml version="1.0"?>
<document xmlns="http://maven.apache.org/changes/2.0.0">
  <body>
    <release version="1.0" date="TBD" description="x">
%s    </release>
  </body>
</document>
'''
ACT = '      <action dev="d" type="fix" issue="%s" system="github" due-to="d">\n          %s\n      </action>\n'
w("src/changes/changes.xml", CX % (ACT % ("1", "Old one.") + ACT % ("2", "Old two.")))
POM = '''<?xml version="1.0" encoding="ISO-8859-1"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <version>%s</version>
  <properties>
    <project.build.outputTimestamp>%s</project.build.outputTimestamp>
    <libVersion>%s</libVersion>
  </properties>
</project>
'''
OLD_TIME, NEW_TIME = "2026-01-01T00:00:00Z", "2026-02-01T00:00:00Z"
w("pom.xml", POM % ("1.0-SNAPSHOT", OLD_TIME, "1"))
w("src/main/java/a/Old.java", "package a;\n")
commit("build: Start")
base = g("rev-parse", "HEAD").strip()
def run(head):
    out = os.path.join(root, "out.json")
    subprocess.run([sys.executable, "-I", "-X", "utf8", checker, repo, base, head, "--json", out], capture_output=True)
    with open(out, encoding="utf-8") as f:
        hits = json.load(f)["hits"]
    return {rule: len(found) for rule, found in hits.items()}
# ---- good branch
g("checkout", "-q", "-b", "good")
w("src/main/java/a/Good.java", '''package a;

/**
 * Holds a value.
 */
public class Good
{
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(Good.class);

    /**
     * Returns the value.
     *
     * @return The value.
     */
    public int value(int x)
    {
        if (x == 1)
        {
            return 1;
        }
        else
        {
            return 2;
        }
    }

    @Override
    public String toString()
    {
        return "g";
    }
}
''')
w("src/test/java/a/GoodTest.java", '''package a;

import org.junit.jupiter.api.Test;

class GoodTest
{
    @Test
    void testValue_one_isOne()
    {
        assertThat(1).as("The value must be one,"
                + " always.").isEqualTo(1);
        assertThat(2).as("Formatted %s.", "x").isEqualTo(2);
        assertThat(3).as(message()).isEqualTo(3);
    }

    @Nested
    class Inner
    {
        @Test
        void testInner_nested_isChecked()
        {
        }
    }

    static class Fixture
    {
        @Test
        void anyName()
        {
        }

        @Nested
        class NestedFixture
        {
            @Test
            void alsoAnyName()
            {
            }
        }
    }
}
''')
w("src/changes/changes.xml", CX % (ACT % ("1", "Old one, reworded.") + ACT % ("2", "Old two.") + ACT % ("3", "New three.")))
w("src/site/asciidoc/p.adoc", "|===\n|a |b\n|link:other.html[x]\n|===\n")
w("src/main/java/a/IdentityRef.java", '''package a;

/**
 * Refers to a value by identity.
 */
final class IdentityRef
{
    private final Object value;

    IdentityRef(Object value)
    {
        this.value = value;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean equals(Object other)
    {
        return other instanceof IdentityRef && ((IdentityRef) other).value == value;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int hashCode()
    {
        return System.identityHashCode(value);
    }
}
''')
w("src/main/java/a/WeakHolder.java", '''package a;

/**
 * Holds a value weakly.
 */
final class WeakHolder extends java.lang.ref.WeakReference<Object>
{
    WeakHolder(Object value)
    {
        super(value);
    }
}
''')
commit("""feat(dataset): Add the good value

Why the change is needed, wrapped at seventy-two characters or fewer
in a short paragraph.

* Add Good, which returns the value.
* Add its test, which checks it with a long bullet that wraps onto a
  second line indented by two spaces.

BREAKING-CHANGE: none really, but the subject has the bang
Refs: 3
Co-Authored-By: Claude <noreply@anthropic.com>
Claude-Session: https://claude.ai/code/session_0123456789012345678901234567890123456789
""".replace("feat(dataset):", "feat(dataset)!:"))
w("src/changes/changes.xml", '''<?xml version="1.0"?>
<document xmlns="http://maven.apache.org/changes/2.0.0">
  <body>
    <release version="1.0" date="TBD" description="x">
''' + ACT % ("1", "Old one, reworded.") + ACT % ("3", "New three.") + '''    </release>
    <release version="0.9" date="Jan 1, 2026" description="y">
''' + ACT % ("2", "Old two.") + '''    </release>
  </body>
</document>
''')
commit("docs(site): Move an entry to the 0.9 release\n\nCo-Authored-By: X <x@x>\n")
# CRs that git leaves as they are: a cmd.exe script under text=auto, a -text file, and content
# with a lone CR, which git's heuristic calls binary.
plant(".gitattributes", ATTRIBUTES)
plant("tools/run.cmd", b"@echo off\r\necho run\r\n")
plant("src/test/resources/a/rows.csv", b"ID,NAME\r\n1,a\r\n")
plant("src/test/resources/a/lone-cr.txt", b"one\rtwo\r\nthree\r\n")
g("-c", "core.autocrlf=false", "commit", "-q", "-m", "build: Add the line ending attributes\n\nCo-Authored-By: X <x@x>\n")
# A Dependabot commit and the changelog workflow's record keep their generators' format.
BUMP = ("build(deps): bump lib from 1 to 2\n\nBumps [lib](https://example.org/lib) from 1 to 2.\n"
        "- [Commits](https://example.org/lib/commits)\n\n---\nupdated-dependencies:\n"
        "- dependency-name: lib\n  dependency-version: '2'\n\nSigned-off-by: dependabot[bot] <support@github.com>\n")
w("pom.xml", POM % ("1.0-SNAPSHOT", OLD_TIME, "2"))
g("add", "pom.xml")
g("-c", "core.autocrlf=false", "commit", "-q", "--author=dependabot[bot] <49699333+dependabot[bot]@users.noreply.github.com>", "-m", BUMP)
with open(os.path.join(repo, "src/changes/changes.xml"), encoding="utf-8") as f:
    recorded = f.read().replace("    </release>\n", '      <action dev="dependabot" type="update" due-to="Dependabot">'
                                "Update maven dependency lib from 1 to 2 (#5).</action>\n    </release>\n", 1)
w("src/changes/changes.xml", recorded)
g("add", "src/changes/changes.xml")
g("-c", "core.autocrlf=false", "commit", "-q", "--author=github-actions[bot] <41898282+github-actions[bot]@users.noreply.github.com>",
  "-m", "docs(changes): record Dependabot update for lib [skip ci]")
# A pom change that keeps the SNAPSHOT version needs no new build timestamp; a release prep does.
snapshot = run("good")
w("pom.xml", POM % ("1.0", NEW_TIME, "2"))
g("add", "pom.xml")
g("-c", "core.autocrlf=false", "commit", "-q", "-m", "release: Prep 1.0\n\nCo-Authored-By: X <x@x>\n")
good = run("good")
# ---- bad branch
g("checkout", "-q", "-b", "bad", base)
w("src/main/java/a/BadUtils.java", '''package a;

public final class BadUtils
{
    private int count;
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(BadUtils.class);

    public int value(int x)
    {

        if (x != 1)
        {
            return 1;
        }
        else
        {
            return 2;
        }
    }
}
''')
w("src/test/java/a/BadTest.java", '''package a;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

class BadTest
{
    @org.junit.jupiter.api.Test
    void valueIsOne()
    {
        assertThat(1).as("no period").isEqualTo(1);
    }

    @Nested
    class Inner
    {
        @Test
        void innerBadName()
        {
        }
    }
}
''')
w("src/test/java/a/DbThing.java", "package a;\nclass DbThing\n{\n    @Test\n    void testA_b_c()\n    {\n    }\n}\n")
w("src/test/java/a/UsesDbTest.java", "package a;\nclass UsesDbTest extends AbstractDatabaseIT\n{\n}\n")
w("src/main/java/a/Crlf.java", "package a;\r\nclass Crlf\r\n{\r\n}\r\n")
w("src/changes/changes.xml", CX % (ACT % ("1", "Old one.") + '      <action dev="d" type="change" system="jira">\n          Line one.\n          Line two.\n      </action>\n' + ACT % ("2", "Old two.")))
w("src/site/asciidoc/p.adoc", "|===\na|cell\n|link:/root.html[x]\n|===\n")
commit("""Fixed stuff for #12.

This commit has a body line that is far too long to fit within the seventy-two limit.
- a dash bullet
* A bullet without period
continuation not indented
* Another bullet.

* After a blank line.
Uses `code` and **bold**.

Refs: 12

Co-Authored-By: X <x@x>
""")
commit("""chore(nowhere): Adds a thing that makes the subject line far too long for it.

Refs: #5
Co-Authored-By: X <x@x>
Refs: 6
""")
w("src/main/java/a/Late.java", "package a;\n/** D. */\npublic class Late\n{\n}\n")
commit("fix(dataset)!: Change Late\n\nCo-Authored-By: X <x@x>\n")
commit("fix: lower case subject for #7\n\nCo-Authored-By: X <x@x>\n")
w("src/main/java/a/Late.java", "package a;\n/** D. */\npublic class Late\n{\n    int x;\n}\n")
commit("fix(dataset): Fix Late\n\nRefs: 99\n")
w("src/changes/changes.xml", CX % (ACT % ("1", "Old one.") + '      <action dev="d" type="change" system="jira">\n          Line one.\n          Line two.\n      </action>\n' + ACT % ("2", "Old two.") + ACT % ("77", "New seventy-seven.")))
commit("docs(site): Add the entry\n\nCo-Authored-By: X <x@x>\n")
w("src/main/java/a/Zero.java", "package a;\nclass Zero\n{\n    char c = '\0';\n}\n")
commit("release(site): Prep 1.0\n\nCo-Authored-By: X <x@x>\n")
g("commit", "-q", "--allow-empty", "--author=Claude <noreply@anthropic.com>", "-m",
  "docs(site): Add nothing\n\nCo-Authored-By: X <x@x>\n")
g("commit", "-q", "--allow-empty", "-m", "fixup! feat(ai): Add nothing")
g("commit", "-q", "--allow-empty", "-m", "amend! feat(ai): Add nothing\n\nfeat(ai): Added nothing.\n")
# A cmd.exe script that git stores with LF (text eol=crlf), committed with CRLF; Crlf.java,
# committed earlier with no attributes, now falls under text=auto.
plant(".gitattributes", ATTRIBUTES)
plant("tools/run.bat", b"@echo off\r\necho run\r\n")
g("-c", "core.autocrlf=false", "commit", "-q", "-m", "build: Add the line ending attributes\n\nCo-Authored-By: X <x@x>\n")
# The same message from a person breaks the rules, and the release version keeps the old timestamp.
w("pom.xml", POM % ("1.0", OLD_TIME, "2"))
g("add", "pom.xml")
g("-c", "core.autocrlf=false", "commit", "-q", "-m", "build(deps): bump lib from 1 to 2\n\nCo-Authored-By: X <x@x>\n")
human_bump = g("rev-parse", "HEAD").strip()[:9]
bad = run("bad")
with open(os.path.join(root, "out.json"), encoding="utf-8") as f:
    capital_hits = json.load(f)["hits"].get("subject-capital", [])
expected_bad = {"subject-format", "subject-type", "subject-scope", "subject-length", "subject-period",
    "subject-issue-number", "subject-imperative", "body-wrap", "bullet-dash", "bullet-period", "bullet-indent",
    "bullet-blank-line", "body-markdown", "body-filler", "footer-split", "footer-refs-format", "footer-order",
    "breaking-footer", "leftover-fixup", "subject-capital", "junit4-testng", "assertj-as-period",
    "test-method-name", "final-class", "javadoc-missing", "not-equal-with-else", "blank-after-brace",
    "logger-first", "util-helper-name", "test-class-suffix", "test-needs-db-it", "site-a-cell",
    "site-root-link", "changes-xml-order", "changes-xml-attribute", "changes-xml-type",
    "changes-xml-one-line", "eol-crlf-blob", "no-test-change", "changes-xml-without-refs",
    "refs-without-changes-xml", "release-scope", "nul-byte", "author-ai",
    "release-timestamp"}
missing = sorted(expected_bad - set(bad))
unexpected = sorted(set(bad) - expected_bad)
problems = []
if snapshot:
    problems.append(f"fired on the good branch before its release prep: {snapshot}")
if good:
    problems.append(f"fired on the good branch: {good}")
if missing:
    problems.append(f"did not fire on the bad branch: {missing}")
if unexpected:
    problems.append(f"unexpected on the bad branch: {unexpected}")
if not any(h["where"].startswith(human_bump) for h in capital_hits):
    problems.append("subject-capital did not fire on a person's commit with Dependabot's message")
if bad.get("final-class") != 1:
    problems.append(f"final-class fired {bad.get('final-class')} times, expected 1 (BadUtils)")
if bad.get("eol-crlf-blob") != 2:
    problems.append(f"eol-crlf-blob fired {bad.get('eol-crlf-blob')} times, expected 2 "
                    "(Crlf.java under text=auto and run.bat under text eol=crlf)")
if bad.get("test-method-name") != 2:
    problems.append(f"test-method-name fired {bad.get('test-method-name')} times, expected 2 "
                    "(a top-level test and a @Nested one; none in static fixtures)")
print("\n".join(problems) or f"all {len(expected_bad)} rules behave")
shutil.rmtree(repo, ignore_errors=True)
sys.exit(1 if problems else 0)
