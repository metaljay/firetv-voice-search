#!/bin/sh
# Tests the Continue Watching part of module/service.sh with plain sh: the real functions are cut out
# of the script and run against a temporary folder, with the system tools (dumpsys, app_process, stat)
# replaced by stubs. Touches no stick. Run: sh test/cw_script_test.sh   (build.sh test does)
# The Mac's sh and the stick's busybox differ (e.g. -nt with a missing file), so before a release also run it
# there, in a temporary folder: push this file, test/fixtures/cw and module/service.sh to /data/local/tmp/x/{test,module},
# then: su -c 'cd /data/local/tmp/x && TMPDIR=/data/local/tmp/x/tmp ASH_STANDALONE=1 /data/adb/magisk/busybox sh test/cw_script_test.sh'
SERVICE="$(dirname "$0")/../module/service.sh"

fail=0
check() { # label expected actual
    if [ "$2" = "$3" ]; then echo "PASS $1 -> \"$3\""; else echo "FAIL $1 -> \"$3\" (expected \"$2\")"; fail=$((fail + 1)); fi
}

# The text of one top-level function in service.sh.
extract() { awk -v name="$1" '$0 ~ "^" name "\\(\\) \\{" {p=1} p {print} p && /^\}/ {exit}' "$SERVICE"; }

TMP=$(mktemp -d)
trap 'kill $FAKES 2>/dev/null; rm -rf "$TMP"' EXIT
UPD="$TMP/upd"; CWDIR="$TMP/cw"; CW_DEX="$TMP/cw.dex"
mkdir -p "$UPD"
: > "$CW_DEX"

# Stubs
LOG="$TMP/log"; : > "$LOG"
say() { echo "$1" >> "$LOG"; }
own() { :; }
PV_MODE=""; PV_MASTER=""   # what prefs_refresh keeps current; cw_history_check reads these, not a copy of the shell
POWER="mWakefulness=Awake"; TOP="mResumedActivity: ActivityRecord{1 u0 com.amazon.tv.launcher/.ui.HomeActivity_vNext t1}"
DUMPF="$TMP/dumpsys"; : > "$DUMPF"
dumpsys() { echo "$1" >> "$DUMPF"; case "$1" in power) echo "  $POWER" ;; activity) echo "  $TOP" ;; esac; }
dumps() { wc -l < "$DUMPF" | tr -d " "; }
RUNSF="$TMP/runs"; : > "$RUNSF"; OUT="cw: state=on cards=3 wrote=1 wall=900ms cpu=500ms peak=40000kB"
ECHO=0   # 1: the run's own signal is logged during the run (the event reader writes its files while the helper is still going)
app_process() { echo x >> "$RUNSF"; [ "$ECHO" = 1 ] && { : > "$CW_EV_WIPE"; : > "$CW_EV_LEFT"; }; echo "$OUT"; }
nice() { shift 2; "$@"; }   # the real one lowers the priority; here it just runs the command
runs() { wc -l < "$RUNSF" | tr -d " "; }
chown() { :; }; chcon() { :; }; chmod() { :; }
# Amazon's home screen app (running or not) and its two journal files, and a "timeout" that can be missing or can kill the run
CW_HOME_DB="$TMP/home/mbcache.db"; mkdir -p "$TMP/home"; : > "$CW_HOME_DB"; : > "$CW_HOME_DB-wal"; : > "$CW_HOME_DB-shm"
LAUNCHER=1234
pidof() { [ "$1" = com.amazon.tv.launcher ] && [ -n "$LAUNCHER" ] && echo "$LAUNCHER"; }
HAVE_TIMEOUT=1; HANG=0; 
timeout() { # -s KILL <seconds> command...
    [ "$HAVE_TIMEOUT" = 1 ] || return 127
    [ "$4" = true ] && return 0
    echo "$3" > "$TMP/limit"; shift 3
    [ "$HANG" = 1 ] && { echo x >> "$RUNSF"; return 137; }
    "$@"
}

# The memory log: its functions are loaded here (cw_tick and cw_maybe_run call them), off until its own tests.
for f in ml_line ml_up ml_sample ml_top ml_event ml_before ml_end ml_run ml_after ml_periodic ml_rotate ml_tick; do
    [ -n "$(extract $f)" ] || { echo "FAIL could not find $f in service.sh"; exit 1; }
    eval "$(extract $f)"
done
eval "$(grep '^ML_' "$SERVICE")"
ML_FLAG="$TMP/ml_flag"; ML_LOG="$TMP/ml.log"; RUN_VER=9.9
ML_MEMINFO="$TMP/meminfo"; ML_VMSTAT="$TMP/vmstat"; ML_PSI="$TMP/psi"; ML_UPTIME="$TMP/uptime"; ML_PROC="$TMP/mlproc"
iw() { echo "Connected to (on wlan0)"; echo "	freq: 5180"; }
eval "$(extract cw_due)"
eval "$(extract cw_take_request)"
eval "$(extract cw_history_changed)"; eval "$(extract cw_fingerprint)"; eval "$(extract cw_history_check)"
eval "$(extract cw_read_screen)"; eval "$(extract cw_home_showing)"
eval "$(extract cw_own)"
eval "$(extract cw_cache_stamp)"; eval "$(extract cw_refresh_check)"; eval "$(extract cw_watch_check)"
eval "$(extract cw_busy)"; eval "$(extract cw_maybe_run | sed '1,/^cw_maybe_run()/s/^cw_maybe_run()/cw_maybe_run_start()/')"
eval "$(extract cw_run_helper)"; eval "$(extract cw_helper_alive)"; eval "$(extract cw_run_clean)"; eval "$(extract cw_finish)"
# The helper runs beside the loop. For most cases it answers "at once": the run is waited for and finished
# in the same call. SLOW=1 (the cases about running beside the loop) leaves it going, as on the stick.
SLOW=0
cw_maybe_run() {
    cw_maybe_run_start
    if [ "$SLOW" = 0 ] && [ "$CW_RUNNING" = 1 ]; then wait "$CW_RUN_BG"; cw_finish; fi
}
eval "$(extract cw_tick)"
eval "$(extract cw_event_of)"; eval "$(extract cw_reader_loop)"; eval "$(extract cw_is_logcat)"; eval "$(extract cw_reader_stop)"; eval "$(extract cw_events_tick)"
cw_reader_start_real=$(extract cw_reader_start)
for f in cw_event_of cw_reader_loop cw_is_logcat cw_reader_start cw_reader_stop cw_events_tick; do
    [ -n "$(extract $f)" ] || { echo "FAIL could not find $f in service.sh"; exit 1; }
done
# The event reader's files, and a stand-in for the reader itself (any live process will do for the "is it alive" check)
CW_EV_WIPE="$TMP/ev_wipe"; CW_EV_LEFT="$TMP/ev_left"; CW_EV_LCPID="$TMP/ev_lc.pid"; CW_EV_SWITCH="$TMP/ev_switch"; CW_READER=""; CW_EV_NEXT=0; CW_EV_IGNORE=0; CW_EV_SAID=0; CW_LAST_WIPE=-60
STARTS=0
FAKES=""
cw_reader_start() { STARTS=$((STARTS + 1)); sleep 300 >/dev/null 2>&1 & CW_READER=$!; FAKES="$FAKES $!"; return 0; }
for f in cw_due cw_take_request cw_history_changed cw_fingerprint cw_history_check cw_read_screen cw_home_showing cw_own cw_cache_stamp cw_refresh_check cw_watch_check cw_busy cw_maybe_run cw_run_helper cw_helper_alive cw_run_clean cw_finish cw_tick; do
    [ -n "$(extract $f)" ] || { echo "FAIL could not find $f in service.sh"; exit 1; }
done
CACHE=a   # Amazon's cache files' dates, as the script sees them
real_cache_stamp=$(extract cw_cache_stamp)
cw_cache_stamp() { echo "$CACHE"; }

CW_TICK=0; CW_DUE=0; CW_REASON=""; CW_NEXT=0; CW_TRIES=0; CW_HELD=0; CW_FP=""; CW_FP_NEW=""; CW_POS_MOVED=0; CW_LAST_TITLE=-60; CW_STAMP=a; CW_LAST=ok; CW_WATCH=0; CW_ART_AT=0; CW_LAST_RUN=0; CW_JOURNAL_SAID=0; CW_TIMEOUT_OK=""; CW_LIMIT=180
CW_MISS=0; CW_QUIET=0; CW_QUIET_AT=""; CW_QUIET_MAX=180; CW_SWITCH_AT=-15
CW_MEMINFO="$TMP/cw_meminfo"   # not there: nothing is held for swap until a test makes it
CW_RUNNING=0; CW_RUN_BG=""; CW_RUN_REASON=""; CW_RUN_TRIES=0; CW_SAVED_IN_RUN=0
CW_RUN_BASE="$TMP/cw_run"; CW_RUN_OUT="$CW_RUN_BASE.$$"; CW_RUN_PID="$TMP/cw_helper.pid"; CW_PROC="$TMP/hproc"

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

# --- the history check: every 15 s, a cheap fingerprint of which episode each title is on
CW_STREMIO="$TMP/core.xml"; CW_HIST_MARK="$TMP/history.mark"
CW_NUVIO="$TMP/nuvio.pb"; CW_WUPLAY="$TMP/wuplay.pb"; CW_STDIR="$TMP/stdir"; CW_TIVI="$TMP/TvPlayer.db"   # the other covered apps' files: not there until a test makes them
cp "$(dirname "$SERVICE")/../test/fixtures/cw/stremio_core.xml" "$CW_STREMIO"
saved() { touch -t 202001010000 "$CW_HIST_MARK"; }   # the app saved its history: newer than the last look
TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"
reset_hist() { CW_TICK=1000; CW_DUE=0; CW_NEXT=0; CW_FP=""; CW_FP_NEW=""; CW_POS_MOVED=0; CW_LAST_TITLE=-60; CW_LAST_RUN=1000; : > "$RUNSF"; PV_MODE=b; PV_MASTER=""; rm -f "$CW_HIST_MARK"; }
# an episode change (what the fingerprint is for), and a position change (what it ignores)
next_episode() { sed 's/tt0000001:2:3/tt0000001:2:4/' "$CW_STREMIO" > "$CW_STREMIO.new"; mv "$CW_STREMIO.new" "$CW_STREMIO"; }
prev_episode() { sed 's/tt0000001:2:4/tt0000001:2:3/' "$CW_STREMIO" > "$CW_STREMIO.new"; mv "$CW_STREMIO.new" "$CW_STREMIO"; }
moved() { sed "s/timeOffset&quot;:600000/timeOffset\&quot;:$1/" "$CW_STREMIO" > "$CW_STREMIO.new"; mv "$CW_STREMIO.new" "$CW_STREMIO"; }
fp_a=$(cw_fingerprint); next_episode; fp_b=$(cw_fingerprint); prev_episode
check "fingerprint: the same file gives the same print" "$fp_a" "$(cw_fingerprint)"
check "fingerprint: another episode gives another" 1 "$([ "$fp_a" != "$fp_b" ] && echo 1 || echo 0)"
# Stremio re-orders its list on every save (newest first): the same titles in another order are not a change
CW_STREMIO="$TMP/order.xml"
printf '%s' 'a&quot;_id&quot;:&quot;tt1&quot;,&quot;video_id&quot;:&quot;tt1:1:2&quot;,b&quot;_id&quot;:&quot;tt2&quot;,&quot;video_id&quot;:&quot;tt2&quot;' > "$CW_STREMIO"; fp_o1=$(cw_fingerprint)
printf '%s' 'a&quot;_id&quot;:&quot;tt2&quot;,&quot;video_id&quot;:&quot;tt2&quot;,b&quot;_id&quot;:&quot;tt1&quot;,&quot;video_id&quot;:&quot;tt1:1:2&quot;' > "$CW_STREMIO"; fp_o2=$(cw_fingerprint)
check "fingerprint: the same titles in another order give the same print" "$fp_o1" "$fp_o2"
printf '%s' 'a&quot;_id&quot;:&quot;tt2&quot;,&quot;video_id&quot;:&quot;tt2&quot;,b&quot;_id&quot;:&quot;tt1&quot;,&quot;video_id&quot;:&quot;tt1:1:3&quot;' > "$CW_STREMIO"
check "fingerprint: another order and another episode still differ" 1 "$([ "$fp_o1" != "$(cw_fingerprint)" ] && echo 1 || echo 0)"
CW_STREMIO="$TMP/core.xml"
moved 650000; check "fingerprint: a position moving doesn't change it" "$fp_a" "$(cw_fingerprint)"; moved 600000
CW_STREMIO="$TMP/none.xml"; check "fingerprint: no file: still a value, no error" 1 "$([ -n "$(cw_fingerprint)" ] && echo 1 || echo 0)"
CW_STREMIO="$TMP/core.xml"

