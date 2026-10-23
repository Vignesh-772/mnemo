#!/bin/bash
# Says whether new work may start, from the weekly figure the status line
# writes to ~/.claude/usage-snapshot.json. The owner's cap is 50% of the weekly
# limit; 49 is the stop line because the snapshot lags and agents in flight
# keep spending after it is read.
#   exit 0   go                 (weekly < 45%)
#   exit 10  finish this milestone only (45-48%, or the snapshot is stale or unreadable)
#   exit 20  stop now           (weekly >= 49%, or 5-hour >= 95%)
#
# Every Claude Code session on this Mac writes that one file, including
# sessions on other accounts, so a single read can show someone else's lower
# figure. The gate therefore keeps its own history and judges by the highest
# weekly reading of the last 6 hours and the highest 5-hour reading of the last
# 30 minutes: wrong only on the safe side.
snap="$HOME/.claude/usage-snapshot.json"
hist="$(dirname "$0")/.usage_history"
for _ in 1 2 3; do  # the status line rewrites the file every minute; a read can land mid-write
  line=$(jq -r '[(now | floor), (now - .at | floor), (.rate_limits.seven_day.used_percentage // -1 | floor), (.rate_limits.five_hour.used_percentage // -1 | floor)] | @tsv' "$snap" 2>/dev/null)
  [ -n "$line" ] && break
  sleep 1
done
read -r ts age week five <<<"$line"
if [ -z "$week" ]; then echo "gate: snapshot unreadable"; exit 10; fi
[ "$week" -ge 0 ] && echo "$ts $week $five" >> "$hist"
week=$(awk -v now="$ts" '$1 >= now - 21600 && $2 > m {m = $2} END {print m + 0}' "$hist")
five=$(awk -v now="$ts" '$1 >= now - 1800 && $3 > m {m = $3} END {print m + 0}' "$hist")
echo "gate: week ${week}% · 5h ${five}% (highest recent readings) · snapshot ${age}s old"
if [ "$week" -ge 49 ] || [ "$five" -ge 95 ]; then echo "gate: STOP"; exit 20; fi
if [ "$week" -ge 45 ]; then echo "gate: finish current milestone only"; exit 10; fi
if [ "$age" -gt 600 ]; then echo "gate: snapshot stale, treat as finish-only"; exit 10; fi
exit 0
