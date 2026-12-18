#!/bin/bash
# Makes a compiled git archive copy of a commit for probes, mutation runs and sweeps.
# usage: snapshot.sh <repo> <sha> <dest dir>
# The copy holds target/classes, target/test-classes and cp.txt (the test class path), which
# run_probe.py, mutsweep.py and doc_snippets.py read. Never build in the working checkout: someone
# may be working or rewriting the branch there.
set -e
repo="$1"; sha="$2"; dest="$3"
if [ -z "$repo" ] || [ -z "$sha" ] || [ -z "$dest" ]; then
  echo "usage: snapshot.sh <repo> <sha> <dest dir>" >&2
  exit 2
fi
short=$(git -C "$repo" rev-parse --short "$sha")
rm -rf "$dest"
mkdir -p "$dest"
git -C "$repo" archive "$sha" | tar -x -C "$dest"
cd "$dest"
./mvnw -o -q -DskipTests test-compile dependency:build-classpath "-Dmdep.outputFile=cp.txt" "-Dmdep.includeScope=test"
echo "snapshot of $short ready in $dest"
