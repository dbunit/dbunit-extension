#!/bin/bash
# Runs the pre-report checks on a copy of HEAD plus the working-tree changes, so the checkout stays
# editable and the maintainer's concurrent work is not disturbed.
# usage: verify_copy.sh <repo> <work dir> <name>
# Writes <work dir>/verify-<name>.status (one line per step with its exit code) and one log per step.
# Steps: unit suite, javadoc (never -q: quiet mode hides javadoc warnings), checkstyle with the
# project config, changes.xml validation, test compile against the oldest supported versions (last,
# as its clean deletes the target directory).
repo="$1"; work="$2"; name="$3"
if [ -z "$repo" ] || [ -z "$work" ] || [ -z "$name" ]; then
  echo "usage: verify_copy.sh <repo> <work dir> <name>" >&2
  exit 2
fi
dest="$work/verify-$name"
status="$work/verify-$name.status"
rm -rf "$dest"
mkdir -p "$dest"
cd "$repo" || exit 1
git archive HEAD | tar -x -C "$dest"
# overlay modified files; a file deleted in the working tree is deleted in the copy too
git diff --name-only HEAD | while read -r f; do
  if [ -f "$f" ]; then
    mkdir -p "$dest/$(dirname "$f")"
    cp "$f" "$dest/$f"
  else
    rm -f "$dest/$f"
  fi
done
echo "copy of $(git rev-parse --short HEAD) plus $(git diff --name-only HEAD | wc -l) changed files" > "$status"
cd "$dest" || exit 1
./mvnw -o -B test > "$work/verify-$name-unit.log" 2>&1
echo "unit exit=$? $(date +%T)" >> "$status"
./mvnw -o -B javadoc:javadoc > "$work/verify-$name-javadoc.log" 2>&1
echo "javadoc exit=$? warnings=$(grep -c 'warning:' "$work/verify-$name-javadoc.log") $(date +%T)" >> "$status"
./mvnw -o -B checkstyle:checkstyle -Dcheckstyle.config.location=checkstyle.xml > "$work/verify-$name-checkstyle.log" 2>&1
echo "checkstyle exit=$? $(date +%T)" >> "$status"
./mvnw -o -B changes:changes-validate > "$work/verify-$name-changes.log" 2>&1
echo "changes-validate exit=$? $(date +%T)" >> "$status"
# Naming a profile switches off the profiles that are active by default, so name those too.
./mvnw -o -B clean test-compile -Poldest-supported-versions,hsqldb-2-7,oracle-default > "$work/verify-$name-oldest.log" 2>&1
echo "oldest-versions test-compile exit=$? $(date +%T)" >> "$status"
echo done >> "$status"
