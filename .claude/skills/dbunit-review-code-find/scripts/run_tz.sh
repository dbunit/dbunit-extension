#!/bin/bash
# Runs the whole unit suite of a compiled snapshot in other time zones.
# The pom pins Europe/Berlin, which hides west-of-UTC date bugs. UTC always fails the canary
# NonUtcDefaultTimeZoneTest by design. About 5 minutes per zone.
# usage: run_tz.sh <snapshot dir> <work dir> [zone ...]
copy="$1"; work="$2"; shift 2
if [ -z "$copy" ] || [ -z "$work" ]; then
  echo "usage: run_tz.sh <snapshot dir> <work dir> [zone ...]" >&2
  exit 2
fi
zones="$*"
[ -z "$zones" ] && zones="America/Chicago Asia/Kolkata Pacific/Kiritimati Australia/Lord_Howe UTC"
cd "$copy" || exit 1
for tz in $zones; do
  name=$(echo "$tz" | tr '/' '_')
  ./mvnw -o -B test -Dtest.timezone="$tz" -Dmaven.test.failure.ignore=true > "$work/tz-$name.log" 2>&1
  echo "exit=$?" >> "$work/tz-$name.log"
  mkdir -p "$work/tz-reports-$name"
  cp target/surefire-reports/*.txt "$work/tz-reports-$name/" 2>/dev/null
done
echo done > "$work/tz-done.txt"