reset_hist
cw_history_check
check "history: the first look only records" "0 1" "$CW_DUE $([ -n "$CW_FP" ] && echo 1 || echo 0)"
cw_history_check
check "history: file unchanged since the look: nothing" 0 "$CW_DUE"
saved; moved 650000; CW_TICK=1015; cw_history_check
check "history: only the position moved, 15 s after the last run: not due" "0 1" "$CW_DUE $CW_POS_MOVED"
CW_TICK=1300; cw_history_check
check "history: 5 minutes since the last run is no longer enough" 0 "$CW_DUE"
CW_TICK=1899; cw_history_check
check "history: 899 s since the last run: not due" "0 1" "$CW_DUE $CW_POS_MOVED"
CW_TICK=1900; cw_history_check
check "history: 900 s since the last run: a minute run" "1 minute 0" "$CW_DUE $CW_REASON $CW_POS_MOVED"
CW_DUE=0; cw_history_check
check "history: and not asked for again" 0 "$CW_DUE"

# a different episode: asked for at the very next 15 s look
reset_hist; cw_history_check; saved; next_episode; CW_TICK=1015
cw_history_check
check "history: a different episode is due at the next look, 'title'" "1 title" "$CW_DUE $CW_REASON"
# ... and never twice within a minute
CW_DUE=0; saved; prev_episode; CW_TICK=1030; cw_history_check
check "history: another change 15 s later: held back" 0 "$CW_DUE"
CW_TICK=1045; cw_history_check
check "history: still held at 30 s" 0 "$CW_DUE"
CW_TICK=1075; cw_history_check
check "history: asked for once a minute has passed" "1 title" "$CW_DUE $CW_REASON"
CW_DUE=0; CW_TICK=1090; cw_history_check
check "history: and then not again" 0 "$CW_DUE"
# a run for a title that was running a moment ago (position only) doesn't also run for the position
reset_hist; cw_history_check; saved; next_episode; moved 700000; CW_LAST_RUN=0; CW_TICK=1015; cw_history_check
check "history: a title and a position change together: one ask" "1 title 0" "$CW_DUE $CW_REASON $CW_POS_MOVED"
prev_episode; moved 600000

# --- with the screen off no minute run is asked for (the sleep and wake runs read everything); titles still are
reset_hist; cw_history_check; saved; moved 650000; echo off > "$UPD/screen"; CW_TICK=1900; cw_history_check
check "history, screen off: no minute run, the change stays noted" "0 1" "$CW_DUE $CW_POS_MOVED"
CW_TICK=5000; cw_history_check
check "history, screen off: still none much later" "0 1" "$CW_DUE $CW_POS_MOVED"
echo on > "$UPD/screen"; CW_TICK=5015; cw_history_check
check "history, screen on again: the noted change is asked for" "1 minute 0" "$CW_DUE $CW_REASON $CW_POS_MOVED"
reset_hist; cw_history_check; saved; next_episode; echo off > "$UPD/screen"; CW_TICK=1015; cw_history_check
check "history, screen off: a different episode is still a title run" "1 title" "$CW_DUE $CW_REASON"
prev_episode; moved 600000; rm -f "$UPD/screen"

# --- Nuvio's and TiviMate's files: noticed by date (no new program), told apart by size
CW_STREMIO="$TMP/core.xml"
stat() { shift 2; for _f in "$@"; do [ -f "$_f" ] && echo "$_f $(wc -c < "$_f" | tr -d ' ')"; done; }   # stands for: stat -c '%n %s' (the Mac's stat has no -c)
old_look() { touch -t 203001010000 "$CW_HIST_MARK"; }   # a look later than every file: nothing is newer
reset_hist; old_look
check "files: none of the other apps' files exist, Stremio's is older than the look: nothing changed" 1 "$(cw_history_changed && echo 0 || echo 1)"
printf 'one' > "$CW_NUVIO"; saved
check "files: Nuvio's file saved since the look: changed" 0 "$(cw_history_changed; echo $?)"
old_look
check "files: and not again once looked at" 1 "$(cw_history_changed; echo $?)"
printf 'x' > "$CW_TIVI-wal"; saved
check "files: TiviMate's -wal file saved since the look: changed" 0 "$(cw_history_changed; echo $?)"
old_look; rm -f "$CW_TIVI-wal"
printf 'x' > "$CW_TIVI"; saved
check "files: TiviMate's database saved since the look: changed" 0 "$(cw_history_changed; echo $?)"
rm -f "$CW_TIVI"; old_look
rm -f "$CW_HIST_MARK"
check "files: no marker yet and a file there: 'never looked' counts as changed" 0 "$(printf 'x' > "$CW_NUVIO"; cw_history_changed; echo $?)"

# the fingerprint folds in the sizes (not the dates)
printf 'one' > "$CW_NUVIO"; fp_n1=$(cw_fingerprint)
touch -t 203001010000 "$CW_NUVIO"; check "fingerprint: Nuvio's file saved again at the same size: same print" "$fp_n1" "$(cw_fingerprint)"
printf 'one more title' > "$CW_NUVIO"; check "fingerprint: Nuvio's file grew (a new title): another print" 1 "$([ "$fp_n1" != "$(cw_fingerprint)" ] && echo 1 || echo 0)"
printf 'x' > "$CW_TIVI"; fp_t1=$(cw_fingerprint); printf 'xyz' > "$CW_TIVI"
check "fingerprint: TiviMate's database changed size: another print" 1 "$([ "$fp_t1" != "$(cw_fingerprint)" ] && echo 1 || echo 0)"
fp_t2=$(cw_fingerprint); printf 'a lot of write-ahead log' > "$CW_TIVI-wal"
check "fingerprint: TiviMate's -wal file growing doesn't change it" "$fp_t2" "$(cw_fingerprint)"
rm -f "$CW_TIVI" "$CW_TIVI-wal"
check "fingerprint: a covered app that isn't installed adds nothing" "$(printf 'one more title' > "$CW_NUVIO"; cw_fingerprint)" "$(cw_fingerprint)"

# through the 15-second check: a new Nuvio title is a "title" run, a Nuvio position save is a "minute" run
reset_hist; printf 'one' > "$CW_NUVIO"; cw_history_check
check "files: the first look only records" "0 1" "$CW_DUE $([ -n "$CW_FP" ] && echo 1 || echo 0)"
old_look; CW_TICK=1015; cw_history_check
check "files: nothing saved since: nothing" 0 "$CW_DUE"
printf 'one more title' > "$CW_NUVIO"; saved; CW_TICK=1030; cw_history_check
check "files: Nuvio grew (a new title): a title run" "1 title" "$CW_DUE $CW_REASON"
reset_hist; printf 'one' > "$CW_NUVIO"; cw_history_check; printf 'two' > "$CW_NUVIO"; saved; CW_TICK=1015; cw_history_check
check "files: Nuvio saved at the same size (a position): only noted" "0 1" "$CW_DUE $CW_POS_MOVED"
CW_TICK=1900; cw_history_check
check "files: and 15 minutes after the last run: a minute run" "1 minute" "$CW_DUE $CW_REASON"
rm -f "$CW_NUVIO"
# WuPlay's file and SmartTube's per-account files (the glob, no program)
old_look; check "files: WuPlay's file not there: nothing" 1 "$(cw_history_changed; echo $?)"
printf 'one' > "$CW_WUPLAY"; saved
check "files: WuPlay's file saved since the look: changed" 0 "$(cw_history_changed; echo $?)"
fp_w1=$(cw_fingerprint); printf 'one more' > "$CW_WUPLAY"
check "fingerprint: WuPlay's file grew: another print" 1 "$([ "$fp_w1" != "$(cw_fingerprint)" ] && echo 1 || echo 0)"
rm -f "$CW_WUPLAY"; old_look
mkdir -p "$CW_STDIR"; printf 'a' > "$CW_STDIR/acct1_state_updater_data"; printf 'z' > "$CW_STDIR/unrelated"; saved
check "files: a SmartTube state file saved since the look: changed" 0 "$(cw_history_changed; echo $?)"
old_look; rm -f "$CW_STDIR/acct1_state_updater_data"; saved; CW_STREMIO="$TMP/none.xml"
check "files: only an unrelated file in SmartTube's folder: nothing" 1 "$(cw_history_changed; echo $?)"
CW_STREMIO="$TMP/core.xml"
printf 'a' > "$CW_STDIR/acct1_state_updater_data"; fp_s1=$(cw_fingerprint); printf 'abc' > "$CW_STDIR/acct1_state_updater_data"
check "fingerprint: SmartTube's file grew: another print" 1 "$([ "$fp_s1" != "$(cw_fingerprint)" ] && echo 1 || echo 0)"
touch -t 203001010000 "$CW_STDIR/acct1_state_updater_data"; fp_s2=$(cw_fingerprint); touch "$CW_STDIR/acct1_state_updater_data"
check "fingerprint: SmartTube's file saved again at the same size: same print" "$fp_s2" "$(cw_fingerprint)"
check "fingerprint: the account's file name is not in the log" 0 "$(grep -c acct1 "$LOG")"
# a file name with a space or a * must still count (it used to drop out of the list)
printf 'a' > "$CW_STDIR/acct one*_state_updater_data"; fp_q1=$(cw_fingerprint); printf 'abcdef' > "$CW_STDIR/acct one*_state_updater_data"
check "fingerprint: a SmartTube file with a space and a * in its name grew: another print" 1 "$([ "$fp_q1" != "$(cw_fingerprint)" ] && echo 1 || echo 0)"
rm -rf "$CW_STDIR"
CW_STREMIO="$TMP/core.xml"
unset -f stat
# the history check reads the settings kept by prefs_refresh, not a subshell per look
check "history check: no pref call left in cw_history_check" 0 "$(extract cw_history_check | grep -c 'pref ')"

# mode a and the master switch never ask
reset_hist; cw_history_check; saved; next_episode; PV_MODE=a; CW_TICK=1015; cw_history_check
check "mode a: the history check never asks" 0 "$CW_DUE"
PV_MODE=b; PV_MASTER=0; cw_history_check
check "master off: the history check never asks" 0 "$CW_DUE"
PV_MASTER=""; prev_episode
# it runs from the loop every 15th tick only, and the helper then runs (a covered app is in front)
reset_hist; cw_history_check; saved; next_episode; CW_TICK=1017; CW_LAST_TITLE=-60
cw_tick; cw_tick
check "loop: ticks 1018 and 1019 don't look" "0 0" "$CW_DUE $(runs)"
cw_tick
check "loop: tick 1020 looks, and the helper runs" "1 [title]" "$(runs) $(tail -n 1 "$LOG" | sed 's/.* \(\[.*\]\)$/\1/')"
prev_episode
PV_MODE=a   # (the refresh tests below are about Amazon's files, not the history)

# --- the 30-minute refresh runs only when something can have changed
TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"
refresh_at_1800() { CW_TICK=1799; CW_DUE=0; CW_NEXT=0; : > "$RUNSF"; cw_tick; }
CACHE=a; CW_STAMP=a; CW_LAST=ok; CW_ART_AT=0
CW_TICK=1798; CW_DUE=0; : > "$RUNSF"
cw_tick
check "refresh: tick 1799 isn't it" 0 "$(runs)"
cw_tick
check "refresh: tick 1800 with Amazon's files unchanged: no run" "0 0" "$(runs) $CW_DUE"
CACHE=b; refresh_at_1800
check "refresh: Amazon's files changed: runs the helper" 1 "$(runs)"
check "refresh: reason" "[refresh]" "$(tail -n 1 "$LOG" | sed 's/.* \(\[.*\]\)$/\1/')"
check "refresh: the new dates are remembered after the run" b "$CW_STAMP"
refresh_at_1800
check "refresh: and the next 30 minutes it doesn't run again" 0 "$(runs)"
CW_LAST=error; refresh_at_1800
check "refresh: last run failed: runs" 1 "$(runs)"
check "refresh: a good run clears the failure" ok "$CW_LAST"
CW_ART_AT=999999; refresh_at_1800
check "refresh: a picture waiting for a retry does not start the helper by itself (its own timer does)" 0 "$(runs)"
CW_ART_AT=0
TOP="mResumedActivity: ActivityRecord{1 u0 com.amazon.tv.launcher/.ui.HomeActivity_vNext t1}"
CACHE=c; CW_TICK=3598; : > "$RUNSF"; CW_DUE=0
cw_tick; cw_tick
check "refresh: never while the home screen is showing" 0 "$(runs)"
check "refresh: held until it goes away" 1 "$CW_DUE"
TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"
CW_TICK=$((CW_NEXT - 1)); cw_tick
check "refresh: runs once the home screen is away" 1 "$(runs)"

# the stamp itself: dates and sizes of the two cache files, from stat
eval "$real_cache_stamp"
stat() { shift 2; for _f in "$@"; do [ -f "$_f" ] && echo "${MT:-1} $(wc -c < "$_f" | tr -d ' ')"; done; }
CW_HOME_DB="$TMP/mbcache.db"; MT=100
check "stamp: no cache files: empty" "" "$(cw_cache_stamp)"
echo abc > "$CW_HOME_DB"
check "stamp: the database alone" "100 4" "$(cw_cache_stamp)"
echo abcdef > "$CW_HOME_DB-wal"
check "stamp: database and write-ahead file" "100 4 100 7" "$(cw_cache_stamp)"
MT=101
check "stamp: a new date changes it" "101 4 101 7" "$(cw_cache_stamp)"
unset -f stat
cw_cache_stamp() { echo "$CACHE"; }
CW_HOME_DB="$TMP/home/mbcache.db"   # back to the folder with all three files

