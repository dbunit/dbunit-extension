#!/bin/bash
# Runs the previous release's own unit tests against the head's main classes.
# Each failure is a behavior change since that release to explain, or an old mock that no longer fits.
# usage: run_prev_release_tests.sh <repo> <head sha> <release tag, e.g. dbunit-3.5.3> <work dir>
# Writes <work dir>/prev-release.log; run it in the background and read the "Tests run:" lines.
repo="$1"; sha="$2"; tag="$3"; work="$4"
if [ -z "$repo" ] || [ -z "$sha" ] || [ -z "$tag" ] || [ -z "$work" ]; then
  echo "usage: run_prev_release_tests.sh <repo> <head sha> <release tag> <work dir>" >&2
  exit 2
fi
copy="$work/build-prev-release"
rm -rf "$copy"
mkdir -p "$copy"
git -C "$repo" archive "$sha" | tar -x -C "$copy"
rm -rf "$copy/src/test"
git -C "$repo" archive "$tag" src/test | tar -x -C "$copy"
cd "$copy" || exit 1
./mvnw -o -B test -Dmaven.test.failure.ignore=true > "$work/prev-release.log" 2>&1
echo "exit=$?" >> "$work/prev-release.log"
