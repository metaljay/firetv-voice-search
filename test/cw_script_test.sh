#!/bin/sh
# Tests the Continue Watching part of module/service.sh with plain sh: the real functions are cut out
# of the script and run against a temporary folder, with the system tools (dumpsys, app_process, stat)
# replaced by stubs. Touches no stick. Run: sh test/cw_script_test.sh   (build.sh test does)
SERVICE="$(dirname "$0")/../module/service.sh"

fail=0
check() { # label expected actual
    if [ "$2" = "$3" ]; then echo "PASS $1 -> \"$3\""; else echo "FAIL $1 -> \"$3\" (expected \"$2\")"; fail=$((fail + 1)); fi
}

# The text of one top-level function in service.sh.
extract() { awk -v name="$1" '$0 ~ "^" name "\\(\\) \\{" {p=1} p {print} p && /^\}/ {exit}' "$SERVICE"; }

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
UPD="$TMP/upd"; CWDIR="$TMP/cw"; CW_DEX="$TMP/cw.dex"
mkdir -p "$UPD"
: > "$CW_DEX"

# Stubs
LOG="$TMP/log"; : > "$LOG"
say() { echo "$1" >> "$LOG"; }
own() { :; }
PREF_MODE=""; PREF_MASTER=""
pref() { case "$1" in cw_mode) echo "$PREF_MODE" ;; cw_master) echo "$PREF_MASTER" ;; esac; }
POWER="mWakefulness=Awake"; TOP="mResumedActivity: ActivityRecord{1 u0 com.amazon.tv.launcher/.ui.HomeActivity_vNext t1}"
dumpsys() { case "$1" in power) echo "  $POWER" ;; activity) echo "  $TOP" ;; esac; }
RUNSF="$TMP/runs"; : > "$RUNSF"; OUT="cw: state=on cards=3 wrote=1 wall=900ms cpu=500ms peak=40000kB"
app_process() { echo x >> "$RUNSF"; echo "$OUT"; }
runs() { wc -l < "$RUNSF" | tr -d " "; }
STAMP="1000"
chown() { :; }; chcon() { :; }; chmod() { :; }

eval "$(extract cw_due)"
eval "$(extract cw_take_request)"
eval "$(extract cw_stamps)"
eval "$(extract cw_minute_check)"
eval "$(extract cw_wake_check)"
eval "$(extract cw_home_showing)"
eval "$(extract cw_own)"
eval "$(extract cw_maybe_run)"
eval "$(extract cw_tick)"
for f in cw_due cw_take_request cw_stamps cw_minute_check cw_wake_check cw_home_showing cw_own cw_maybe_run cw_tick; do
    [ -n "$(extract $f)" ] || { echo "FAIL could not find $f in service.sh"; exit 1; }
done
cw_stamps() { echo "$STAMP"; }   # the real one uses the device's stat

CW_TICK=0; CW_DUE=0; CW_REASON=""; CW_NEXT=0; CW_TRIES=0; CW_STAMPS=""; CW_AWAKE=1

# --- the app's request file
echo "sleep" > "$UPD/cw_request"
cw_tick
check "request: file consumed" no "$([ -f "$UPD/cw_request" ] && echo yes || echo no)"
check "request: reason recorded" sleep "$CW_REASON"
check "request: home screen showing, so nothing runs" 0 "$(runs)"
check "request: still due" 1 "$CW_DUE"
check "request: a sleep request looks again in 2 s" $((CW_TICK + 2)) "$CW_NEXT"
cw_tick
check "waiting: a second later, still nothing (looking again later)" 0 "$(runs)"
CW_TICK=$((CW_NEXT - 1)); cw_tick
check "waiting: still showing at the next look" 0 "$(runs)"

# the home screen goes to the background (a covered app comes to the front)
TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"
CW_TICK=$((CW_NEXT - 1)); cw_tick
check "home screen away: the helper ran once" 1 "$(runs)"
check "home screen away: no longer due" 0 "$CW_DUE"
check "home screen away: one log line with the reason" "cw: state=on cards=3 wrote=1 wall=900ms cpu=500ms peak=40000kB [sleep]" "$(tail -n 1 "$LOG")"
cw_tick; cw_tick
check "nothing due: nothing runs" 1 "$(runs)"

# --- the screen off counts as background, even though the home screen is the resumed app
: > "$RUNSF"
TOP="mResumedActivity: ActivityRecord{1 u0 com.amazon.tv.launcher/.ui.HomeActivity_vNext t1}"
POWER="mWakefulness=Asleep"
echo "sleep" > "$UPD/cw_request"
cw_tick
check "screen off: runs at once even with the home screen resumed" 1 "$(runs)"
POWER="mWakefulness=Dozing"
echo "sleep" > "$UPD/cw_request"
cw_tick
check "dozing counts as off too" 2 "$(runs)"
POWER="mWakefulness=Awake"

# --- slower reasons look again after 10 s
: > "$RUNSF"
echo "minute" > "$UPD/cw_request"
cw_tick
check "minute reason while home is showing: waits" 0 "$(runs)"
check "minute reason: looks again in 10 s" $((CW_TICK + 10)) "$CW_NEXT"
CW_DUE=0

# --- request reasons are sanitised
echo "../../x;rm" > "$UPD/cw_request"; POWER="mWakefulness=Asleep"
cw_tick
check "reason keeps letters only" xrm "$CW_REASON"
POWER="mWakefulness=Awake"; CW_DUE=0