# --- the row missing: one run, then no timed retries: only when Amazon's cache files change, at most after
# 5 minutes, then 10, 20 and 30 while runs keep finding it missing
minutes() { _m=0; while [ "$_m" -lt "$1" ]; do CW_TICK=$((CW_TICK / 60 * 60 + 59)); cw_tick; _m=$((_m + 1)); done; }
WAITING="cw: state=waiting cards=0 wrote=0 reason=the row isn't saved right now wall=500ms"
GOOD="cw: state=on cards=3 wrote=1 wall=900ms cpu=500ms peak=40000kB"
CW_TICK=0; CW_DUE=0; CW_NEXT=0; CW_WATCH=0; CW_MISS=0; CW_STAMP=a; CACHE=a; : > "$RUNSF"; OUT=$WAITING
cw_due sleep
cw_tick
check "waiting: ran once" 1 "$(runs)"
check "waiting: not due again, watching Amazon's files, no retry count" "0 1 0 1" "$CW_DUE $CW_WATCH $CW_TRIES $CW_MISS"
minutes 40
check "waiting: Amazon's files unchanged: no run in 40 minutes" 1 "$(runs)"
CACHE=b; minutes 1
check "waiting: a change in Amazon's files: one run" 2 "$(runs)"
check "waiting: with the reason 'stamp'" "[stamp]" "$(tail -n 1 "$LOG" | sed 's/.* \(\[.*\]\)$/\1/')"
check "waiting: still missing: still watching, not due" "0 1 2" "$CW_DUE $CW_WATCH $CW_MISS"
minutes 15
check "waiting: nothing more until it changes again" 2 "$(runs)"
# the gaps: a change that keeps coming gives a run after 5, 10, 20, then 30 minutes
gap_after() { # the seconds from the last run to the next one, with Amazon's files changing every time
    # (the watch and the run only, a minute at a time from the last run: the 30-minute check is its own test)
    _from=$CW_LAST_RUN; CW_TICK=$_from; _before=$(runs); _k=0
    while [ "$(runs)" = "$_before" ] && [ "$_k" -lt 60 ]; do CACHE="$CACHE."; CW_TICK=$((CW_TICK + 60)); cw_watch_check; cw_maybe_run; _k=$((_k + 1)); done
    GAP=$((CW_TICK - _from))
}
CW_TICK=59; CW_DUE=0; CW_MISS=0; CW_WATCH=0; CW_LAST=ok; CACHE=a; CW_STAMP=a; : > "$RUNSF"
cw_due refresh; cw_tick
gaps=""; i=0
while [ "$i" -lt 5 ]; do gap_after; gaps="$gaps $GAP"; i=$((i + 1)); done
check "waiting: the gaps between watch runs" " 300 600 1200 1800 1800" "$gaps"
# a wake, a sleep, a switch or a removal starts the spacing afresh; a refresh or a left run doesn't
for why in wake sleep switch remove; do
    CW_MISS=4; cw_due "$why"
    check "waiting: $why resets the spacing" 0 "$CW_MISS"
done
for why in refresh left stamp art; do
    CW_MISS=4; cw_due "$why"
    check "waiting: $why keeps the spacing" 4 "$CW_MISS"
done
CW_DUE=0
CW_MISS=4; cw_due wake; CW_NEXT=0; cw_tick
check "waiting: the run after a wake finds it missing: watching again from 5 minutes" "0 1 1" "$CW_DUE $CW_WATCH $CW_MISS"
gap_after
check "waiting: ... so the next watch run is after 5 minutes" 300 "$GAP"
# a good run ends the watch and resets the spacing
OUT=$GOOD; gap_after
check "waiting: the row is back: runs, stops watching, spacing reset" "0 ok 0" "$CW_WATCH $CW_LAST $CW_MISS"
OUT=$WAITING
cw_due sleep; cw_tick
check "waiting: the next time it goes missing the first gap is 5 minutes again" "1 1" "$CW_MISS $CW_WATCH"
# --- the row missing while a new title is watched about once a minute: no run from a title
rm -f "$UPD/screen"
CW_STREMIO="$TMP/core.xml"; CW_HIST_MARK="$TMP/history.mark"; rm -f "$CW_HIST_MARK"; cp "$(dirname "$SERVICE")/../test/fixtures/cw/stremio_core.xml" "$CW_STREMIO"
CW_TICK=0; CW_DUE=0; CW_NEXT=0; CW_WATCH=0; CW_TRIES=0; CW_MISS=0; CW_LAST=ok; CW_LAST_RUN=0; CW_LAST_TITLE=-60; CW_FP=""; CW_FP_NEW=""; CW_POS_MOVED=0
CW_STAMP=a; CACHE=a; PV_MODE=b; PV_MASTER=""; : > "$RUNSF"; : > "$LOG"
OUT=$WAITING
cw_due sleep
flip=0
while [ "$CW_TICK" -lt 2100 ]; do
    if [ $((CW_TICK % 60)) -eq 0 ] && [ "$CW_TICK" -gt 0 ]; then
        if [ "$flip" = 0 ]; then next_episode; flip=1; else prev_episode; flip=0; fi
        saved
    fi
    cw_tick
done
check "missing row, a new title every minute: the one run only" 1 "$(runs)"
check "missing row, a new title every minute: no run was started by a title" 0 "$(grep -c '\[title\]' "$LOG")"
check "missing row, a new title every minute: watching Amazon's files, not due" "0 1" "$CW_DUE $CW_WATCH"
cw_due minute
check "missing row: a position-moved (minute) reason changes nothing either" "0 1 1" "$CW_DUE $CW_WATCH $(runs)"
cw_due wake
check "missing row: a wake request still makes a run" "1 0 0" "$CW_DUE $CW_WATCH $CW_NEXT"
# with the last run fine, a title still gets its run (the existing behaviour)
CW_LAST=ok; CW_DUE=0; cw_due title
check "last run fine: a title reason still makes the helper due" "1 title" "$CW_DUE $CW_REASON"
CW_LAST=error; CW_DUE=0; cw_due title
check "last run failed: a title reason still makes the helper due" "1 title" "$CW_DUE $CW_REASON"
CW_LAST=waiting; CW_DUE=0; CW_WATCH=0
# --- asleep (the app wrote "off"): the same, one run and then only watching
echo off > "$UPD/screen"
CW_TICK=0; CW_DUE=0; CW_NEXT=0; CW_WATCH=0; CW_MISS=0; CW_STAMP=a; CACHE=a; CW_LAST_RUN=0; : > "$RUNSF"; OUT=$WAITING
cw_due sleep; cw_tick
check "asleep: one run, then watching" "1 0 1" "$(runs) $CW_DUE $CW_WATCH"
minutes 20
check "asleep: Amazon's files unchanged: nothing for 20 minutes" 1 "$(runs)"
CACHE=b; minutes 1
check "asleep: a change after a long quiet time: one run at once" "2 1 0" "$(runs) $CW_WATCH $CW_DUE"
CACHE=c; minutes 1
check "asleep: another change a minute later: not yet" 2 "$(runs)"
minutes 10
check "asleep: ...runs once the 10 minutes have passed" "3 1" "$(runs) $CW_WATCH"
minutes 10
check "asleep: and then nothing" 3 "$(runs)"
cw_due wake; CW_NEXT=0; cw_tick
check "asleep: a wake request runs" "4 1" "$(runs) $CW_WATCH"
rm -f "$UPD/screen"
# a failure is still retried: the run and three more, 30 s apart
CW_TICK=0; : > "$RUNSF"; OUT="cw: state=error cards=0 wrote=0 reason=boom wall=500ms"
cw_due sleep
n=0
gaps=""
while [ "$CW_DUE" = 1 ] && [ "$n" -lt 40 ]; do
    cw_tick
    if [ "$CW_DUE" = 1 ] && [ "$CW_NEXT" -gt "$CW_TICK" ]; then gaps="$gaps $((CW_NEXT - CW_TICK))"; CW_TICK=$((CW_NEXT - 1)); fi
    n=$((n + 1))
done
check "error: gives up after four tries" 4 "$(runs)"
check "error: the retries are 30 s apart" " 30 30 30" "$gaps"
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

# --- the screen state comes from the app's file, not from the system
UPD_SCREEN="$UPD/screen"
CW_TICK=0; CW_DUE=0; CW_NEXT=0; CW_HELD=0; : > "$RUNSF"; : > "$DUMPF"
TOP="mResumedActivity: ActivityRecord{1 u0 com.amazon.tv.launcher/.ui.HomeActivity_vNext t1}"
POWER="mWakefulness=Awake"
echo off > "$UPD_SCREEN"; echo sleep > "$UPD/cw_request"
cw_tick
check "screen file off: the sleep request runs at once" 1 "$(runs)"
check "screen file off: the system is not asked about power or activities" 0 "$(dumps)"
echo on > "$UPD_SCREEN"; echo sleep > "$UPD/cw_request"; : > "$RUNSF"; : > "$DUMPF"
cw_tick
check "screen file on, home screen resumed: held" 0 "$(runs)"
check "screen file on: only the activities are asked, not the power state" "activity" "$(sort -u "$DUMPF" | tr '\n' ' ' | sed 's/ $//')"
TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"
CW_TICK=$((CW_NEXT - 1)); cw_tick
check "screen file on, a covered app in front: runs" 1 "$(runs)"
rm -f "$UPD_SCREEN"; POWER="mWakefulness=Asleep"; : > "$DUMPF"; : > "$RUNSF"
TOP="mResumedActivity: ActivityRecord{1 u0 com.amazon.tv.launcher/.ui.HomeActivity_vNext t1}"
echo sleep > "$UPD/cw_request"; cw_tick
check "no screen file: falls back to asking the system, asleep so it runs" "1 power" "$(runs) $(sort -u "$DUMPF" | tr '\n' ' ' | sed 's/ $//')"
POWER="mWakefulness=Awake"; : > "$RUNSF"; : > "$DUMPF"; CW_DUE=0

# --- a wake request: the first look is 45 seconds on
echo on > "$UPD_SCREEN"; TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"
CW_TICK=100; CW_DUE=0; : > "$RUNSF"
echo wake > "$UPD/cw_request"; cw_tick
check "wake request: due" "1 wake" "$CW_DUE $CW_REASON"
check "wake request: first look 45 ticks after the request" $((CW_TICK + 45)) "$CW_NEXT"
n=0; while [ "$n" -lt 44 ]; do cw_tick; n=$((n + 1)); done
check "wake: nothing runs for 44 ticks" 0 "$(runs)"
cw_tick
check "wake: runs on the 45th tick" "1 146" "$(runs) $CW_TICK"
# a stuck home screen: looked at every 10 s, then every 30 s once it has waited two minutes
TOP="mResumedActivity: ActivityRecord{1 u0 com.amazon.tv.launcher/.ui.HomeActivity_vNext t1}"
CW_TICK=1000; CW_DUE=0; CW_NEXT=0; : > "$RUNSF"; : > "$DUMPF"
cw_due refresh; cw_tick
check "held: looks again in 10 s" $((CW_TICK + 10)) "$CW_NEXT"
n=0; while [ "$CW_TICK" -lt 1119 ]; do cw_tick; n=$((n + 1)); done
CW_TICK=$((CW_NEXT - 1)); cw_tick   # now 120 s after it was first held
check "held for two minutes: next look 30 s on" $((CW_TICK + 30)) "$CW_NEXT"
check "held: still nothing ran" 0 "$(runs)"
CW_DUE=0

# --- the helper is started politely
TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"
cw_due sleep; : > "$RUNSF"; CW_NEXT=0; : > "$TMP/nice"
nice() { echo "$*" > "$TMP/nice"; shift 2; "$@"; }
cw_tick
check "the helper is started with nice -n 10" "-n 10 timeout -s KILL 180 app_process /system/bin com.metaljay.cw.Main run" "$(cat "$TMP/nice")"

# --- the settings are read when the file changes, not every second
PREFS="$TMP/prefs.xml"; PREFS_MARK="$TMP/prefs.mark"
SEDF="$TMP/sed"; : > "$SEDF"
sed() { echo x >> "$SEDF"; command sed "$@"; }
seds() { wc -l < "$SEDF" | tr -d " "; }
eval "$(extract pref)"; eval "$(extract prefs_read)"; eval "$(extract prefs_refresh)"; eval "$(extract sync_helper)"
for f in pref prefs_read prefs_refresh sync_helper; do
    [ -n "$(extract $f)" ] || { echo "FAIL could not find $f in service.sh"; exit 1; }
