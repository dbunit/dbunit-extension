#!/bin/bash
# Prints the facts a squash review needs before it starts, and stops it where a rewrite is not
# allowed: the commit count, merge commits, authors, release tags inside the range, a head that
# is already on main, commits whose patch is on a release branch, repeated subjects and commits
# with an empty body.
# usage: range_facts.sh <repo> <base> <head>
# Exit code 1 means a STOP line was printed.
repo="$1"; base="$2"; head="$3"
if [ -z "$head" ]; then
  echo "usage: range_facts.sh <repo> <base> <head>" >&2
  exit 2
fi
b=$(git -C "$repo" rev-parse --verify "$base^{commit}") || exit 1
h=$(git -C "$repo" rev-parse --verify "$head^{commit}") || exit 1
stop=0
echo "base $b ($base)"
echo "head $h ($head)"
echo "commits: $(git -C "$repo" rev-list --count "$b..$h")"
merges=$(git -C "$repo" rev-list --count --merges "$b..$h")
echo "merge commits: $merges"
[ "$merges" = 0 ] || { echo "  STOP: the squash tools need a linear range"; stop=1; }
echo "authors:"
git -C "$repo" shortlog -sne "$b..$h" | sed 's/^/  /'
echo "release tags inside the range (must be none):"
for t in $(git -C "$repo" tag --list 'dbunit-*'); do
  if git -C "$repo" merge-base --is-ancestor "$t" "$h" && ! git -C "$repo" merge-base --is-ancestor "$t" "$b"; then
    echo "  STOP: $t is inside the range"; stop=1
  fi
done
for r in $(git -C "$repo" for-each-ref --format='%(refname:short)' refs/remotes/origin/main refs/heads/main); do
  if git -C "$repo" merge-base --is-ancestor "$h" "$r"; then
    echo "  STOP: the head is already on $r"; stop=1
  fi
done
echo "commits whose patch is already on a release branch (keep them as they are):"
for rb in $(git -C "$repo" for-each-ref --format='%(refname:short)' 'refs/heads/releases/*' 'refs/remotes/origin/releases/*'); do
  git -C "$repo" cherry "$rb" "$h" "$b" | grep '^-' | while read -r _ s; do
    echo "  $rb: $(git -C "$repo" log -1 --format='%h %s' "$s")"
  done
done
echo "repeated subjects (address these commits by SHA, never by subject):"
git -C "$repo" log --format='%s' "$b..$h" | sort | uniq -d | sed 's/^/  /'
echo "commits with an empty body (read their diff to learn the topic):"
for s in $(git -C "$repo" rev-list --reverse "$b..$h"); do
  body=$(git -C "$repo" log -1 --format='%b' "$s" | grep -v -E '^[A-Za-z-]+: ' | tr -d '[:space:]')
  [ -z "$body" ] && echo "  $(git -C "$repo" log -1 --format='%h %s' "$s")"
done
exit $stop
