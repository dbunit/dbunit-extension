#!/bin/bash
# Compiles every commit listed in a file (one SHA per line), in a detached worktree of the clone.
# It checks out each SHA and verifies HEAD before building, because a CRLF list once made every
# checkout fail silently and each "OK" built the wrong tree. Trees already built OK are skipped.
# usage: compile_changed.sh <clone> <worktree> <sha list> <result file>
# env:   SQUASH_BUILD_CMD  build command run in the worktree
#                          (default: ./mvnw -o -q -DskipTests test-compile)
#        SQUASH_OK_TREES   file of trees already built OK (default: <result file>.ok-trees)
# Put the worktree on a short path: on Windows a long one passes MAX_PATH under target/.
set -u
clone="$1"; wt="$2"; list="$3"; result="$4"
# The build runs inside the worktree, so its log path must not be relative.
result="$(cd "$(dirname "$result")" && pwd)/$(basename "$result")"
build=${SQUASH_BUILD_CMD:-./mvnw -o -q -DskipTests test-compile}
ok=${SQUASH_OK_TREES:-$result.ok-trees}
touch "$ok"; : > "$result"
[ -d "$wt" ] || git -C "$clone" worktree add -q --detach "$wt" HEAD || exit 1
i=0
while read -r h; do
  h=${h%$'\r'}
  [ -z "$h" ] && continue
  i=$((i+1))
  t=$(git -C "$clone" rev-parse "$h^{tree}")
  if grep -qx "$t" "$ok"; then echo "$i $h OK(cached)" >> "$result"; continue; fi
  if ! git -C "$wt" checkout -q --detach -f "$h" || [ "$(git -C "$wt" rev-parse HEAD)" != "$h" ]; then
    echo "$i $h CHECKOUT-FAILED" >> "$result"; continue
  fi
  if (cd "$wt" && $build > "$result.$i.log" 2>&1); then
    echo "$t" >> "$ok"
    echo "$i $h OK $(git -C "$wt" log -1 --format=%s | cut -c1-60)" >> "$result"
  else
    echo "$i $h FAIL $(git -C "$wt" log -1 --format=%s | cut -c1-60)" >> "$result"
  fi
done < "$list"
echo DONE >> "$result"
echo "OK: $(grep -c ' OK' "$result") of $i"
grep -E 'FAIL|CHECKOUT' "$result"
exit 0