done
A11Y=""; a11y_enable() { A11Y="$A11Y on"; return 0; }; a11y_disable() { A11Y="$A11Y off"; return 0; }
HELPER_LOCKED=0; LAST_WANT=""; PV_ACTIVE=""; PV_MASTER=""; PV_MODE=""; PV_AGAIN=0
saveprefs() { # the app saved its settings: the file is now newer than the marker
    printf '<map>\n    <string name="active_target">%s</string>\n    <string name="cw_master">%s</string>\n    <string name="cw_mode">%s</string>\n</map>\n' "$1" "$2" "$3" > "$PREFS"
    touch -t 202001010000 "$PREFS_MARK"
}
step() { prefs_refresh; sync_helper; cw_tick; }   # what one second of the loop does
saveprefs stremio 1 b
step
check "settings: first read" "stremio 1 b" "$(pref active_target) $(pref cw_master) $(pref cw_mode)"
check "settings: the first read costs one sed" 1 "$(seds)"
step; step
check "settings: and one more the next second, in case a save came in the same second" 2 "$(seds)"
: > "$SEDF"; : > "$DUMPF"; : > "$RUNSF"; CW_DUE=0; CW_TICK=0
n=0; while [ "$n" -lt 120 ]; do step; n=$((n + 1)); done
check "120 idle ticks: sed never starts" 0 "$(seds)"
check "120 idle ticks: dumpsys never starts" 0 "$(dumps)"
check "120 idle ticks: the helper never starts" 0 "$(runs)"
saveprefs tivimate 0 a
step
check "a settings change is picked up within one tick" "tivimate 0 a" "$(pref active_target) $(pref cw_master) $(pref cw_mode)"
check "sync_helper switches the TiviMate helper on" " off on" "$A11Y"
saveprefs stremio 1 b
step
check "and off again" " off on off" "$A11Y"
rm -f "$PREFS"; step; step; : > "$SEDF"; step
check "no settings file: nothing is read" 0 "$(seds)"
unset -f sed

# --- a picture waiting for a retry: "art=<seconds>" in the result schedules one "art" run
TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"
CW_TICK=500; CW_DUE=0; CW_NEXT=0; CW_WATCH=0; CW_ART_AT=0; : > "$RUNSF"
OUT="cw: state=on cards=3 wrote=1 wall=900ms cpu=500ms peak=40000kB pss=20000kB art=600"
cw_due sleep; cw_tick
check "art: the run that reports it" "1 $((CW_TICK + 600))" "$(runs) $CW_ART_AT"
OUT="cw: state=on cards=3 wrote=0 wall=900ms cpu=500ms peak=40000kB pss=20000kB"
n=0; while [ "$CW_TICK" -lt $((CW_ART_AT - 1)) ]; do cw_tick; n=$((n + 1)); done
check "art: nothing runs before it is due" 1 "$(runs)"
cw_tick
check "art: runs at the right tick" "2 [art]" "$(runs) $(tail -n 1 "$LOG" | sed 's/.* \(\[.*\]\)$/\1/')"
check "art: and not again once the picture is final" "0 0" "$CW_ART_AT $CW_DUE"
OUT="cw: state=on cards=3 wrote=1 wall=900ms cpu=500ms peak=40000kB pss=20000kB art=30"
cw_due sleep; cw_tick
check "art: never sooner than 2 minutes" "$((CW_TICK + 120))" "$CW_ART_AT"
OUT="cw: state=on cards=3 wrote=1 art=abc"
cw_due sleep; cw_tick
check "art: garbage is ignored" "0" "$CW_ART_AT"
# an art run is held while the home screen shows, like any other
OUT="cw: state=on cards=3 wrote=1 art=120"
cw_due sleep; cw_tick
TOP="mResumedActivity: ActivityRecord{1 u0 com.amazon.tv.launcher/.ui.HomeActivity_vNext t1}"; echo on > "$UPD_SCREEN"
: > "$RUNSF"; CW_TICK=$((CW_ART_AT - 1)); cw_tick
check "art: held while the home screen is showing" "0 1 art" "$(runs) $CW_DUE $CW_REASON"
TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"
OUT="cw: state=on cards=3 wrote=1"
CW_TICK=$((CW_NEXT - 1)); cw_tick
check "art: runs once the home screen is away" "1 0" "$(runs) $CW_DUE"
rm -f "$UPD_SCREEN"

# --- Amazon's journal files: the helper never runs when it could create them itself
TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"; rm -f "$UPD_SCREEN"
OUT="cw: state=on cards=3 wrote=1"; : > "$RUNSF"; : > "$LOG"
LAUNCHER=""; cw_due sleep; CW_TICK=$((CW_TICK + 1)); cw_maybe_run
check "journal: the home screen app isn't running: no run, still due" "0 1" "$(runs) $CW_DUE"
check "journal: ... looked at again in 30 s" "$((CW_TICK + 30))" "$CW_NEXT"
check "journal: ... and the hold is logged" 1 "$(grep -c 'cw: held' "$LOG")"
CW_TICK=$((CW_NEXT)); cw_maybe_run
check "journal: still held, logged only once" "0 1" "$(runs) $(grep -c 'cw: held' "$LOG")"
LAUNCHER=1234; rm -f "$CW_HOME_DB-wal"; CW_TICK=$((CW_NEXT)); cw_maybe_run
check "journal: -wal file missing: no run" 0 "$(runs)"
: > "$CW_HOME_DB-wal"; rm -f "$CW_HOME_DB-shm"; CW_TICK=$((CW_NEXT)); cw_maybe_run
check "journal: -shm file missing: no run" 0 "$(runs)"
: > "$CW_HOME_DB-shm"; CW_TICK=$((CW_NEXT)); cw_maybe_run
check "journal: all there: runs" "1 0 0" "$(runs) $CW_DUE $CW_JOURNAL_SAID"

# --- the time limit
OUT="cw: state=on cards=3 wrote=1"; : > "$RUNSF"; : > "$LOG"; CW_TIMEOUT_OK=""; rm -f "$TMP/limit"
cw_due sleep; CW_TICK=$((CW_TICK + 1)); cw_maybe_run
check "limit: the helper runs under timeout with the 180 s limit" "180 1 1" "$(cat "$TMP/limit" 2>/dev/null) $CW_TIMEOUT_OK $(runs)"
HANG=1; : > "$RUNSF"; : > "$LOG"; CW_TRIES=0
cw_due sleep; CW_TICK=$((CW_TICK + 1)); cw_maybe_run
check "limit: a killed run is logged as a time-out" "cw: state=error reason=timed out after 180 s [sleep]" "$(tail -n 1 "$LOG")"
check "limit: ... counts as a failure (retried, not 'ok')" "error 1" "$CW_LAST $CW_TRIES"
HANG=0
# no usable timeout here: runs without it, says so once
HAVE_TIMEOUT=0; CW_TIMEOUT_OK=""; : > "$RUNSF"; : > "$LOG"; rm -f "$TMP/limit"
cw_due sleep; CW_TICK=$((CW_TICK + 1)); cw_maybe_run
check "limit: no timeout command: still runs, without a limit" "1 0" "$(runs) $CW_TIMEOUT_OK$(cat "$TMP/limit" 2>/dev/null)"
check "limit: ... and the log says so" 1 "$(grep -c 'no timeout command' "$LOG")"
HAVE_TIMEOUT=1; CW_TIMEOUT_OK=""
# the helper found the home screen in front just before writing: held, looked at again in 10 s, no failure counted
OUT="cw: state=held cards=0 wrote=0 reason=the home screen came to the front"
CW_TRIES=0; CW_LAST=ok; cw_due sleep; CW_TICK=$((CW_TICK + 1)); cw_maybe_run
check "held by the helper: still due, back in 10 s, no failure counted" "1 $((CW_TICK + 10)) 0 ok" "$CW_DUE $CW_NEXT $CW_TRIES $CW_LAST"
OUT="cw: state=on cards=3 wrote=1"; CW_DUE=0

# --- the working folder
rm -rf "$CWDIR"; : > "$TMP/x"
cw_own
check "working folder is made" yes "$([ -d "$CWDIR" ] && echo yes || echo no)"

# a link in the working folder is never followed or handed over: only real files go through own()
OWNED="$TMP/owned"; : > "$OWNED"
own() { echo "$1" >> "$OWNED"; }
echo real > "$CWDIR/real.json"; echo secret > "$TMP/outside"; ln -s "$TMP/outside" "$CWDIR/link.json"
cw_own
check "cw_own: the real file is handed over, the link is not" "real.json" "$(sed 's/.*\///' "$OWNED" | tr '\n' ' ' | sed 's/ $//')"
rm -rf "$CWDIR"; ln -s "$TMP" "$CWDIR"
cw_own
check "cw_own: the folder itself being a link is replaced by a real folder" "yes no" "$([ -d "$CWDIR" ] && echo yes || echo no) $([ -L "$CWDIR" ] && echo yes || echo no)"
check "cw_own: uses chown -h" 1 "$(grep -c 'chown -h' "$SERVICE")"
own() { :; }

# --- uninstall takes our cards away (the same code path as the master switch off) and no longer has a stray blank line
UNINST="$(dirname "$0")/../module/uninstall.sh"
check "uninstall: runs the helper's clear command" 1 "$(grep -c 'com.metaljay.cw.Main clear' "$UNINST")"
check "uninstall: waits for the home screen app and its journal files first" 1 "$(grep -c -e '-wal' "$UNINST")"
check "uninstall: no double blank line" 0 "$(awk 'NF==0 && prev==0 {n++} {prev=NF} END {print n+0}' "$UNINST")"
sh -n "$UNINST"; check "uninstall: parses" 0 $?

# --- the marker files live in the app's own folder (root must not follow a link planted in /data/local/tmp)
check "no marker file under /data/local/tmp" 0 "$(grep -c 'local/tmp/vs_' "$SERVICE")"
check "markers are in the app's folder" 2 "$(grep -c -E '^(PREFS_MARK|CW_HIST_MARK)=\$UPD/' "$SERVICE")"
# --- busybox's "[ a -nt b ]" is FALSE when b does not exist (the Mac's sh says true), so every "-nt"
# against a marker file must test for a missing marker first. Found on the stick: with the marker never
# made, the settings were never read and the history never noticed.
bad=$(grep -n -e ' -nt ' "$SERVICE" | grep -v -e '! -e' | head -3)
check "every -nt in service.sh tests for a missing marker first" "" "$bad"
HM="$TMP/hist.mark"; CW_STREMIO="$TMP/core.xml"; CW_HIST_MARK="$HM"
rm -f "$HM"; echo x > "$CW_STREMIO"
cw_history_changed; check "history: no marker yet counts as changed" 0 $?
touch "$HM"; cw_history_changed; check "history: marker newer than the file is not a change" 1 $?
rm -f "$CW_STREMIO"; rm -f "$HM"; cw_history_changed; check "history: no history file is not a change" 1 $?
PREFS="$TMP/voice_search.xml"; PREFS_MARK="$TMP/prefs.mark"; PV_AGAIN=0
echo '<string name="cw_mode">b</string>' > "$PREFS"; rm -f "$PREFS_MARK"
prefs_refresh; check "prefs: read with no marker yet, marker made" "b yes" "$PV_MODE $([ -e "$PREFS_MARK" ] && echo yes || echo no)"


# --- the event reader: what a log line means
cw_kind() { cw_event_of "$1"; echo "${CW_EV_KIND:-none}"; }
M="12-20 19:54:22.955 I/MediaBrowseCacheContext(23885):"
check "event: Amazon's own wipe line" wipe "$(cw_kind "$M Removing all objects with tags: [cw/home] from the cache.")"
check "event: several tags, cw/home in the middle" wipe "$(cw_kind "$M Removing all objects with tags: [amzn1.p11cat.merged-video.6966..., cw/prime_video, cw/home, viewingOptions] from the cache.")"
check "event: cw/home last in the list" wipe "$(cw_kind "$M Removing all objects with tags: [cw/prime_video, cw/home] from the cache.")"
check "event: cw/home first in the list" wipe "$(cw_kind "$M Removing all objects with tags: [cw/home, viewingOptions] from the cache.")"
check "event: cw/prime_video alone is not a wipe" none "$(cw_kind "$M Removing all objects with tags: [cw/prime_video] from the cache.")"
check "event: a tag that only starts with cw/home is not a wipe" none "$(cw_kind "$M Removing all objects with tags: [cw/home_x, cw/other] from the cache.")"
check "event: another line from the same tag is not a wipe" none "$(cw_kind "12-20 19:54:22.916 I/CacheBustingSynchronousReceiver(23885): Received a cache busting notification synchronously")"
check "event: a line about other cache objects is not a wipe" none "$(cw_kind "$M Inserting objects with tags: [cw/home] into the cache.")"
check "event: the home screen app pausing is left" left "$(cw_kind "12-20 19:41:41.161 I/wm_pause_activity(  641): [0,7978036,com.amazon.tv.launcher/.ui.HomeActivity_vNext,userLeaving=true]")"
check "event: another app pausing is not left" none "$(cw_kind "12-20 19:41:41.161 I/wm_pause_activity(  641): [0,7978036,com.stremio.one/.MainActivity,userLeaving=true]")"
check "event: an empty line is nothing" none "$(cw_kind "")"
rm -f "$CW_EV_WIPE" "$CW_EV_LEFT"
printf '%s\n' "$M Removing all objects with tags: [cw/prime_video] from the cache." | cw_reader_loop
check "reader loop: a prime_video-only line writes nothing" "no no" "$([ -e "$CW_EV_WIPE" ] && echo yes || echo no) $([ -e "$CW_EV_LEFT" ] && echo yes || echo no)"
printf '%s\n' "$M Removing all objects with tags: [amzn1.x, cw/prime_video, cw/home, viewingOptions] from the cache." | cw_reader_loop
check "reader loop: a multi-tag wipe line is recorded as a wipe" "yes no" "$([ -e "$CW_EV_WIPE" ] && echo yes || echo no) $([ -e "$CW_EV_LEFT" ] && echo yes || echo no)"
printf '%s\n' "12-20 19:41:41.161 I/wm_pause_activity(  641): [0,1,com.amazon.tv.launcher/.ui.HomeActivity_vNext,userLeaving=true]" | cw_reader_loop
check "reader loop: the launcher pausing is recorded as left" "yes yes" "$([ -e "$CW_EV_WIPE" ] && echo yes || echo no) $([ -e "$CW_EV_LEFT" ] && echo yes || echo no)"
rm -f "$CW_EV_WIPE" "$CW_EV_LEFT"
printf '%s\n' "12-20 19:41:41.161 I/wm_pause_activity(  641): [0,1,com.stremio.one/.MainActivity,userLeaving=true]" | cw_reader_loop
check "reader loop: another app pausing records nothing" "no no" "$([ -e "$CW_EV_WIPE" ] && echo yes || echo no) $([ -e "$CW_EV_LEFT" ] && echo yes || echo no)"