# --- the minute check
CW_TICK=0; CW_DUE=0; : > "$RUNSF"; CW_STAMPS=""; PREF_MODE=""; PREF_MASTER=""; STAMP=1000
cw_minute_check
check "minute check: the first look only records" 0 "$CW_DUE"
cw_minute_check
check "minute check: unchanged -> not due" 0 "$CW_DUE"
STAMP=2000
cw_minute_check
check "minute check: a changed history file -> due" 1 "$CW_DUE"
check "minute check: reason" minute "$CW_REASON"
CW_DUE=0
cw_minute_check
check "minute check: seen once, not again" 0 "$CW_DUE"
PREF_MODE=a; STAMP=3000
cw_minute_check
check "mode a: the minute check never asks" 0 "$CW_DUE"
PREF_MODE=b; PREF_MASTER=0; STAMP=4000
cw_minute_check
check "master off: no minute check" 0 "$CW_DUE"
PREF_MASTER=1
# it runs from the loop every 60th tick only
CW_TICK=58; CW_STAMPS=4000; STAMP=5000; CW_DUE=0; TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"
cw_tick
check "loop: tick 59 doesn't look" 0 "$CW_DUE"
cw_tick
check "loop: tick 60 looks, and the helper runs (a covered app is in front)" 1 "$(runs)"

# --- the 30-minute refresh
CW_TICK=1798; CW_DUE=0; : > "$RUNSF"
cw_tick
check "refresh: tick 1799 isn't it" 0 "$(runs)"
cw_tick
check "refresh: tick 1800 runs the helper" 1 "$(runs)"
check "refresh: reason" "[refresh]" "$(tail -n 1 "$LOG" | sed 's/.* \(\[.*\]\)$/\1/')"
TOP="mResumedActivity: ActivityRecord{1 u0 com.amazon.tv.launcher/.ui.HomeActivity_vNext t1}"
CW_TICK=3598; : > "$RUNSF"; CW_DUE=0
cw_tick; cw_tick
check "refresh: never while the home screen is showing" 0 "$(runs)"
check "refresh: held until it goes away" 1 "$CW_DUE"
TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"
CW_TICK=$((CW_NEXT - 1)); cw_tick
check "refresh: runs once the home screen is away" 1 "$(runs)"

# --- the row missing: keeps trying (30 s four times, then every minute, 25 tries in all)
CW_TICK=0; CW_DUE=0; : > "$RUNSF"; OUT="cw: state=waiting cards=0 wrote=0 reason=the row isn't saved right now wall=500ms"
cw_due sleep
cw_tick
check "waiting: ran once" 1 "$(runs)"
check "waiting: still due" 1 "$CW_DUE"
check "waiting: tries again in 30 s" $((CW_TICK + 30)) "$CW_NEXT"
CW_TICK=$((CW_NEXT - 1)); cw_tick
CW_TICK=$((CW_NEXT - 1)); cw_tick
check "waiting: third try is 30 s on" 3 "$(runs)"
check "waiting: fourth try is 30 s on" $((CW_TICK + 30)) "$CW_NEXT"
CW_TICK=$((CW_NEXT - 1)); cw_tick
check "waiting: after four tries it goes to every minute" $((CW_TICK + 60)) "$CW_NEXT"
check "waiting: still due after four tries" 1 "$CW_DUE"
n=4
while [ "$CW_DUE" = 1 ] && [ "$n" -lt 40 ]; do CW_TICK=$((CW_NEXT - 1)); cw_tick; n=$((n + 1)); done
check "waiting: gives up after 25 tries" 25 "$(runs)"
check "waiting: and is no longer due" 0 "$CW_DUE"
# a failure is retried only four times
CW_TICK=0; : > "$RUNSF"; OUT="cw: state=error cards=0 wrote=0 reason=boom wall=500ms"
cw_due sleep
n=0
while [ "$CW_DUE" = 1 ] && [ "$n" -lt 40 ]; do CW_TICK=$((CW_NEXT > CW_TICK ? CW_NEXT - 1 : CW_TICK)); cw_tick; n=$((n + 1)); done
check "error: gives up after four tries" 4 "$(runs)"
# a wake: off then on makes it due; staying on or staying off doesn't
CW_DUE=0; CW_AWAKE=1; PREF_MASTER=""; POWER="mWakefulness=Asleep"; cw_wake_check
check "wake: asleep doesn't start it" "0 0" "$CW_DUE $CW_AWAKE"
POWER="mWakefulness=Awake"; cw_wake_check
check "wake: coming on makes it due" "1 1 wake" "$CW_DUE $CW_AWAKE $CW_REASON"
CW_DUE=0; cw_wake_check
check "wake: staying on doesn't" "0" "$CW_DUE"
POWER="mWakefulness=Asleep"; cw_wake_check; POWER="mWakefulness=Awake"; PREF_MASTER=0; cw_wake_check
check "wake: master switch off does nothing" "0" "$CW_DUE"
PREF_MASTER=""
OUT="cw: state=on cards=3 wrote=1 wall=900ms cpu=500ms peak=40000kB"
OUT="cw: state=paused cards=0 wrote=0 reason=the saved-card table changed wall=500ms"
cw_due sleep; : > "$RUNSF"; CW_NEXT=0
cw_tick
check "paused: ran once and stops (nothing to retry)" "1 0" "$(runs) $CW_DUE"

# --- no helper file: due is dropped, nothing runs
CW_DEX="$TMP/missing.dex"; : > "$RUNSF"; cw_due sleep; CW_NEXT=0
cw_tick
check "no cw.dex: nothing runs, no longer due" "0 0" "$(runs) $CW_DUE"
CW_DEX="$TMP/cw.dex"

# --- the working folder
rm -rf "$CWDIR"; : > "$TMP/x"
cw_own
check "working folder is made" yes "$([ -d "$CWDIR" ] && echo yes || echo no)"

[ "$fail" = 0 ] && echo "All Continue Watching script cases pass." || { echo "$fail Continue Watching script case(s) FAILED."; exit 1; }
