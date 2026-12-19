"""Builds a real history in the clone from an explicit step order (plumbing only), and points
refs/heads/<outref> at it.

order.txt, one step per line, every commit of base..tip exactly once:
  "33"                    commit 33 as it is;
  "A23: 34 51 @by=34"     one commit squashing 34 and 51, applied in the order listed.
The author of a squashed commit is the @by member's, which every squashed step must name
(mk_order.py writes the landing member), and its author date is the oldest member's. Its message is <msgdir>/<NAME>.txt (assemble_msgs.py writes it);
without that file the first member's message is used and a WARNING is printed, which is fine
for a first build whose combined diffs you read to write the messages.

Commits before the first changed step are reused as they are, so their SHAs stay. Every later
commit is recommitted with its own author, author date and message, and gets a new SHA.

Changelog conflicts are word-merged (word_merge.py). When a moved commit's changelog edit
collides with a later rewrite of the same sentence, an overrides file sets the changelog of a
step, keyed by the step's first member:
  "<first member> orig <n>"               use commit n's changelog as it is;
  "<first member> rev <n> <pairs.tsv>"    use commit n's changelog with changelog_reverse.py
                                          undoing the edits listed in pairs.tsv.

Writes <outref>-changed.txt in the current directory: every commit of the result whose tree the
branch never had, a reused one included. The branch is base..orig, which make_clone.sh keeps
as it found it, so the tree of a split half counts as new even after the tip points at the
split history; a clone without orig compares with base..tip, and a NOTE says so.
compile_changed.sh compiles those.

usage: python -I -X utf8 build_order.py <clone> <order.txt> <msgdir> <outref> [overrides.txt]
env:   SQUASH_CHANGELOG  changelog path (default src/changes/changes.xml)
"""
import os
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
clone, orderf, msgdir, outref = os.path.abspath(sys.argv[1]), sys.argv[2], sys.argv[3], sys.argv[4]
CX = os.environ.get("SQUASH_CHANGELOG", "src/changes/changes.xml")
IDX = os.path.join(clone, ".git", "build-index")
OV = {}
if len(sys.argv) > 5:
    for l in open(sys.argv[5], encoding="utf-8"):
        t = l.split()
        if t:
            OV[int(t[0])] = (t[1], int(t[2]), t[3] if len(t) > 3 else None)


def git(*a, env=None, inp=None):
    r = subprocess.run(["git", "-C", clone, *a], capture_output=True, env=env, input=inp)
    if r.returncode not in (0, 1):
        raise SystemExit(f"git {a} failed: {r.stderr.decode()}")
    return r


def out(*a, **k):
    return git(*a, **k).stdout.decode("utf-8").strip()


def set_cx(tree, data):
    blob = out("hash-object", "-w", "--stdin", inp=data)
    env = dict(os.environ, GIT_INDEX_FILE=IDX)
    git("read-tree", tree, env=env)
    git("update-index", "--cacheinfo", f"100644,{blob},{CX}", env=env)
    return out("write-tree", env=env)


shas = out("rev-list", "--reverse", "base..tip").split()
steps = []
for line in open(orderf, encoding="utf-8"):
    line = line.strip()
    if not line or line.startswith("#"):
        continue
    toks = line.replace(":", " : ").split()
    by = next((int(t[4:]) for t in toks if t.startswith("@by=")), None)
    if ":" in toks:
        name = toks[0]
        g = [int(t) for t in toks[2:] if t.isdigit()]
    else:
        name, g = None, [int(toks[0])]
    if name and by is None:
        raise SystemExit(f"step {name} names no @by=<member>, whose author the commit keeps")
    steps.append((name, g, by if by is not None else g[0]))
used = sorted(n for _, g, _ in steps for n in g)
if used != list(range(1, len(shas) + 1)):
    raise SystemExit("the order must name every commit of base..tip exactly once")

cur = out("rev-parse", "base")
changed, log = [], []
if git("rev-parse", "--verify", "-q", "refs/heads/orig").returncode == 0:
    orig_trees = set(out("log", "--format=%T", "base..orig").split())