# --- the event reader: the cleanup can only find its own logcat
mkdir -p "$TMP/proc/11" "$TMP/proc/12" "$TMP/proc/13"
printf 'logcat\0-v\0time\0-b\0main,events\0-T\0001\0-s\0MediaBrowseCacheContext:I\0wm_pause_activity:I\0' > "$TMP/proc/11/cmdline"
printf 'logcat\0-v\0time\0-s\0IME-FireTVIME:I\0-T\0001\0' > "$TMP/proc/12/cmdline"
printf 'logcat\0-b\0all\0' > "$TMP/proc/13/cmdline"
cw_is_logcat_t() { extract cw_is_logcat | sed "s|/proc/|$TMP/proc/|g"; }
kb_is_logcat_t() { extract kb_is_logcat | sed "s|/proc/|$TMP/proc/|g"; }
eval "$(cw_is_logcat_t)"; eval "$(kb_is_logcat_t)"
check "cleanup: the event reader's logcat is matched by the event reader" yes "$(cw_is_logcat 11 && echo yes || echo no)"
check "cleanup: the keyboard reader's logcat is not matched by the event reader" no "$(cw_is_logcat 12 && echo yes || echo no)"
check "cleanup: some other logcat is not matched by the event reader" no "$(cw_is_logcat 13 && echo yes || echo no)"
check "cleanup: the event reader's logcat is not matched by the keyboard's check" no "$(kb_is_logcat 11 && echo yes || echo no)"
check "cleanup: the keyboard's own logcat still is" yes "$(kb_is_logcat 12 && echo yes || echo no)"
check "reader: the logcat line is the tested form, and never clears or resizes a buffer" "1 0" "$(printf '%s\n' "$cw_reader_start_real" | grep -c 'logcat -v time -b main,events -T 1 -s MediaBrowseCacheContext:I wm_pause_activity:I') $(printf '%s\n' "$cw_reader_start_real" | grep -c -e 'logcat -c' -e ' -G ' -e ' -c ')"

# --- the event reader: kept going while Continue Watching is on, stopped when it is off
evreset() { rm -f "$CW_EV_WIPE" "$CW_EV_LEFT"; CW_TICK=1000; CW_DUE=0; CW_REASON=""; CW_NEXT=0; CW_LAST=ok; CW_LAST_WIPE=-60; CW_LAST_RUN=0; CW_EV_IGNORE=0; CW_STAMP=a; CACHE=a; CW_WATCH=0; CW_TRIES=0; CW_HELD=0; ECHO=0; rm -f "$UPD/screen"; }
evreset; PV_MASTER=1
[ -n "$CW_READER" ] && kill "$CW_READER" 2>/dev/null; CW_READER=""; STARTS=0
cw_events_tick
check "reader: started when Continue Watching is on" "1 yes" "$STARTS $([ -n "$CW_READER" ] && kill -0 "$CW_READER" 2>/dev/null && echo yes)"
cw_events_tick
check "reader: not started twice" 1 "$STARTS"
_rd=$CW_READER; kill "$_rd" 2>/dev/null; sleep 1
CW_EV_NEXT=0; : > "$LOG"; cw_events_tick
check "reader: a dead one is noted and not restarted for 10 s" "1 1" "$STARTS $(grep -c 'event watcher stopped' "$LOG")" 
: > "$CW_EV_WIPE"
CW_TICK=$((CW_TICK + 10)); cw_events_tick
check "reader: a dead one is restarted after 10 s" 2 "$STARTS"
check "reader: events seen in the first 2 s are dropped (logcat replays its last line)" "no 0" "$([ -e "$CW_EV_WIPE" ] && echo yes || echo no) $CW_DUE"
_rd=$CW_READER; : > "$CW_EV_WIPE"; : > "$CW_EV_LEFT"
PV_MASTER=0; cw_events_tick
check "reader: Continue Watching off stops it and removes its files" "gone no no" "$(kill -0 "$_rd" 2>/dev/null && echo alive || echo gone) $([ -e "$CW_EV_WIPE" ] && echo yes || echo no) $([ -e "$CW_EV_LEFT" ] && echo yes || echo no)"
check "reader: ... and its pid is forgotten" "" "$CW_READER"
PV_MASTER=1; CW_DEX="$TMP/missing.dex"; STARTS=0; cw_events_tick
check "reader: no cw.dex, no reader" 0 "$STARTS"
CW_DEX="$TMP/cw.dex"; cw_events_tick
check "reader: cw.dex present again, reader again" 1 "$STARTS"

# --- a wipe
evreset; CW_EV_IGNORE=0; : > "$CW_EV_WIPE"
cw_events_tick
check "wipe: a run is due, reason wipe, about 5 s later" "1 wipe 5" "$CW_DUE $CW_REASON $((CW_NEXT - CW_TICK))"
check "wipe: the event is used up" no "$([ -e "$CW_EV_WIPE" ] && echo yes || echo no)"
_w1=$CW_NEXT; CW_TICK=$((CW_TICK + 2)); : > "$CW_EV_WIPE"; cw_events_tick
check "wipe: a second one while the run is on its way changes nothing" "1 wipe 0" "$CW_DUE $CW_REASON $((CW_NEXT - _w1))"
CW_TICK=$((CW_TICK + 18)); CW_DUE=0; CW_LAST_RUN=$((CW_TICK - 15)); : > "$CW_EV_WIPE"; cw_events_tick
check "wipe: one within a minute of the last wipe run is put off until the minute is up, not dropped" "1 wipe 45" "$CW_DUE $CW_REASON $((CW_NEXT - CW_TICK))"
CW_TICK=$((CW_TICK + 120)); CW_DUE=0; CW_LAST_RUN=$((CW_TICK - 60)); : > "$CW_EV_WIPE"; cw_events_tick
check "wipe: one well after the last is 5 s away again" "1 wipe 5" "$CW_DUE $CW_REASON $((CW_NEXT - CW_TICK))"
evreset; CW_LAST=waiting; : > "$CW_EV_WIPE"; cw_events_tick
check "wipe: ignored while the row is known to be missing" "0 no" "$CW_DUE $([ -e "$CW_EV_WIPE" ] && echo yes || echo no)"
evreset; CW_LAST_RUN=$((CW_TICK - 1)); : > "$CW_EV_WIPE"; cw_events_tick
check "wipe: a late echo of our own run (within 3 s) is not a wipe" 0 "$CW_DUE"
evreset; CW_DUE=1; CW_REASON=sleep; CW_TRIES=2; CW_WATCH=1; : > "$CW_EV_WIPE"; cw_events_tick
check "wipe: a new run starts the retry count afresh" "wipe 0 0" "$CW_REASON $CW_TRIES $CW_WATCH"
# end to end: the wipe runs the helper about 5 s on, with another app in front
evreset; TOP="mResumedActivity: ActivityRecord{1 u0 com.stremio.one/.MainActivity t2}"; : > "$RUNSF"; OUT="cw: state=on cards=3 wrote=1"
: > "$CW_EV_WIPE"; CW_EV_IGNORE=0; PV_MASTER=1
cw_tick; _r0=$(runs)
CW_TICK=$((CW_TICK + 3)); cw_tick; _r1=$(runs)
CW_TICK=$((CW_TICK + 3)); cw_tick; _r2=$(runs)
check "wipe: nothing at once, nothing after 4 s, the run after 5 s" "0 0 1" "$_r0 $_r1 $_r2"
TOP="mResumedActivity: ActivityRecord{1 u0 com.amazon.tv.launcher/.ui.HomeActivity_vNext t1}"

# --- the home screen leaving the front
evreset; : > "$CW_EV_LEFT"; CACHE=b; cw_events_tick
check "left: Amazon's files changed since our last run: a run in 15 s" "1 left 15" "$CW_DUE $CW_REASON $((CW_NEXT - CW_TICK))"
evreset; : > "$CW_EV_LEFT"; CACHE=a; cw_events_tick
check "left: files unchanged: nothing" "0 no" "$CW_DUE $([ -e "$CW_EV_LEFT" ] && echo yes || echo no)"
evreset; CW_DUE=1; CW_REASON=title; CW_NEXT=$((CW_TICK + 30)); CW_HELD=$((CW_TICK - 5)); : > "$CW_EV_LEFT"; CACHE=b; cw_events_tick
check "left: a run already due (and held) is left as it is" "title $((CW_TICK + 30)) $((CW_TICK - 5))" "$CW_REASON $CW_NEXT $CW_HELD"
evreset; : > "$RUNSF"; TOP="mResumedActivity: ActivityRecord{1 u0 com.stremio.one/.MainActivity t2}"; : > "$CW_EV_LEFT"; CACHE=b; OUT="cw: state=on cards=3 wrote=1"
cw_tick; CW_TICK=$((CW_TICK + 13)); cw_tick; _r1=$(runs); cw_tick; _r2=$(runs)
check "left: end to end, the run comes after 15 s, not before" "0 1" "$_r1 $_r2"
TOP="mResumedActivity: ActivityRecord{1 u0 com.amazon.tv.launcher/.ui.HomeActivity_vNext t1}"

# --- our own signal's echo
evreset; TOP="mResumedActivity: ActivityRecord{1 u0 com.stremio.one/.MainActivity t2}"; : > "$RUNSF"; OUT="cw: state=on cards=3 wrote=1"
ECHO=1; cw_due sleep; CW_NEXT=0; cw_maybe_run
check "echo: events recorded during a helper run are thrown away after it" "1 no no" "$(runs) $([ -e "$CW_EV_WIPE" ] && echo yes || echo no) $([ -e "$CW_EV_LEFT" ] && echo yes || echo no)"
cw_events_tick
check "echo: so nothing is due afterwards (no loop)" 0 "$CW_DUE"
ECHO=0

# --- unknown output is not success
evrun() { evreset; TOP="mResumedActivity: ActivityRecord{1 u0 com.stremio.one/.MainActivity t2}"; : > "$RUNSF"; : > "$LOG"; cw_due sleep; CW_NEXT=0; cw_maybe_run; }
OUT=""; evrun
check "output: nothing at all is an error, retried" "error 1 1" "$CW_LAST $CW_DUE $CW_TRIES"
check "output: ... and logged as one" "cw: state=error reason=no usable answer from the helper (nothing) [sleep]" "$(tail -n 1 "$LOG")"
OUT="Exception in thread main java.lang.NoClassDefFoundError: com/metaljay/cw/Runner"; evrun
check "output: a crash line is an error" "error 1" "$CW_LAST $CW_DUE"
check "output: ... and the log says what it saw (no '=' kept, 80 characters at most)" "cw: state=error reason=no usable answer from the helper (Exception in thread main java.lang.NoClassDefFoundError: com/metaljay/cw/Runner) [sleep]" "$(tail -n 1 "$LOG")"
OUT="cw: unknown command"; evrun
check "output: 'cw: unknown command' is an error" "error" "$CW_LAST"
OUT="cw: state=on cards=3 wrote=1
WARNING: linker: something the system printed afterwards"; evrun
check "output: a line printed after the helper's answer doesn't hide it" "ok 0" "$CW_LAST $CW_DUE"
OUT="cw: state=on cards=3 wrote=1"; evrun
check "output: state=on is ok" "ok 0" "$CW_LAST $CW_DUE"
OUT="cw: state=off cards=0 wrote=0"; evrun
check "output: state=off is ok" "ok 0" "$CW_LAST $CW_DUE"
OUT="cw: state=paused cards=0 wrote=0 reason=the saved-card table changed"; evrun
check "output: state=paused is ok, nothing to retry" "ok 0" "$CW_LAST $CW_DUE"
OUT="garbage"; evreset; TOP="mResumedActivity: ActivityRecord{1 u0 com.stremio.one/.MainActivity t2}"; : > "$RUNSF"; cw_due sleep
n=0; while [ "$CW_DUE" = 1 ] && [ "$n" -lt 40 ]; do CW_TICK=$((CW_NEXT > CW_TICK ? CW_NEXT - 1 : CW_TICK)); cw_tick; n=$((n + 1)); done
check "output: garbage is retried four times, then left to the 30-minute check" "4 error" "$(runs) $CW_LAST"
TOP="mResumedActivity: ActivityRecord{1 u0 com.amazon.tv.launcher/.ui.HomeActivity_vNext t1}"
OUT="cw: state=on cards=3 wrote=1 wall=900ms cpu=500ms peak=40000kB"
kill $CW_READER 2>/dev/null; PV_MASTER=""

