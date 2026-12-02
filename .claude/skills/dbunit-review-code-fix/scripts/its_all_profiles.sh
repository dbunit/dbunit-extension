#!/bin/bash
# Runs integration tests on every database profile of database-profiles.txt, on a git archive copy.
# usage: its_all_profiles.sh <repo> <sha> <work dir> [IT classes, comma-separated; default: the whole IT suite]
# Needs Docker running for the server profiles. One log per profile in <work dir>/its-<profile>.log and
# a summary in <work dir>/its-summary.txt. Exit 0 alone does not prove the classes ran: the summary
# takes the last failsafe "Tests run:" line of each log.
# With named classes it takes about ten minutes for all ten profiles; the whole suite takes much longer.
repo="$1"; sha="$2"; work="$3"; classes="$4"
if [ -z "$repo" ] || [ -z "$sha" ] || [ -z "$work" ]; then
  echo "usage: its_all_profiles.sh <repo> <sha> <work dir> [IT classes]" >&2
  exit 2
fi
copy="$work/its-copy"
rm -rf "$copy"
mkdir -p "$copy"
git -C "$repo" archive "$sha" | tar -x -C "$copy"
summary="$work/its-summary.txt"
echo "ITs at $(git -C "$repo" rev-parse --short "$sha") classes=${classes:-all}" > "$summary"
cd "$copy" || exit 1
# database-profiles.txt is CRLF: strip the CR or every profile name ends in \r
tr -d '\r' < database-profiles.txt | while read -r profile; do
  [ -z "$profile" ] && continue
  log="$work/its-$profile.log"
  if [ -n "$classes" ]; then
    ./mvnw -o -B verify "-P$profile" -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false \
      -Dfailsafe.failIfNoSpecifiedTests=false "-Dit.test=$classes" > "$log" 2>&1
  else
    ./mvnw -o -B clean verify "-P$profile" > "$log" 2>&1
  fi
  code=$?
  runs=$(grep -E 'Tests run: [0-9]+, Failures' "$log" | tail -1 | sed 's/^.*Tests run/Tests run/')
  echo "$profile exit=$code $runs" >> "$summary"
done
echo done >> "$summary"
docker ps --format '{{.Names}}' >> "$summary" 2>/dev/null
