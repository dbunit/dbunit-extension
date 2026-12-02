#!/bin/bash
# Writes the inputs for the read-only helper agents, which have no shell: a git archive snapshot
# of the head, and per-commit lists numbered as positions in base..head (1 = oldest).
#   <dir>/snap/            the head's files
#   <dir>/commits.txt      n, short SHA, author, author date, subject
#   <dir>/messages.txt     every full message, headed by "=== n sha"
#   <dir>/name-status.txt  every commit's changed paths, headed by "=== n sha subject"
# usage: helper_inputs.sh <repo> <base> <head> <dir>
repo="$1"; base="$2"; head="$3"; dir="$4"
if [ -z "$dir" ]; then
  echo "usage: helper_inputs.sh <repo> <base> <head> <dir>" >&2
  exit 2
fi
mkdir -p "$dir/snap" || exit 1
git -C "$repo" archive "$head" | tar -x -C "$dir/snap" || exit 1
: > "$dir/commits.txt"; : > "$dir/messages.txt"; : > "$dir/name-status.txt"
n=0
for s in $(git -C "$repo" rev-list --reverse "$base..$head"); do
  n=$((n+1))
  git -C "$repo" log -1 --format="$n%x09%h%x09%an%x09%ad%x09%s" --date=short "$s" >> "$dir/commits.txt"
  { echo "=== $n $s"; git -C "$repo" log -1 --format=%B "$s"; } >> "$dir/messages.txt"
  { echo "=== $n $s $(git -C "$repo" log -1 --format=%s "$s")"; git -C "$repo" show --name-status --format= -M "$s"; } >> "$dir/name-status.txt"
done
echo "$n commits; snapshot of $(git -C "$repo" rev-parse --short "$head") in $dir/snap"