# --- a quieter moment: a run that can wait is held on low swap and just after an app switch
swap() { printf 'MemTotal:        1740000 kB\nSwapTotal:        %s kB\nSwapFree:          %s kB\n' "$1" "$2" > "$CW_MEMINFO"; }
quiet_start() { # reason: a due run with another app in front, the screen on
    CW_TICK=1000; CW_DUE=0; CW_NEXT=0; CW_HELD=0; CW_QUIET=0; CW_QUIET_AT=""; CW_SWITCH_AT=-15; CW_LAST=ok; CW_WATCH=0; CW_TRIES=0; CW_ART_AT=0
    : > "$RUNSF"; rm -f "$CW_EV_WIPE" "$CW_EV_LEFT" "$CW_EV_SWITCH"
    OUT="cw: state=on cards=3 wrote=1"; TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"; echo on > "$UPD/screen"
    cw_due "$1"
}
run_until() { while [ "$CW_TICK" -lt "$1" ] && [ "$(runs)" = 0 ]; do CW_TICK=$((CW_TICK + 1)); cw_maybe_run; done; }
PV_MODE=a; PV_MASTER=1
for why in wipe left title minute refresh stamp art; do
    swap 819196 40000; quiet_start $why; cw_maybe_run
    check "quiet: $why is held on low swap, looked at again in 10 s" "0 1 $((CW_TICK + 10))" "$(runs) $CW_DUE $CW_NEXT"
done
for why in boot sleep wake remove switch; do
    swap 819196 0; quiet_start $why; CW_SWITCH_AT=$CW_TICK; cw_maybe_run
    check "quiet: $why is never held" 1 "$(runs)"
done
swap 819196 40960; quiet_start title; cw_maybe_run
check "quiet: free swap at 5% or more: not held" 1 "$(runs)"
swap 819196 40959; quiet_start title; cw_maybe_run
check "quiet: just under 5%: held" 0 "$(runs)"
swap 0 0; quiet_start title; cw_maybe_run
check "quiet: no swap: not held" 1 "$(runs)"
rm -f "$CW_MEMINFO"; quiet_start title; cw_maybe_run
check "quiet: nothing to read: not held" 1 "$(runs)"
printf 'MemTotal: 1 kB\n' > "$CW_MEMINFO"; quiet_start title; cw_maybe_run
check "quiet: no swap lines: not held" 1 "$(runs)"
swap 819196 0; quiet_start title; echo off > "$UPD/screen"; cw_maybe_run
check "quiet: screen off: not held" 1 "$(runs)"
swap 819196 0; quiet_start title; cw_maybe_run; run_until 2000
check "quiet: it runs anyway after 180 s" "1 1180" "$(runs) $CW_TICK"
check "quiet: and the count starts afresh" 0 "$CW_QUIET"
swap 819196 0; quiet_start title; cw_maybe_run; run_until 1025; swap 819196 500000; run_until 2000
check "quiet: runs at the next look once the swap is free again" "1 1030" "$(runs) $CW_TICK"
# a new request while held doesn't start the 180 s again
swap 819196 0; quiet_start title; cw_maybe_run
n=0; while [ "$CW_TICK" -lt 2000 ] && [ "$(runs)" = 0 ]; do CW_TICK=$((CW_TICK + 1)); n=$((n + 1)); [ $((n % 50)) = 0 ] && cw_due title; cw_maybe_run; done
check "quiet: new requests while held don't put it off past 180 s" 1 "$([ "$CW_TICK" -ge 1180 ] && [ "$CW_TICK" -le 1190 ] && echo 1 || echo "$CW_TICK")"
# waiting for the home screen to go away doesn't count
swap 819196 0; quiet_start title; cw_maybe_run; run_until 1100
TOP="mResumedActivity: ActivityRecord{1 u0 com.amazon.tv.launcher/.ui.HomeActivity_vNext t1}"; run_until 1600
TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"; _back=$CW_TICK; run_until 2500
check "quiet: time at the home screen is not counted (about 80 s more once it is away)" 1 "$([ $((CW_TICK - _back)) -ge 80 ] && [ $((CW_TICK - _back)) -le 120 ] && echo 1 || echo "$((CW_TICK - _back))")"
# the hold ends while the home screen is showing: still not run
swap 819196 0; quiet_start title; cw_maybe_run
swap 819196 500000; TOP="mResumedActivity: ActivityRecord{1 u0 com.amazon.tv.launcher/.ui.HomeActivity_vNext t1}"; CW_TICK=1010; cw_maybe_run
check "quiet: after the hold the home screen is looked at again" "0 1" "$(runs) $CW_DUE"
# an app switch: held for 15 s after it
rm -f "$CW_MEMINFO"; quiet_start title; CW_SWITCH_AT=$CW_TICK; cw_maybe_run
check "quiet: just after an app switch: held" "0 1" "$(runs) $CW_DUE"
CW_TICK=1014; CW_NEXT=0; cw_maybe_run
check "quiet: 14 s after: still held" 0 "$(runs)"
CW_TICK=1015; CW_NEXT=0; cw_maybe_run
check "quiet: 15 s after: runs" 1 "$(runs)"
# the event reader marks a switch for any app pausing, and the loop takes note of it
rm -f "$CW_EV_SWITCH" "$CW_EV_WIPE" "$CW_EV_LEFT"
printf '%s\n' "12-20 19:41:41.161 I/wm_pause_activity(  641): [0,1,com.stremio.one/.MainActivity,userLeaving=true]" | cw_reader_loop
check "reader loop: any app pausing marks a switch, not 'left'" "yes no" "$([ -e "$CW_EV_SWITCH" ] && echo yes || echo no) $([ -e "$CW_EV_LEFT" ] && echo yes || echo no)"
rm -f "$CW_EV_SWITCH"
printf '%s\n' "12-20 19:41:41.161 I/wm_pause_activity(  641): [0,1,com.amazon.tv.launcher/.ui.HomeActivity_vNext,userLeaving=true]" | cw_reader_loop
check "reader loop: the home screen pausing marks both" "yes yes" "$([ -e "$CW_EV_SWITCH" ] && echo yes || echo no) $([ -e "$CW_EV_LEFT" ] && echo yes || echo no)"
rm -f "$CW_EV_SWITCH" "$CW_EV_LEFT"
printf '%s\n' "$M Removing all objects with tags: [cw/home] from the cache." | cw_reader_loop
check "reader loop: a wipe line is no switch" no "$([ -e "$CW_EV_SWITCH" ] && echo yes || echo no)"
_old_reader=$CW_READER; _old_next=$CW_EV_NEXT   # put back below, for the tests that follow
quiet_start title; CW_DUE=0; CW_EV_IGNORE=0; CW_EV_NEXT=0; CW_READER=""; cw_events_tick
CW_TICK=1005; : > "$CW_EV_SWITCH"; cw_events_tick
check "events: a switch is noted and its file used up" "1005 no" "$CW_SWITCH_AT $([ -e "$CW_EV_SWITCH" ] && echo yes || echo no)"
CW_SWITCH_AT=-15; CW_EV_IGNORE=1008; : > "$CW_EV_SWITCH"; cw_events_tick
check "events: the line replayed when the reader starts is no switch" "-15" "$CW_SWITCH_AT"
CW_EV_IGNORE=0; PV_MASTER=0; : > "$CW_EV_SWITCH"; cw_events_tick
check "events: Continue Watching off: the switch file goes" no "$([ -e "$CW_EV_SWITCH" ] && echo yes || echo no)"
check "uninstall: removes the switch file" 1 "$(grep -c 'stremio_voice_cw_switch' "$UNINST")"
[ -n "$CW_READER" ] && kill "$CW_READER" 2>/dev/null; CW_READER=$_old_reader; CW_EV_NEXT=$_old_next
rm -f "$CW_MEMINFO" "$UPD/screen"; PV_MASTER=""; CW_SWITCH_AT=-15; CW_DUE=0

# --- a good run has read the positions too
CW_TICK=3000; CW_DUE=0; CW_NEXT=0; TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"
OUT="cw: state=on cards=3 wrote=1"; CW_POS_MOVED=1; cw_due sleep; cw_maybe_run
check "positions: a finished state=on run clears the noted change" 0 "$CW_POS_MOVED"
for ans in off error waiting held paused; do
    OUT="cw: state=$ans cards=0 wrote=0"; CW_POS_MOVED=1; CW_LAST=ok; cw_due sleep; CW_NEXT=0; CW_TICK=$((CW_TICK + 1)); cw_maybe_run
    check "positions: a state=$ans run keeps it" 1 "$CW_POS_MOVED"
done
CW_DUE=0; CW_WATCH=0; CW_LAST=ok; CW_POS_MOVED=0; CW_TRIES=0

# --- the helper runs beside the loop
SLOW=1; GATE="$TMP/gate"
app_process() { echo x >> "$RUNSF"; rm -f "$TMP/made"; : > "$TMP/made"; while [ -e "$GATE" ]; do sleep 1; done; echo "$OUT"; }
ON="cw: state=on cards=3 wrote=1"
slow_start() { # reason answer: a run that goes on until slow_end
    CW_TICK=5000; CW_DUE=0; CW_NEXT=0; CW_HELD=0; CW_TRIES=0; CW_LAST=ok; CW_WATCH=0; CW_MISS=0; CW_ART_AT=0; CW_RUNNING=0; CW_POS_MOVED=0; CW_LAST_RUN=5000; CACHE=a; CW_STAMP=a; CW_QUIET=0; CW_QUIET_AT=""; CW_SWITCH_AT=-15; CW_EV_IGNORE=0; CW_LAST_WIPE=-60
    : > "$RUNSF"; : > "$LOG"; rm -f "$CW_EV_WIPE" "$CW_EV_LEFT" "$CW_EV_SWITCH" "$UPD/screen" "$UPD/cw_request"
    TOP="mResumedActivity: ActivityRecord{2 u0 com.stremio.one/.MainActivity t2}"; OUT=$2; : > "$GATE"
    cw_due "$1"; cw_tick
}
ticks() { _n=0; while [ "$_n" -lt "$1" ]; do cw_tick; _n=$((_n + 1)); done; }
slow_end() { rm -f "$GATE"; wait "$CW_RUN_BG"; cw_tick; }
answers() { grep -c '^cw: state=' "$LOG"; }
PV_MODE=a; PV_MASTER=1
_old_reader=$CW_READER; _old_next=$CW_EV_NEXT; CW_READER=""; CW_EV_NEXT=999999999   # no event reader here; put back below
slow_start sleep "$ON"
check "beside: the loop's call comes back while the helper is going" "1 0 0" "$CW_RUNNING $CW_DUE $(answers)"
ticks 20
check "beside: the loop carries on, still no answer" "5021 1 0" "$CW_TICK $CW_RUNNING $(answers)"
cw_due sleep; ticks 5
check "beside: never two at once" "1 1" "$(runs) $CW_DUE"
echo remove > "$UPD/cw_request"; cw_tick
check "beside: the app's request is taken while the helper is going" "1 remove" "$CW_DUE $CW_REASON"
check "beside: the helper's pid is written down" yes "$([ -s "$CW_RUN_PID" ] && echo yes || echo no)"
: > "$GATE.x"; rm -f "$GATE"; wait "$CW_RUN_BG"
check "beside: the answer file is root's alone, and no temporary one is left" "-rw------- 1" "$(ls -l "$CW_RUN_OUT" | cut -c1-10) $(ls "$CW_RUN_BASE".* | wc -l | tr -d ' ')"
: > "$TMP/usual"
check "beside: the helper's own files keep their usual mode" "$(ls -l "$TMP/usual" | cut -c1-10)" "$(ls -l "$TMP/made" | cut -c1-10)"
: > "$GATE"; cw_tick
check "beside: the answer is logged with the reason that run was started for" "$ON [sleep]" "$(grep '^cw: state=' "$LOG" | head -n 1)"
check "beside: the request that came in meanwhile is kept, and starts next" "2 1 remove" "$(runs) $CW_RUNNING $CW_RUN_REASON"
slow_end
check "beside: its answer too; the files are cleared away" "2 0 0 no no" "$(answers) $CW_RUNNING $CW_DUE $([ -e "$CW_RUN_OUT" ] && echo yes || echo no) $([ -e "$CW_RUN_PID" ] && echo yes || echo no)"

# our own echo
slow_start sleep "$ON"
: > "$CW_EV_WIPE"; : > "$CW_EV_LEFT"; CACHE=b; ticks 3
check "beside: what is caught during a run is left alone" "yes yes 0" "$([ -e "$CW_EV_WIPE" ] && echo yes || echo no) $([ -e "$CW_EV_LEFT" ] && echo yes || echo no) $CW_DUE"
slow_end; ticks 3
check "beside: ... and thrown away at the end: our own echo makes nothing due" "no no 0 1" "$([ -e "$CW_EV_WIPE" ] && echo yes || echo no) $([ -e "$CW_EV_LEFT" ] && echo yes || echo no) $CW_DUE $(runs)"
slow_start sleep "$ON"; : > "$CW_EV_SWITCH"; cw_tick
check "beside: an app switch during a run is still noted" "$CW_TICK" "$CW_SWITCH_AT"
slow_end

