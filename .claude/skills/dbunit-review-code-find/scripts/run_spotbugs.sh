#!/bin/bash
# Differential SpotBugs: the head snapshot against a base snapshot. Then compare with sb_diff.py:
#   python -I sb_diff.py <head copy>/target/spotbugsXml.xml <base copy>/target/spotbugsXml.xml
# Most new keys are noise (EI_EXPOSE, THROWS_*); look only at CORRECTNESS and MT_CORRECTNESS.
# The plugin works offline from ~/.m2.
# usage: run_spotbugs.sh <repo> <head copy (compiled)> <base sha> <work dir>
repo="$1"; head="$2"; base="$3"; work="$4"
if [ -z "$repo" ] || [ -z "$head" ] || [ -z "$base" ] || [ -z "$work" ]; then
  echo "usage: run_spotbugs.sh <repo> <head copy> <base sha> <work dir>" >&2
  exit 2
fi
PLUGIN="com.github.spotbugs:spotbugs-maven-plugin:4.10.4.1"
ARGS="-Dspotbugs.xmlOutput=true -Dspotbugs.failOnError=false -Dspotbugs.effort=Max -Dspotbugs.threshold=Low"

cd "$head" || exit 1
./mvnw -o -q -DskipTests compile "$PLUGIN:spotbugs" $ARGS > "$work/spotbugs-head.log" 2>&1
echo "head exit=$?" >> "$work/spotbugs-head.log"

basecopy="$work/build-spotbugs-base"
rm -rf "$basecopy"
mkdir -p "$basecopy"
git -C "$repo" archive "$base" | tar -x -C "$basecopy"
cd "$basecopy" || exit 1
./mvnw -o -q -DskipTests compile "$PLUGIN:spotbugs" $ARGS > "$work/spotbugs-base.log" 2>&1
echo "base exit=$?" >> "$work/spotbugs-base.log"
echo done > "$work/spotbugs-done.txt"
