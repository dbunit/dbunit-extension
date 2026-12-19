#!/bin/bash
# Makes the throwaway shared clone that the replay and build scripts work in. They never move a
# ref of the working repository; everything they write stays in this clone.
# Sets refs/heads/base and refs/heads/tip, which the clone scripts read as base..tip, and
# refs/heads/orig, the branch as it is, which no script moves: after split_commit.py the tip
# may point at the split history, and build_order.py compares the trees it builds with orig's.
# usage: make_clone.sh <repo> <clone dir> <base> <head>
repo="$1"; clone="$2"; base="$3"; head="$4"
if [ -z "$head" ]; then
  echo "usage: make_clone.sh <repo> <clone dir> <base> <head>" >&2
  exit 2
fi
b=$(git -C "$repo" rev-parse --verify "$base^{commit}") || exit 1
h=$(git -C "$repo" rev-parse --verify "$head^{commit}") || exit 1
if [ -e "$clone" ]; then
  echo "$clone exists; remove it first" >&2
  exit 1
fi
git clone -q --shared --no-checkout "$repo" "$clone" || exit 1
git -C "$clone" config core.autocrlf false
git -C "$clone" config rerere.enabled false
git -C "$clone" update-ref refs/heads/base "$b"
git -C "$clone" update-ref refs/heads/tip "$h"
git -C "$clone" update-ref refs/heads/orig "$h"
echo "base $b"
echo "tip  $h"
echo "commits $(git -C "$clone" rev-list --count base..tip)"