# the helper gone without an answer
slow_start sleep "$ON"; sleep 1; kill -9 "$CW_RUN_BG" 2>/dev/null; wait "$CW_RUN_BG" 2>/dev/null; cw_tick
check "beside: gone without an answer is an error, retried in 30 s" "cw: state=error reason=no usable answer from the helper (nothing) [sleep] error 0 1 1 $((CW_TICK + 30))" "$(tail -n 1 "$LOG") $CW_LAST $CW_RUNNING $CW_DUE $CW_TRIES $CW_NEXT"
rm -f "$GATE"; sleep 2; CW_DUE=0

# what the other timers do meanwhile
slow_start sleep "$ON"; CACHE=b; CW_WATCH=1; CW_LAST_RUN=0; cw_watch_check; cw_refresh_check
check "beside: the watch and the 30-minute check ask for nothing during a run" 0 "$CW_DUE"
PV_MODE=b; CW_POS_MOVED=1; CW_HIST_MARK="$TMP/history.mark"; old_look; cw_history_check
check "beside: no minute run is asked for during a run" "0 1" "$CW_DUE $CW_POS_MOVED"
slow_end
check "beside: with no save during the run, a good answer clears the noted change" 0 "$CW_POS_MOVED"
slow_start sleep "$ON"; CW_STREMIO="$TMP/core.xml"; echo x > "$CW_STREMIO"; CW_FP=$(cw_fingerprint); rm -f "$CW_HIST_MARK"; cw_history_check; slow_end
check "beside: a save during the run is kept for later" 1 "$CW_POS_MOVED"
PV_MODE=a; CW_POS_MOVED=0

# waiting, held and error, with and without something that came in meanwhile
MISSING="cw: state=waiting cards=0 wrote=0"
slow_start sleep "$MISSING"; cw_due title; slow_end
check "beside: row missing: a title that came in meanwhile is dropped, as any title is then" "0 1 waiting 1" "$CW_DUE $CW_WATCH $CW_LAST $(runs)"
slow_start title "$MISSING"; echo sleep > "$UPD/cw_request"; cw_tick; : > "$GATE.x"; rm -f "$GATE"; wait "$CW_RUN_BG"; : > "$GATE"; cw_tick
check "beside: row missing: a sleep that came in meanwhile still runs next" "2 sleep 0" "$(runs) $CW_RUN_REASON $CW_WATCH"
slow_end
check "beside: ... and then watches" "0 1 2" "$CW_DUE $CW_WATCH $CW_MISS"
slow_start title "cw: state=held cards=0 wrote=0"; slow_end
check "beside: held by the helper: the same run again in 10 s" "1 title $((CW_TICK + 10))" "$CW_DUE $CW_REASON $CW_NEXT"
CW_DUE=0
slow_start title "cw: state=held cards=0 wrote=0"; echo wake > "$UPD/cw_request"; cw_tick; slow_end
check "beside: held, but a wake came in: the wake stands, 45 s on" "1 wake 1" "$CW_DUE $CW_REASON $([ $((CW_NEXT - CW_TICK)) -ge 43 ] && [ $((CW_NEXT - CW_TICK)) -le 45 ] && echo 1)"
CW_DUE=0
slow_start title "cw: state=error cards=0 wrote=0 reason=boom"; slow_end
check "beside: error: retried in 30 s, as the first try" "1 title 1 $((CW_TICK + 30))" "$CW_DUE $CW_REASON $CW_TRIES $CW_NEXT"
CW_DUE=0
slow_start title "cw: state=error cards=0 wrote=0 reason=boom"; cw_due sleep; slow_end
check "beside: error, but a sleep came in: the count starts afresh" "sleep 0" "$CW_RUN_REASON $CW_RUN_TRIES"
slow_end; CW_DUE=0

# the memory log's line for a run names that run, not what came in since
: > "$ML_FLAG"; ML_ON=0; rm -f "$ML_LOG"; slow_start sleep "$ON"; cw_due title; slow_end
check "beside: the run line has the reason and try of its own run" 1 "$(grep -c '^run .*reason=sleep try=0 | ' "$ML_LOG")"
slow_end; rm -f "$ML_FLAG" "$ML_LOG"; ML_ON=0; ML_TAGS=""; CW_DUE=0

# the readers survive a run: the background part clears this script's traps
sleep 300 >/dev/null 2>&1 & _keep=$!; FAKES="$FAKES $_keep"
slow_start sleep "$ON"; slow_end
check "beside: a reader is still alive after a run" alive "$(kill -0 "$_keep" 2>/dev/null && echo alive || echo gone)"
check "beside: the background part drops the inherited traps first" "trap - EXIT TERM INT HUP" "$(extract cw_run_helper | sed -n 2p | sed 's/^ *//; s/ *#.*//')"
kill "$_keep" 2>/dev/null

# one helper at a time, also across a restart of this script
mkdir -p "$CW_PROC/4242"; printf 'app_process\0/system/bin\0com.metaljay.cw.Main\0run\0' > "$CW_PROC/4242/cmdline"; echo 4242 > "$CW_RUN_PID"
: > "$CW_RUN_BASE.111"; : > "$CW_RUN_BASE.111.tmp"; cw_run_clean
check "restart: leftover answers go, a running helper's pid file stays" "0 yes" "$(ls "$CW_RUN_BASE".* 2>/dev/null | wc -l | tr -d ' ') $([ -e "$CW_RUN_PID" ] && echo yes || echo no)"
slow_start sleep "$ON"
check "restart: a helper still running: none started, looked at again in 10 s" "0 0 1 $((CW_TICK + 10))" "$(runs) $CW_RUNNING $CW_DUE $CW_NEXT"
printf 'some\0other\0program\0' > "$CW_PROC/4242/cmdline"
cw_run_clean
check "restart: the pid number now belongs to something else: the file goes" no "$([ -e "$CW_RUN_PID" ] && echo yes || echo no)"
echo 4242 > "$CW_RUN_PID"; CW_TICK=$((CW_NEXT - 1)); cw_tick
check "restart: ... and does not hold a run back" "1 1" "$(runs) $CW_RUNNING"
slow_end
rm -rf "$CW_PROC"; rm -f "$GATE" "$GATE.x"
check "start: leftovers are cleared before the loop" 1 "$(grep -c '^cw_run_clean$' "$SERVICE")"
check "uninstall: removes the helper's files" 1 "$(grep -c 'stremio_voice_cw_run\.\* /data/adb/stremio_voice_cw_helper.pid' "$UNINST")"
SLOW=0; PV_MASTER=""; CW_DUE=0; CW_READER=$_old_reader; CW_EV_NEXT=$_old_next
app_process() { echo x >> "$RUNSF"; [ "$ECHO" = 1 ] && { : > "$CW_EV_WIPE"; : > "$CW_EV_LEFT"; }; echo "$OUT"; }

# --- the memory log
printf 'MemTotal:        1740000 kB\nMemFree:           50000 kB\nMemAvailable:     268476 kB\nSwapTotal:        819196 kB\nSwapFree:          33320 kB\n' > "$ML_MEMINFO"
printf 'nr_free_pages 12\npswpin 4321\npswpout 9\npgfault 99\npgmajfault 777\n' > "$ML_VMSTAT"
printf 'some avg10=0.76 avg60=0.33 avg300=0.42 total=123456\nfull avg10=0.10 avg60=0.05 avg300=0.01 total=6543\n' > "$ML_PSI"
echo "1234.56 999.00" > "$ML_UPTIME"
S_WANT="ma=268476 sf=33320 maj=777 si=4321 ps=123456 pf=6543"
mllines() { grep -c "^$1 " "$ML_LOG" 2>/dev/null || true; }
there() { [ -e "$1" ] && echo yes || echo no; }

# the logcat arguments, from the real cw_reader_start with a stand-in logcat
LCARGS="$TMP/lcargs"
lcargs() {
    rm -f "$LCARGS"
    ( eval "$cw_reader_start_real"; logcat() { echo "$*" > "$LCARGS"; }; cw_reader_start; wait ) >/dev/null 2>&1
    cat "$LCARGS"
}
TODAY="-v time -b main,events -T 1 -s MediaBrowseCacheContext:I wm_pause_activity:I"
MORE="lowmemorykiller:I killinfo:I am_kill:I am_proc_died:I am_crash:I am_anr:I am_proc_start:I am_mem_factor:I wm_set_resumed_activity:I"
CW_EV_LCPID="$TMP/ml_lc.pid"
rm -f "$ML_FLAG" "$ML_LOG"; ML_ON=0; ML_TAGS=""

# 1. switched off
check "memory log off: the logcat arguments are exactly today's" "$TODAY" "$(lcargs)"
evreset; PV_MASTER=1; TOP="mResumedActivity: ActivityRecord{1 u0 com.stremio.one/.MainActivity t2}"; OUT="cw: state=on cards=3 wrote=1"
echo on > "$UPD/screen"; CW_TICK=299; ML_S=""; cw_due sleep; cw_tick; cw_tick
printf '%s\n' "12-21 21:53:12.714 I/am_kill (  633): [0,11165,com.amazon.aca,970,empty #17]" | cw_reader_loop
check "memory log off: no file is written and no sample is taken" "no " "$(there "$ML_LOG") $ML_S"
ml_sample; ml_top; ml_before; ml_end; ml_run x; ml_after 5; ml_periodic; ml_rotate; ml_line x
check "memory log off: every function does nothing" "no " "$(there "$ML_LOG") $ML_S"

# 2. switched on: one reader, with all the tags
: > "$ML_FLAG"; ml_tick
check "memory log on: all the tags are added to the same logcat" "$TODAY $MORE" "$(lcargs)"
check "memory log on: one boot line with uptime and version" "1 up=1234 version=9.9" "$(mllines boot) $(sed -n 's/^boot .* \(up=.*\)$/\1/p' "$ML_LOG")"
rm -f "$CW_EV_WIPE" "$CW_EV_LEFT"
printf '%s\n' "$M Removing all objects with tags: [cw/home] from the cache." "12-20 19:41:41.161 I/wm_pause_activity(  641): [0,1,com.amazon.tv.launcher/.ui.HomeActivity_vNext,userLeaving=true]" | cw_reader_loop
check "memory log on: wipe and left still work, and neither line is logged" "yes yes 0 0" "$(there "$CW_EV_WIPE") $(there "$CW_EV_LEFT") $(mllines ev) $(mllines front)"
rm -f "$CW_EV_WIPE" "$CW_EV_LEFT"

# 3. the sample
ml_sample; check "sample: from the files" "$S_WANT" "$ML_S"
( ML_MEMINFO="$TMP/none"; ml_sample; echo "$ML_S" ) > "$TMP/s" 2>&1
check "sample: no meminfo, empty values and no error" "ma= sf= maj=777 si=4321 ps=123456 pf=6543" "$(cat "$TMP/s")"
( ML_VMSTAT="$TMP/none"; ml_sample; echo "$ML_S" ) > "$TMP/s" 2>&1
check "sample: no vmstat" "ma=268476 sf=33320 maj= si= ps=123456 pf=6543" "$(cat "$TMP/s")"
( ML_PSI="$TMP/none"; ml_sample; echo "$ML_S" ) > "$TMP/s" 2>&1
check "sample: no pressure file" "ma=268476 sf=33320 maj=777 si=4321 ps= pf=" "$(cat "$TMP/s")"
( ML_UPTIME="$TMP/none"; ml_up; echo "[$ML_UP]" ) > "$TMP/s" 2>&1
check "uptime: no file, empty and no error" "[]" "$(cat "$TMP/s")"