else:
    orig_trees = set(out("log", "--format=%T", "base..tip").split())
    log.append("NOTE: the clone has no orig ref (make_clone.sh sets it); the trees of base..tip "
               "count as the branch's, so a split half's tree is not listed as new")
for name, g, by in steps:
    if len(g) == 1 and g[0] not in OV and out("rev-parse", f"{shas[g[0] - 1]}^") == cur:
        cur = shas[g[0] - 1]  # unchanged so far: keep the original commit
        if out("rev-parse", f"{cur}^{{tree}}") not in orig_trees:
            changed.append(cur)
        continue
    tmp = cur
    for n in g:
        c = shas[n - 1]
        r = git("merge-tree", "--write-tree", "--name-only", "--no-messages", f"--merge-base={c}^", tmp, c)
        lines = r.stdout.decode().splitlines()
        tree, conflicted = lines[0], sorted(set(lines[1:]))
        if r.returncode == 1:
            real = [f for f in conflicted if f != CX]
            if real:
                raise SystemExit(f"CONFLICT at {name or n} applying #{n}: {real}")
            if g[0] not in OV:
                d = tempfile.mkdtemp()
                files = []
                for k, spec in (("base", f"{c}^"), ("ours", tmp), ("theirs", c)):
                    p = os.path.join(d, k)
                    with open(p, "wb") as fh:
                        fh.write(git("cat-file", "blob", f"{spec}:{CX}").stdout)
                    files.append(p)
                m = subprocess.run([sys.executable, "-I", os.path.join(HERE, "word_merge.py"), *files], capture_output=True)
                if m.returncode != 0:
                    raise SystemExit(f"changelog word merge failed at {name or n} applying #{n}: {m.stderr.decode()}")
                tree = set_cx(tree, m.stdout)
                log.append(f"changelog word-merged at {name or n} applying #{n}")
        tmp = out("commit-tree", tree, "-p", cur, "-m", "tmp")
    tree = out("rev-parse", f"{tmp}^{{tree}}")
    if g[0] in OV:
        mode, on, pairs = OV[g[0]]
        data = git("cat-file", "blob", f"{shas[on - 1]}:{CX}").stdout
        if mode == "rev":
            data = subprocess.run([sys.executable, "-I", os.path.join(HERE, "changelog_reverse.py"), pairs],
                                  input=data, capture_output=True, check=True).stdout
        tree = set_cx(tree, data)
        log.append(f"changelog of step {name or g[0]} set from #{on} ({mode})")
    target = shas[by - 1]
    an, ae, ad = out("show", "-s", "--format=%an%x00%ae%x00%ad", "--date=raw", target).split("\x00")
    if len(g) > 1:
        dates = [out("show", "-s", "--format=%ad", "--date=raw", shas[n - 1]) for n in g]
        ad = min(dates, key=lambda d: int(d.split()[0]))
    mf = os.path.join(msgdir, f"{name}.txt") if name else None
    if mf and os.path.exists(mf):
        msg = open(mf, "rb").read()
    else:
        raw = git("cat-file", "commit", shas[g[0] - 1]).stdout
        msg = raw[raw.index(b"\n\n") + 2:]
        if name:
            log.append(f"WARNING: no message file for {name}; it carries #{g[0]}'s message")
    env = dict(os.environ, GIT_AUTHOR_NAME=an, GIT_AUTHOR_EMAIL=ae, GIT_AUTHOR_DATE=ad)
    cur = out("commit-tree", tree, "-p", cur, "-F", "-", env=env, inp=msg)
    if tree not in orig_trees:
        changed.append(cur)
git("update-ref", f"refs/heads/{outref}", cur)
with open(f"{outref}-changed.txt", "w", encoding="utf-8", newline="\n") as fh:
    fh.write("".join(f"{c}\n" for c in changed))
same = out("rev-parse", f"{cur}^{{tree}}") == out("rev-parse", "tip^{tree}")
print("\n".join(log))
print(f"{len(shas)} -> {len(steps)} commits; {outref} = {cur}; final tree equals tip: {same}; "
      f"commits with a new tree: {len(changed)} (in {outref}-changed.txt)")
