#!/bin/bash
# Dry-runs the autosquash of the branch in a throwaway worktree and checks that it is safe:
# no conflict, the squashed tip's tree equals the real tip's, and every commit that is not
# squashed keeps its author, author date and message.
# usage: dryrun_autosquash.sh <repo> <work dir> [upstream]
# The upstream defaults to the commit that the branch's own commits start from, and is printed
# first, for the real squash to use: the newest dbunit-* tag the branch grows from, when that tag is
# newer than the branch's fork point from main, as for a minor's branch from a patch tag, and else
# that fork point. A squash onto main itself would replay the release commits of a branch that
# grows from a tag, and would also move a branch that is behind main.
# Leaves the squashed branch as dryrun-squash in <work dir>/dryrun so each rewritten fixup target can
# be compiled and tested there (git -C <work dir>/dryrun log --oneline), then remove it with:
#   git -C <repo> worktree remove --force <work dir>/dryrun && git -C <repo> branch -D dryrun-squash
# Uses rebase --autosquash without -i (the -i form is refused by the permission classifier), and
# rerere off, because its cache is shared across worktrees and can replay a stale resolution.
repo="$1"; work="$2"; upstream="$3"
if [ -z "$repo" ] || [ -z "$work" ]; then
  echo "usage: dryrun_autosquash.sh <repo> <work dir> [upstream]" >&2
  exit 2
fi
if [ -z "$upstream" ]; then
  fork=$(git -C "$repo" merge-base HEAD main) || exit 1
  tag=$(git -C "$repo" describe --tags --abbrev=0 --match 'dbunit-*' HEAD 2>/dev/null)
  if [ -n "$tag" ] && git -C "$repo" merge-base --is-ancestor "$fork" "$tag"; then
    upstream="$tag"
  else
    upstream="$fork"
  fi
fi
echo "upstream: $upstream"
dir="$work/dryrun"
tip=$(git -C "$repo" rev-parse HEAD)
git -C "$repo" worktree remove --force "$dir" 2>/dev/null
rm -rf "$dir"
git -C "$repo" worktree prune
git -C "$repo" branch -D dryrun-squash 2>/dev/null
git -C "$repo" worktree add -q -b dryrun-squash "$dir" "$tip" || exit 1
cd "$dir" || exit 1
before=$(git rev-list --count "$upstream..HEAD")
if ! GIT_SEQUENCE_EDITOR=true git -c rerere.enabled=false -c commit.gpgsign=false rebase --autosquash "$upstream" > "$work/dryrun.log" 2>&1; then
  echo "CONFLICT: see $work/dryrun.log; git status in $dir shows the commit that failed"
  git status --short | head -20
  exit 1
fi
after=$(git rev-list --count "$upstream..HEAD")
if [ "$(git rev-parse "HEAD^{tree}")" = "$(git rev-parse "$tip^{tree}")" ]; then
  echo "tree equal: yes"
else
  echo "tree equal: NO"
  git diff --stat "$tip" HEAD
fi
echo "commits: $before -> $after"
left=$(git rev-list --count --grep='^fixup! ' --grep='^amend! ' --grep='^squash! ' "$upstream..HEAD")
echo "unsquashed fixup!/amend!/squash! commits left: $left"
# Authors, dates and messages of the commits that were not squashed, compared by subject.
git -C "$repo" log --format='%s%x09%an%x09%aI' "$upstream..$tip" | grep -v -E '^(fixup|amend|squash)! ' | sort > "$work/dryrun-before.txt"
git log --format='%s%x09%an%x09%aI' "$upstream..HEAD" | sort > "$work/dryrun-after.txt"
if diff -q "$work/dryrun-before.txt" "$work/dryrun-after.txt" > /dev/null; then
  echo "subjects, authors and dates: unchanged"
else
  echo "subjects, authors or dates differ (an amend! rewrites a subject on purpose):"
  diff "$work/dryrun-before.txt" "$work/dryrun-after.txt" | head -20
fi