# 4. one run line, and Continue Watching behaving the same with the log on and off
scenario() { # on|off answer: one helper run
    rm -f "$ML_FLAG" "$ML_LOG"; ML_ON=0; ML_TAGS=""
    [ "$1" = on ] && : > "$ML_FLAG"
    evreset; TOP="mResumedActivity: ActivityRecord{1 u0 com.stremio.one/.MainActivity t2}"; : > "$RUNSF"; OUT=$2
    CW_TICK=1000; cw_due sleep; cw_tick; cw_tick
    RESULT="$(runs) $CW_DUE $CW_NEXT $CW_TRIES $CW_LAST $CW_WATCH"
}
for ans in "cw: state=on cards=3 wrote=1" "cw: state=waiting cards=0 wrote=0" "cw: state=error cards=0 wrote=0 reason=boom" "cw: state=held cards=0 wrote=0"; do
    kind=${ans#cw: state=}; kind=${kind%% *}
    scenario off "$ans"; off=$RESULT
    scenario on "$ans"
    check "run ($kind): same runs, due, next, tries, last and watch with the log on and off" "$off" "$RESULT"
    check "run ($kind): one run line, with reason, try and answer" "1 reason=sleep try=0 | $ans" "$(mllines run) $(sed -n 's/^run .*\(reason=[^ ]* try=[^ ]*\) .*| \(cw: .*\)$/\1 | \2/p' "$ML_LOG")"
done
check "run: uptime at both ends and both samples" 1 "$(grep -c "^run .* up=1234\.\.1234 .* | before $S_WANT | end $S_WANT | " "$ML_LOG")"
CW_TRIES=2; CW_REASON=title; : > "$ML_LOG"; ml_before; ml_end; ml_run "cw: state=on"
check "run: the try number is the one in hand" 1 "$(grep -c 'reason=title try=2 ' "$ML_LOG")"

# 5. the lines after a run
after() { sed -n 's/^after \(+[0-9]*\) .*/\1/p' "$ML_LOG" | tr '\n' ' ' | sed 's/ $//'; }
rm -f "$UPD/screen"; CW_DUE=0; : > "$ML_LOG"; CW_TICK=2000; ml_run "cw: state=on"
CW_TICK=2003; cw_tick; check "after: nothing at 4 s" "" "$(after)"
cw_tick; check "after: the first at 5 s" "+5" "$(after)"
CW_TICK=2013; cw_tick; check "after: nothing more at 14 s" "+5" "$(after)"
cw_tick; check "after: the second at 15 s" "+5 +15" "$(after)"
cw_tick; check "after: and no more" "+5 +15" "$(after)"
check "after: with uptime and sample" 2 "$(grep -c "^after +[0-9]* up=1234 $S_WANT\$" "$ML_LOG")"
: > "$ML_LOG"; CW_TICK=2100; ml_run "cw: state=on"; CW_TICK=2107; cw_tick; ml_run "cw: state=on"
n=0; while [ "$n" -lt 30 ]; do cw_tick; n=$((n + 1)); done
check "after: a second run in between starts the two afresh" "+5 +5 +15" "$(after)"

# 6. the 5-minute line
CW_DUE=0; : > "$ML_LOG"; echo off > "$UPD/screen"; CW_TICK=2999; cw_tick
check "tick: none with the screen off" 0 "$(mllines tick)"
rm -f "$UPD/screen"; CW_TICK=3299; cw_tick
check "tick: none with no screen file" 0 "$(mllines tick)"
echo on > "$UPD/screen"; CW_TICK=3598; cw_tick
check "tick: not at 3599" 0 "$(mllines tick)"
cw_tick; sleep 1   # (the top beside it is written in the background)
check "tick: at 3600, with the sample and the Wi-Fi frequency" 1 "$(grep -c "^tick .* up=1234 $S_WANT wifi=5180\$" "$ML_LOG")"
check "tick: ... and a top with it" 1 "$(mllines top)"
n=0; while [ "$n" -lt 299 ]; do cw_tick; n=$((n + 1)); done
check "tick: not again for 299 s" 1 "$(mllines tick)"
cw_tick; sleep 1
check "tick: again 300 s on" 2 "$(mllines tick)"
rm -f "$UPD/screen"

# 7. the system-log lines
: > "$ML_LOG"; ML_TOP_LAST=-60
L1="12-21 21:53:36.226 I/lowmemorykiller(  231): Kill 'com.stremio.one' (12337), uid 10255, oom_adj 965 to free 34820kB; reason: low watermark is breached and swap is low (33320kB < 40956kB)"
cat > "$TMP/lines" <<'EOF'
12-21 21:53:36.226 I/killinfo(  231): [12337,10255,965,201,34820,3,22164,391644,6528,10620,12556,2832,819196,33320,98380,268476,203028,184624,32684,117652,35408,42460,0,0,0,0,15849,0,0,0.760000,0.330000,0.420000,0.370000,4.740000]
12-21 21:53:12.714 I/am_kill (  633): [0,11165,com.amazon.aca,970,empty #17]
12-21 21:53:36.259 I/am_proc_died(  633): [0,12337,com.stremio.one,965,48121]
12-21 21:48:38.932 I/am_proc_start(  633): [0,12861,10142,com.amazon.firebat,prewarm,]
12-21 21:53:36.263 I/am_mem_factor(  633): [3,0]
12-21 21:53:40.000 I/am_crash(  633): [12337,0,com.stremio.one,953695813,java.lang.RuntimeException,a \n b,Main.java,1]
12-21 21:53:41.000 I/am_anr  (  633): [0,12337,com.stremio.one,953695813,Input dispatching timed out]
EOF
F1="12-21 21:42:26.323 I/wm_set_resumed_activity(  633): [0,com.amazon.tv.ftvambient/.MainActivity,minimalResumeActivityLocked]"
cw_reader_loop < "$TMP/lines"
check "events: an am_kill line (or any other but a memory kill) writes no top" 0 "$(mllines top)"
sed -n 's/^ev //p' "$ML_LOG" > "$TMP/landed"   # (two real files: busybox diff would want /tmp to read a pipe)
check "events: every tag's line lands unchanged" same "$(cmp -s "$TMP/lines" "$TMP/landed" && echo same || echo different)"
printf '%s\n' "$F1" | cw_reader_loop
check "events: a front line lands unchanged, with a sample" "front $F1 $S_WANT" "$(tail -n 1 "$ML_LOG")"
: > "$ML_LOG"
printf '%s\n' "--------- beginning of events" "12-21 21:53:36.000 I/wm_resume_activity(  633): [0,1,com.stremio.one/.MainActivity]" "12-21 21:53:36.000 I/ActivityManager(  633): am_kill am_crash lowmemorykiller" "" | cw_reader_loop
check "events: other lines don't land" 0 "$(wc -l < "$ML_LOG" | tr -d ' ')"
printf '%s\n' "$L1" | cw_reader_loop
check "events: a memory kill lands unchanged" "ev $L1" "$(head -n 1 "$ML_LOG")"
: > "$ML_LOG"; ML_TOP_LAST=-60
printf '%s\n' "$L1" "$L1" | cw_reader_loop
check "events: a memory kill writes one top; a second within a minute writes none" "2 1" "$(mllines ev) $(mllines top)"
ML_TOP_LAST=1234
echo "1293.00 1" > "$ML_UPTIME"; : > "$ML_LOG"; ml_event "$L1"
check "events: 59 s after the last top: none" 0 "$(mllines top)"
echo "1294.00 1" > "$ML_UPTIME"; ml_event "$L1"
check "events: 60 s after: another" 1 "$(mllines top)"
echo "1234.56 999.00" > "$ML_UPTIME"

# 7b. top
rm -rf "$ML_PROC"; mkdir -p "$ML_PROC"
proc() { # pid name anonKB swapKB [cmdline]
    mkdir -p "$ML_PROC/$1"
    { printf 'Name:\t%s\nPid:\t%s\n' "$2" "$1"; [ -n "$3" ] && printf 'RssAnon:\t%8s kB\nVmSwap:\t%8s kB\n' "$3" "$4"; echo "Threads: 1"; } > "$ML_PROC/$1/status"
    if [ -n "$5" ]; then printf '%s\000--arg\000' "$5" > "$ML_PROC/$1/cmdline"; fi
}
i=1; while [ "$i" -le 13 ]; do proc $((100 + i)) "p$i" $((i * 100)) 0; i=$((i + 1)); done
proc 2 kthreadd "" ""
proc 200 "m.stremio.one" 100 5000 com.stremio.one
proc 201 "Binder thread" 1350 0
: > "$ML_LOG"; ml_top
T_LINE=$(cat "$ML_LOG")
check "top: biggest first (own memory plus swapped), full name from cmdline" "top up=1234 com.stremio.one:200:100:5000" "$(echo "$T_LINE" | cut -d' ' -f1-3)"
check "top: with no cmdline, the status name" 1 "$(echo "$T_LINE" | grep -c ' Binder thread:201:1350:0 p13:113:1300:0 p12:112:1200:0 ')"
check "top: 12 at most, the smallest left out, the kernel thread skipped" "12 0 0" "$(echo "$T_LINE" | grep -o ':[0-9]*:[0-9]*:[0-9]*' | wc -l | tr -d ' ') $(echo "$T_LINE" | grep -c ' p3:103:') $(echo "$T_LINE" | grep -c kthreadd)"
rm -rf "$ML_PROC"; : > "$ML_LOG"; ml_top
check "top: no processes to read: a bare line, no error" "top up=1234" "$(cat "$ML_LOG")"

# 8. rotation
ML_MAX=100; rm -f "$ML_LOG" "$ML_LOG.1"
printf '%0100d' 0 > "$ML_LOG"; ml_rotate
check "rotate: at the limit: not yet" no "$(there "$ML_LOG.1")"
echo "first file" >> "$ML_LOG"; ml_rotate
check "rotate: past it: moved to .1, a new empty file" "1 0" "$(grep -c 'first file' "$ML_LOG.1") $(wc -c < "$ML_LOG" | tr -d ' ')"
printf '%0101d\n' 1 > "$ML_LOG"; CW_TICK=4019; CW_DUE=0; cw_tick
check "rotate: the loop does it, and only one old file is kept" "0 1" "$(grep -c 'first file' "$ML_LOG.1") $(ls "$ML_LOG".* | wc -l | tr -d ' ')"
ML_MAX=5242880

# 9. switching on and off mid-run
rm -f "$ML_FLAG" "$ML_LOG"; ML_ON=0; ML_TAGS=""; evreset; PV_MASTER=1
cw_tick; STARTS=0; cw_tick
check "switch: nothing changes, no restart" 0 "$STARTS"
: > "$ML_FLAG"; cw_tick; cw_tick; cw_tick
check "switch on: the reader is restarted once, with the tags" "1 $MORE" "$STARTS $ML_TAGS"
rm -f "$ML_FLAG"; cw_tick; cw_tick; cw_tick
check "switch off: restarted once more, without them" "2 " "$STARTS $ML_TAGS"
: > "$ML_FLAG"; PV_MASTER=0; cw_tick; cw_tick
alive() { [ -n "$1" ] && kill -0 "$1" 2>/dev/null && echo alive || echo gone; }
events() { echo "$(there "$CW_EV_WIPE") $(there "$CW_EV_LEFT")"; }
check "switch on with Continue Watching off: the reader is started for the log" "3 alive" "$STARTS $(alive "$CW_READER")"
_rd=$CW_READER
# Continue Watching off, log on: the one reader stays, what it catches is thrown away, nothing is due
CW_DUE=0; CACHE=b; CW_TICK=$((CW_TICK + 5)); : > "$CW_EV_WIPE"; : > "$CW_EV_LEFT"; cw_events_tick
check "CW off, log on: the event files are cleared and no run is due" "no no 0" "$(events) $CW_DUE"
cw_tick; cw_tick
check "CW off, log on: the same reader carries on" "3 $_rd" "$STARTS $CW_READER"
# Continue Watching back on: an event caught just before is not acted on, the reader is not restarted
: > "$CW_EV_WIPE"; : > "$CW_EV_LEFT"; PV_MASTER=1; cw_events_tick
check "CW back on: an old event makes nothing due" "no no 0" "$(events) $CW_DUE"
check "CW back on: the reader is not restarted" "3 $_rd" "$STARTS $CW_READER"
CW_LAST=ok; CW_LAST_RUN=0; CW_LAST_WIPE=-60; : > "$CW_EV_WIPE"; cw_events_tick
check "CW back on: the next wipe works as before" "1 wipe" "$CW_DUE $CW_REASON"
# the reader dies while Continue Watching is off: noted, restarted after 10 s
CW_DUE=0; PV_MASTER=0; cw_events_tick; kill "$CW_READER" 2>/dev/null; sleep 1
: > "$LOG"; CW_EV_NEXT=0; cw_events_tick
check "CW off, log on: a dead reader is noted and not restarted at once" "3 1 " "$STARTS $(grep -c 'event watcher stopped' "$LOG") $CW_READER"
CW_TICK=$((CW_TICK + 10)); cw_events_tick
check "CW off, log on: restarted after 10 s" "4 alive" "$STARTS $(alive "$CW_READER")"
# the log switched off while Continue Watching is off: the reader stops and stays stopped
_rd=$CW_READER; rm -f "$ML_FLAG"; cw_tick; n=0; while [ "$n" -lt 40 ]; do cw_tick; n=$((n + 1)); done
check "log off with CW off: the reader stops and stays stopped" "4 gone " "$STARTS $(alive "$_rd") $CW_READER"
# both off: as before the log
: > "$CW_EV_WIPE"; : > "$CW_EV_LEFT"; cw_events_tick
check "CW off, log off: the event files are cleared, no reader" "no no 4 " "$(events) $STARTS $CW_READER"
# the same with no helper file
: > "$ML_FLAG"; PV_MASTER=""; CW_DEX="$TMP/missing.dex"; CW_DUE=0; cw_tick; : > "$CW_EV_WIPE"; CW_TICK=$((CW_TICK + 5)); cw_events_tick
check "no cw.dex, log on: the reader runs, nothing is due" "5 alive no 0" "$STARTS $(alive "$CW_READER") $(there "$CW_EV_WIPE") $CW_DUE"
CW_DEX="$TMP/cw.dex"; rm -f "$ML_FLAG"; cw_tick; rm -f "$UPD/screen"

# 10. the log stays private
check "private: do_savelog doesn't mention it" 0 "$(extract do_savelog | grep -c -e stremio_voice_mem -e ML_)"
check "private: nor does the app" "" "$(grep -rl -e 'stremio_voice_mem' "$(dirname "$0")/../app" 2>/dev/null)"
check "uninstall: removes the switch file, the log and the old one" 1 "$(grep -c '^rm -f /data/adb/stremio_voice_memlog /data/adb/stremio_voice_mem.log /data/adb/stremio_voice_mem.log.1$' "$UNINST")"

[ "$fail" = 0 ] && echo "All Continue Watching script cases pass." || { echo "$fail Continue Watching script case(s) FAILED."; exit 1; }
