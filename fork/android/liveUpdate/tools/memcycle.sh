#!/bin/bash
# Opens and closes the fork's trip page N times on a connected phone, and records memory after each
# close (two forced GCs, then `dumpsys meminfo`). Memory that climbs with every close is a leak.
#
# Needs a debuggable build with a tracked trip (the page opens for the saved session's trip), the
# app in the foreground and the phone unlocked.
#
# Usage: fork/android/liveUpdate/tools/memcycle.sh [cycles] [package] > memcycle.tsv
set -eu
N=${1:-10}
P=${2:-com.mbta.tid.mbta_app.devOrange}

# The tracked trip, from the saved session (LiveUpdateStore).
session=$(adb shell run-as "$P" cat shared_prefs/live_update_session.xml)
extras=$(printf '%s' "$session" | python3 -I -c '
import html, json, re, sys
m = re.search(r"<string name=\"session\">(.*?)</string>", sys.stdin.read(), re.S)
if not m:
    sys.exit("No tracked trip: start tracking one first.")
r = json.loads(html.unescape(m.group(1)))["request"]
args = []
for key in ("tripId", "vehicleId", "routeId", "stopId", "destinationStopId"):
    if r.get(key) is not None:
        args += ["--es", "liveUpdate." + key, str(r[key])]
for key in ("directionId", "stopSequence", "destinationStopSequence"):
    if r.get(key) is not None:
        args += ["--ei", "liveUpdate." + key, str(r[key])]
if r.get("vehicleId"):
    args += ["--es", "liveTrip.vehicleId", r["vehicleId"]]
print(" ".join(args))
')

open_page() {
  # shellcheck disable=SC2086
  adb shell am start -a com.mbta.tid.mbta_app.android.liveUpdate.OPEN_TRIP -f 0x30000000 \
    -n "$P/com.mbta.tid.mbta_app.android.MainActivity" $extras >/dev/null 2>&1
}

measure() {
  local pid m
  pid=$(adb shell pidof -s "$P" | tr -d '\r')
  # SIGUSR1 makes ART run a GC. Twice, so finalizers and cleaners release native peers.
  adb shell run-as "$P" kill -10 "$pid"; sleep 3
  adb shell run-as "$P" kill -10 "$pid"; sleep 3
  m=$(adb shell dumpsys meminfo "$P" | tr -d '\r')
  printf '%s\t%s\t%s\t%s\t%s\t%s\n' "$1" "$pid" \
    "$(echo "$m" | awk '/^ +Native Heap /{print $3; exit}')" \
    "$(echo "$m" | awk '/^ +Graphics:/{print $2; exit}')" \
    "$(echo "$m" | awk '/TOTAL PSS:/{print $3; exit}')" \
    "$(echo "$m" | awk '/ Views:/{print $2; exit}')"
}

printf 'step\tpid\tnativeKB\tgraphicsKB\ttotalPssKB\tviews\n'
adb shell input keyevent KEYCODE_WAKEUP
# Open the page first, so the first Back closes the page and not the app.
open_page; sleep 12
adb shell input keyevent KEYCODE_BACK; sleep 10
measure start
for i in $(seq 1 "$N"); do
  adb shell input keyevent KEYCODE_WAKEUP
  open_page; sleep 12
  adb shell input keyevent KEYCODE_BACK; sleep 8
  measure "close$i"
done
open_page; sleep 12
measure open
adb shell input keyevent KEYCODE_BACK
