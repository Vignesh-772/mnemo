#!/bin/bash
# Says whether new work may start, from the weekly figure the status line
# writes to ~/.claude/usage-snapshot.json. The owner's cap is 50% of the weekly
# limit; 49 is the stop line because the snapshot lags and agents in flight
# keep spending after it is read.
#   exit 0   go                 (weekly < 45%)
#   exit 10  finish this milestone only (45-48%, or the snapshot is stale or unreadable)
#   exit 20  stop now           (weekly >= 49%, or 5-hour >= 95%)
snap="$HOME/.claude/usage-snapshot.json"
# The status line rewrites the file every minute; a read can land mid-write, so retry.
for _ in 1 2 3; do
  line=$(jq -r '[(now - .at | floor), (.rate_limits.seven_day.used_percentage // -1 | floor), (.rate_limits.five_hour.used_percentage // -1 | floor)] | @tsv' "$snap" 2>/dev/null)
  [ -n "$line" ] && break
  sleep 1
done
read -r age week five <<<"$line"
if [ -z "$week" ] || [ "$week" -lt 0 ]; then echo "gate: snapshot unreadable"; exit 10; fi
echo "gate: week ${week}% · 5h ${five}% · snapshot ${age}s old"
if [ "$week" -ge 49 ] || [ "$five" -ge 95 ]; then echo "gate: STOP"; exit 20; fi
if [ "$week" -ge 45 ]; then echo "gate: finish current milestone only"; exit 10; fi
if [ "$age" -gt 600 ]; then echo "gate: snapshot stale, treat as finish-only"; exit 10; fi
exit 0
