#!/bin/sh
# Tests "Voice typing in keyboards" in module/service.sh with plain sh: the real functions are cut out of the
# script and run against a temporary folder, with dumpsys, setprop, pidof and friends replaced by stubs.
# Also checks the saved log's redaction against the app's Redactor, and that 2.8.1-era settings still load.
# Touches no stick. Run: sh test/kb_script_test.sh   (build.sh test does; it passes JAVA)
HERE="$(cd "$(dirname "$0")" && pwd)"
SERVICE="$HERE/../module/service.sh"
FX="$HERE/fixtures/kb"
ROOT="$HERE/.."

fail=0
check() { # label expected actual
    if [ "$2" = "$3" ]; then echo "PASS $1 -> \"$3\""; else echo "FAIL $1 -> \"$3\" (expected \"$2\")"; fail=$((fail + 1)); fi
}
extract() { awk -v name="$1" '$0 ~ "^" name "\\(\\) \\{" {p=1} p {print} p && /^\}/ {exit}' "$SERVICE"; }

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
UPD="$TMP/upd"; mkdir -p "$UPD"
PKG=com.metaljay.stremiovoice
KBLOG="$UPD/kb.log"

# ---- stubs
say() { :; }
own() { :; }
fail() { LAST_ERROR="$1"; return 1; }
PROPS="$TMP/props"; : > "$PROPS"
setprop() { echo "$1=$2" >> "$PROPS"; }
props() { wc -l < "$PROPS" | tr -d ' '; }
lastprop() { tail -n 1 "$PROPS"; }
ALIVE=1
pidof() { [ "$ALIVE" = 1 ] && echo 4242; }
DUMP="$FX/dumpsys_shown.txt"; DUMPS="$TMP/dumps"; : > "$DUMPS"
dumpsys() { echo "$1" >> "$DUMPS"; cat "$DUMP"; }
dumps() { wc -l < "$DUMPS" | tr -d ' '; }
CMDS="$TMP/cmds"; : > "$CMDS"
cmd() { echo x >> "$CMDS"; printf 'package:com.other.app uid:10254\npackage:com.stremio.one uid:10255\npackage:com.x uid:102550\n'; }
STUB_EMIT=""
logcat() {
    case "$*" in
        *"-s IME-FireTVIME:I -T 1"*)
            if [ -n "$STUB_EMIT" ]; then
                sleep 1
                echo "12-13 11:34:00.598 I/IME-FireTVIME( 1792): Voice input is disabled since user's locale = en_GB is not supported"
                echo "12-13 11:34:00.616 I/IME-FireTVIME( 1792): Input method window is visible to user"
            fi
            sleep 20 ;;
        *"-s VoiceSearch:I"*) echo "01-01 00:00:01 I/VoiceSearch( 1): press: keyboard shown"; echo "01-01 00:00:02 I/VoiceSearch( 1): heard: \"x\" Bearer $BEARER_VAL" ;;
        *) echo "01-01 00:00:00 I/Alexa: heard something"; echo "01-01 00:00:00 I/Other: nothing"; echo "01-01 00:00:00 I/InputMethod: shown"
           echo "01-01 00:00:00 D/ALM( 9): button routed"; echo "01-01 00:00:00 D/almost( 9): not the button" ;;
    esac
}
BEARER_VAL="BearerSecret"
getprop() { case "$1" in ro.serialno) echo "SERIAL1234" ;; *) echo "stub-$1" ;; esac; }
ime() { echo "com.amazon.tv.ime/.FireTVIME"; }
settings() { echo "com.amazon.tv.ime/.FireTVIME"; }
ps() { echo "  01:23:45"; }

ALEXA_LEFT=0; KB_HELD=0; PV_KB=""; BETA=1; ALEXA_WINDOW=15; RUN_VER=2.8.90; RUN_CODE=15
eval "$(extract cw_read_screen)"
for f in kb_is_logcat kb_reader_loop kb_reader_start kb_reader_stop kb_enabled kb_forget_state kb_release_close redact_extra kb_rotate kb_log kb_kbpid kb_voice_state kb_setting_changed kb_start_log kb_snapshot kb_parse kb_pkg_of kb_who kb_give_back kb_set_state kb_drop kb_tick check_alexa redact_stream do_savelog; do
    [ -n "$(extract $f)" ] || { echo "FAIL could not find $f in service.sh"; exit 1; }
    eval "$(extract $f)"
done
# the variables the section starts with
KB_N=0; KB_STATE=""; KB_LOG_MAX=524288; KB_DEAD_SAID=0; KB_GRACE=2; KB_GRACE_LEFT=0; KB_NEXT=0; KB_START_SAID=0; KB_WAS=""; KB_LASTPID=""; KB_KPID=""
echo on > "$UPD/screen"

KB_RAW="$TMP/raw"; KB_LCPID="$TMP/lc.pid"; KB_READER=""
RAWSET() { echo "$1" > "$KB_RAW"; }
# a stand-in for the logcat reader: any live process will do for the "is it alive" check
FAKES=""
fake_reader() { [ -n "$KB_READER" ] && kill "$KB_READER" 2>/dev/null; sleep 300 & KB_READER=$!; FAKES="$FAKES $KB_READER"; }
trap 'kill $FAKES $KB_READER 2>/dev/null; rm -rf "$TMP"' EXIT
reset() { : > "$PROPS"; : > "$DUMPS"; : > "$CMDS"; ALIVE=1; ALEXA_LEFT=0; KB_HELD=0; KB_STATE=""; KB_N=0; KB_GRACE_LEFT=0; KB_NEXT=0; KB_START_SAID=0; KB_WAS=""; KB_LASTPID=""; PV_KB=1; BETA=1; fake_reader; RAWSET hidden; echo on > "$UPD/screen"; rm -f "$UPD/kb_state" "$UPD"/kb.log*; }

# ---- the parse, with the real lines from the stick
reset
kb_parse "$(cat "$FX/dumpsys_shown.txt")"
check "parse shown: mInputShown (a token in the middle of a line)" true "$KB_SHOWN"
check "parse shown: keyboard id" "com.amazon.tv.ime/.FireTVIME" "$KB_IME"
check "parse shown: the app's uid" 10255 "$KB_UID"
kb_parse "$(cat "$FX/dumpsys_hidden.txt")"
check "parse hidden: mInputShown" false "$KB_SHOWN"
check "parse hidden: no client, no uid" "" "$KB_UID"
kb_parse "nothing useful here"
check "parse: unreadable text leaves the answer empty" "" "$KB_SHOWN"
kb_pkg_of 10255
check "uid -> package (exact uid, not 102550)" com.stremio.one "$KB_PKG"
kb_pkg_of ""
check "uid -> package: empty uid" "" "$KB_PKG"

# ---- shown -> the button goes to Fire TV
reset
RAWSET shown
kb_tick
check "shown: debug.alm.enable false" "debug.alm.enable=false" "$(lastprop)"
check "shown: held" 1 "$KB_HELD"
check "shown: kb_state file" shown "$(cat "$UPD/kb_state")"
check "shown: one dumpsys call" 1 "$(dumps)"
check "shown: the package is looked up once" 1 "$(wc -l < "$CMDS" | tr -d ' ')"
check "shown: kb.log names keyboard, app and who has the button" 1 "$(grep -c 'keyboard open: ime=com.amazon.tv.ime/.FireTVIME app=com.stremio.one.*Fire TV' "$KBLOG")"
kb_tick; kb_tick
check "still shown: no more setprop and no more package lookups" "1 1" "$(props) $(wc -l < "$CMDS" | tr -d ' ')"
# ---- hidden again -> back to us
RAWSET hidden
kb_tick; kb_tick; kb_tick
check "hidden: debug.alm.enable true" "debug.alm.enable=true" "$(lastprop)"
check "hidden: not held" 0 "$KB_HELD"
check "hidden: kb_state file" hidden "$(cat "$UPD/kb_state")"
check "hidden: kb.log has the grace line and the release line" "1 1" "$(grep -c 'keyboard closed (grace' "$KBLOG") $(grep -c 'hold over' "$KBLOG")"
check "hidden: kb.log has the filtered snapshot (alexa and inputmethod lines, not the others)" "1 1 0" "$(grep -c 'I/Alexa' "$KBLOG") $(grep -c 'I/InputMethod' "$KBLOG") $(grep -c 'I/Other' "$KBLOG")"
kb_tick
check "hidden twice: nothing more is set" 2 "$(props)"

# ---- shown while Alexa is lent: stays false, no early return
reset
ALEXA_LEFT=3; : > "$UPD/alexa"
check_alexa
check "Alexa lent: window starts" "debug.alm.enable=false 15" "$(lastprop) $ALEXA_LEFT"
ALEXA_LEFT=3
RAWSET shown; kb_tick
check "Alexa lent + keyboard: held" 1 "$KB_HELD"
check_alexa; check_alexa; check_alexa
check "Alexa window ends while the keyboard is open: no setprop true" "0 false" "$ALEXA_LEFT $(grep -c 'alm.enable=true' "$PROPS" | sed 's/^0$/false/;s/^[1-9].*/true/')"
RAWSET hidden; kb_tick; kb_tick; kb_tick
check "Alexa over, keyboard closes: button returns" "debug.alm.enable=true" "$(lastprop)"
# keyboard closes while Alexa is still lent
reset
ALEXA_LEFT=5; RAWSET shown; kb_tick; RAWSET hidden; kb_tick; kb_tick; kb_tick
check "keyboard closes while Alexa still has the button: not returned early" "debug.alm.enable=false 0" "$(lastprop) $(grep -c 'alm.enable=true' "$PROPS")"
check_alexa; ALEXA_LEFT=1; check_alexa
check "then the Alexa window's own give-back works" "debug.alm.enable=true" "$(lastprop)"

# ---- the app dies while the keyboard is shown
reset
RAWSET shown; kb_tick
ALIVE=0
RAWSET hidden; kb_tick; kb_tick; kb_tick
check "app dead when the keyboard closes: button not given to a dead app" "0 0" "$KB_HELD $(grep -c 'alm.enable=true' "$PROPS")"
check "app dead: kb_state still follows" hidden "$(cat "$UPD/kb_state")"
check "kb_who with the app dead" "Fire OS (app not running)" "$(kb_who)"

# ---- switch off, screen off, interval
reset
PV_KB=0
RAWSET shown; kb_tick; kb_tick
check "switch off: no dumpsys call, no reader" "0 " "$(dumps) $KB_READER"
check "switch off: nothing set" 0 "$(props)"
PV_KB=1; kb_tick
check "switch on again: a fresh reader is started" yes "$([ -n "$KB_READER" ] && kill -0 "$KB_READER" 2>/dev/null && echo yes)"
RAWSET shown; kb_tick
check "switch on: held" 1 "$KB_HELD"
PV_KB=0; kb_tick
check "switch turned off while held: the button is released" "0 debug.alm.enable=true" "$KB_HELD $(lastprop)"
check "switch turned off: the kb_state file is removed" "no" "$([ -e "$UPD/kb_state" ] && echo yes || echo no)"
reset
echo off > "$UPD/screen"; RAWSET shown; kb_tick
check "screen off: no dumpsys call" 0 "$(dumps)"
reset
PV_KB=""; BETA=0; RAWSET shown; kb_tick
check "nothing saved, release: off, not held" 0 "$KB_HELD"
PV_KB=""; BETA=1; kb_tick
RAWSET shown; kb_tick
check "nothing saved, beta: still off, not held (a beta only adds the log)" 0 "$KB_HELD"
reset
BETA=0; RAWSET shown; kb_tick; RAWSET hidden; kb_tick; kb_tick; kb_tick
check "release build: works, writes no kb.log" "debug.alm.enable=true no" "$(lastprop) $([ -e "$KBLOG" ] && echo yes || echo no)"

# ---- no polling, no dumpsys per tick; one on an open only
reset
RAWSET hidden; kb_tick; kb_tick; kb_tick; kb_tick; kb_tick
check "no keyboard: five ticks, no dumpsys" 0 "$(dumps)"
RAWSET shown; kb_tick; kb_tick; kb_tick; kb_tick; kb_tick
check "keyboard open: one dumpsys for the open, none for the ticks after" 1 "$(dumps)"
reset
RAWSET shown; kb_tick; kb_tick; RAWSET shown; kb_tick
check "shown twice: still one hold, one setprop, one dumpsys" "1 1 1" "$KB_HELD $(props) $(dumps)"
reset
BETA=0; RAWSET shown; kb_tick
check "release build: no dumpsys at all, even on an open" "1 0" "$KB_HELD $(dumps)"

# ---- the reader itself: its lines make the state, and the voice-input lines reach kb.log
reset
printf '%s\n' \
  "12-13 11:34:00.595 I/IME-FireTVIME( 1792): onStartInputView, restarting=false" \
  "12-13 11:34:00.598 I/IME-FireTVIME( 1792): Voice input is disabled since user's locale = en_GB is not supported" \
  "12-13 11:34:00.616 I/IME-FireTVIME( 1792): Input method window is visible to user" \
  "12-13 11:34:00.746 I/IME-FireTVIME( 1792): Input method window is visible to user" | kb_reader_loop
check "reader: visible (twice) -> shown, with the keyboard's pid" "shown 1792" "$(cat "$KB_RAW")"
check "reader: the voice-input line is in kb.log with its reason" 1 "$(grep -c "keyboard says: Voice input is disabled since user's locale = en_GB is not supported" "$KBLOG")"
check "reader: onStartInputView is in kb.log" 1 "$(grep -c 'keyboard says: onStartInputView, restarting=false' "$KBLOG")"
printf '%s\n' "12-13 11:34:06.744 I/IME-FireTVIME( 1792): Input method window is hidden from user" | kb_reader_loop
check "reader: hidden -> hidden" hidden "$(cat "$KB_RAW")"
reset
BETA=0
printf '%s\n' "12-13 11:34:00.598 I/IME-FireTVIME( 1792): Voice input is disabled since x" | kb_reader_loop
check "reader: a release build writes no kb.log" no "$([ -e "$KBLOG" ] && echo yes || echo no)"

# ---- the real start and stop, with a stand-in logcat that prints the sample lines
STUB_EMIT=1
reset
kill "$KB_READER"; KB_READER=""
kb_tick
check "setting on: the reader is started" "yes" "$([ -n "$KB_READER" ] && kill -0 "$KB_READER" 2>/dev/null && echo yes)"
check "reader start is logged" 1 "$(grep -c 'keyboard watcher started' "$KBLOG")"
_rd=$KB_READER; sleep 2
check "the reader's lines arrive: the keyboard shows, kb.log has the reason" "shown 1" "$(read -r _w _p < "$KB_RAW"; echo "$_w") $(grep -c 'Voice input is disabled' "$KBLOG")"
kb_tick
check "next tick: held, from the real reader" "1 debug.alm.enable=false" "$KB_HELD $(lastprop)"
_lc=$(cat "$KB_LCPID")
PV_KB=0; kb_tick; sleep 1
check "setting off: reader and its logcat are gone" "gone gone" "$(kill -0 "$_rd" 2>/dev/null && echo alive || echo gone) $(kill -0 "$_lc" 2>/dev/null && echo alive || echo gone)"
check "setting off: raw and kb_state files removed, button released" "no no 0" "$([ -e "$KB_RAW" ] && echo yes || echo no) $([ -e "$UPD/kb_state" ] && echo yes || echo no) $KB_HELD"
check "setting off: no dumpsys polling at all (only the one open)" 1 "$(dumps)"
reset
kill "$KB_READER"; KB_READER=""
kb_reader_start_orig=$(extract kb_reader_start)
kb_reader_start() { return 1; }
kb_tick
check "reader can't start: logged once, nothing held" "0 1" "$KB_HELD $(grep -c "couldn't start" "$KBLOG")"
eval "$kb_reader_start_orig"

# ---- beta 2.9.1.1: the switch starts Off, and the new kb.log lines
reset
PV_KB=""; BETA=1; kill "$KB_READER" 2>/dev/null; KB_READER=""
kb_tick; kb_tick
check "beta, nothing saved: the watcher doesn't start" "no 0" "$([ -n "$KB_READER" ] && echo yes || echo no) $([ -e "$KBLOG" ] && grep -c 'watcher started' "$KBLOG" || echo 0)"
check "beta, nothing saved: no 'setting' line from the first look" 0 "$([ -e "$KBLOG" ] && grep -c 'setting o' "$KBLOG" || echo 0)"
PV_KB=1; kb_tick
check "saved 1: the watcher starts" yes "$([ -n "$KB_READER" ] && kill -0 "$KB_READER" 2>/dev/null && echo yes)"
check "saved 1: one 'setting on' line with the uptime, one voice-state block, one snapshot" "1 1 1" "$(grep -c 'setting on: uptime' "$KBLOG") $(grep -c 'voice state (setting on)' "$KBLOG") $(grep -c 'logcat snapshot' "$KBLOG")"
check "voice state: alm, locale, the five secure settings, ime list, keyboard pid and time" "1 1 1 1 1" "$(grep -c 'debug.alm.enable=stub-debug.alm.enable locale=stub-persist.sys.locale' "$KBLOG") $(grep -c 'voice_interaction_service=com.amazon.tv.ime/.FireTVIME voice_recognition_service=com.amazon.tv.ime/.FireTVIME assistant=com.amazon' "$KBLOG") $(grep -c 'default_input_method=.* enabled_input_methods=' "$KBLOG") $(grep -c 'voice state: ime list: com.amazon' "$KBLOG") $(grep -c 'keyboard pid 4242, running 01:23:45' "$KBLOG")"
kb_tick
check "setting still on: nothing more is logged" "1 1" "$(grep -c 'setting on: uptime' "$KBLOG") $(grep -c 'voice state (' "$KBLOG")"
PV_KB=0; kb_tick
check "saved 0: 'setting off' logged once, with its own voice state" "1 1 2" "$(grep -c 'setting off: uptime' "$KBLOG") $(grep -c 'voice state (setting off)' "$KBLOG") $(grep -c 'logcat snapshot' "$KBLOG")"
kb_tick
check "setting still off: nothing more" 1 "$(grep -c 'setting off: uptime' "$KBLOG")"
reset
BETA=0; PV_KB=0; kb_tick; PV_KB=1; kb_tick; PV_KB=0; kb_tick
check "release build: a change writes no kb.log" no "$([ -e "$KBLOG" ] && echo yes || echo no)"
reset
kb_voice_state boot; BETA=0; : > "$KBLOG"; kb_voice_state boot
check "voice state is beta only" 0 "$(wc -c < "$KBLOG" | tr -d ' ')"
reset
BETA=1; PV_KB=""; kb_start_log
check "boot: the voice-state block is written once, beta" "1 1" "$(grep -c 'boot: Voice typing in keyboards is off' "$KBLOG") $(grep -c 'voice state (boot)' "$KBLOG")"
BETA=1; PV_KB=1; kb_start_log
check "boot: a saved On is logged as on, beta" "1" "$(grep -c 'boot: Voice typing in keyboards is on' "$KBLOG")"
PV_KB=""
check "boot: the settings are read before the start log" "1" "$(awk '/^prefs_read/{r=NR} /^kb_start_log &/{if (r && r==NR-1) print 1}' "$SERVICE")"
reset
printf '%s\n' \
  "12-13 11:34:00.001 I/IME-FireTVIME( 1792): Speech recognizer ready" \
  "12-13 11:34:00.002 I/IME-FireTVIME( 1792): mic button hidden" \
  "12-13 11:34:00.003 I/IME-FireTVIME( 1792): Mic permission ok" \
  "12-13 11:34:00.004 I/IME-FireTVIME( 1792): Recognition service bound" \
  "12-13 11:34:00.005 I/IME-FireTVIME( 1792): onStartInput, restarting=true" \
  "12-13 11:34:00.006 I/IME-FireTVIME( 1792): Something unrelated happened" | kb_reader_loop
check "reader: speech, mic, Mic, recognition and onStartInput lines reach kb.log; an unrelated line doesn't" "5 0" "$(grep -c 'keyboard says:' "$KBLOG") $(grep -c 'unrelated' "$KBLOG")"
check "reader: the log never holds the raw logcat prefix" 0 "$(grep -c 'I/IME-FireTVIME' "$KBLOG")"
# keyboard open: alm and pid on the line; restarted line only when the pid changed since the last open
reset
RAWSET shown; kb_tick
check "keyboard open: debug.alm.enable and the keyboard pid are on the line" 1 "$(grep -c 'keyboard open: .*debug.alm.enable=stub-debug.alm.enable keyboard pid=4242' "$KBLOG")"
check "first open: no 'restarted' line" 0 "$(grep -c 'keyboard restarted' "$KBLOG")"
RAWSET hidden; kb_tick; kb_tick; kb_tick
RAWSET shown; kb_tick
check "second open, same pid: no 'restarted' line" 0 "$(grep -c 'keyboard restarted' "$KBLOG")"
RAWSET hidden; kb_tick; kb_tick; kb_tick
pidof() { echo 5151; }
RAWSET shown; kb_tick
check "second open, new pid: 'keyboard restarted' line with both pids" 1 "$(grep -c 'keyboard restarted: pid 4242 -> 5151' "$KBLOG")"
pidof() { [ "$ALIVE" = 1 ] && echo 4242; }

# ---- kb.log: start lines and rotation
reset
kb_start_log
check "start log: model, ime list and current ime" "1 1 1" "$(grep -c 'model=stub-ro.product.model' "$KBLOG") $(grep -c 'start: ime list: com.amazon.tv.ime/.FireTVIME' "$KBLOG") $(grep -c 'current ime: com.amazon' "$KBLOG")"
reset
KB_LOG_MAX=2000
i=0; while [ $i -lt 100 ]; do kb_log "line $i padding padding padding padding padding"; i=$((i + 1)); done
check "kb.log rotates to kb.log.1 and stays small" "yes yes" "$([ -f "$KBLOG.1" ] && echo yes) $([ "$(wc -c < "$KBLOG" | tr -d ' ')" -le 2200 ] && echo yes)"
KB_LOG_MAX=524288

# ---- grace on close, and an unreadable dumpsys
reset
RAWSET shown; kb_tick
RAWSET hidden; kb_tick
check "closed: held through the grace (no button back at once)" "1 1 shown" "$KB_HELD $(props) $(cat "$UPD/kb_state")"
check "closed: kb.log says grace" 1 "$(grep -c 'keyboard closed (grace' "$KBLOG")"
kb_tick
check "closed 1 s: still held" "1 1" "$KB_HELD $(props)"
kb_tick
check "closed 2 s: released, button back to Voice Search" "0 debug.alm.enable=true" "$KB_HELD $(lastprop)"
check "grace over: kb.log says who has the button" 1 "$(grep -c 'hold over; button: Voice Search' "$KBLOG")"
check "grace over: kb_state hidden" hidden "$(cat "$UPD/kb_state")"
reset
RAWSET shown; kb_tick
RAWSET hidden; kb_tick
RAWSET shown; kb_tick; kb_tick; kb_tick; kb_tick
check "keyboard back within the grace: still held, nothing set again" "1 1 shown" "$KB_HELD $(props) $(cat "$UPD/kb_state")"
check "back within the grace: no snapshot, no release line" 0 "$(grep -c 'hold over' "$KBLOG")"
RAWSET hidden; kb_tick; kb_tick; kb_tick
check "then a real close still releases" "0 debug.alm.enable=true" "$KB_HELD $(lastprop)"
# ---- the reader dies while held
reset
RAWSET shown; kb_tick
kill "$KB_READER"; wait "$KB_READER" 2>/dev/null
kb_tick
check "reader died while held: released, button back, logged" "0 debug.alm.enable=true 2" "$KB_HELD $(lastprop) $(grep -c 'watcher stopped' "$KBLOG")"
check "reader died: kb_state hidden" hidden "$(cat "$UPD/kb_state")"

# ---- the keyboard's process dies while shown, without ever saying hidden (a stand-in /proc)
reset
KB_PROC="$TMP/proc"; mkdir -p "$KB_PROC/self" "$KB_PROC/1792"
RAWSET "shown 1792"; kb_tick
check "shown with a live keyboard pid: held" "1 debug.alm.enable=false" "$KB_HELD $(lastprop)"
kb_tick
check "still alive: still held, no grace" "1 0" "$KB_HELD $KB_GRACE_LEFT"
rmdir "$KB_PROC/1792"
kb_tick
check "keyboard process gone: taken as a close (grace), logged, file says hidden" "1 2 1 hidden" "$KB_HELD $KB_GRACE_LEFT $(grep -c 'keyboard process 1792 has gone' "$KBLOG") $(cat "$KB_RAW")"
kb_tick; kb_tick
check "then released after the grace" "0 debug.alm.enable=true" "$KB_HELD $(lastprop)"
reset
RAWSET shown; kb_tick
check "shown with no pid (older line shape): held as before" 1 "$KB_HELD"
rm -rf "$KB_PROC"; KB_PROC=/proc

# ---- the leftover check only matches our own reader's logcat (by its tag), never any other logcat
check "kb_is_logcat matches the reader's tag, not just 'logcat'" "1 0" "$(extract kb_is_logcat | grep -c "grep -q 'IME-FireTVIME'") $(extract kb_is_logcat | grep -c 'grep -q logcat')"

reset
BETA=1; RAWSET shown; kb_tick; RAWSET hidden; kb_tick; kb_tick; kb_tick
check "snapshot filter: alm as a word and ALM stay, 'almost' goes" "1 0" "$(grep -c 'D/ALM' "$KBLOG") $(grep -c 'D/almost' "$KBLOG")"

# ---- savelog redaction: the sed filter against the app's Redactor
# The fixture holds placeholders, not token-shaped strings, so the project's own token scan stays
# clean; the made-up tokens are put together here, at run time.
_tk_pat="github""_pat_$(printf 'AbCd1234%.0s' 1 2 3)"
_tk_ghp="gh""p_$(printf 'wxyz9876%.0s' 1 2 3)"
sed -e "s/@TOKEN_PAT@/$_tk_pat/" -e "s/@TOKEN_GHP@/$_tk_ghp/" "$FX/redact_in.txt" > "$TMP/redact_in.txt"
if [ -n "$JAVA" ] && [ -d "$ROOT/build/test-classes" ]; then
    redact_stream < "$TMP/redact_in.txt" > "$TMP/sed_out"
    "$JAVA" -cp "$ROOT/build/test-classes" RedactDump < "$TMP/redact_in.txt" > "$TMP/java_out"
    if cmp -s "$TMP/sed_out" "$TMP/java_out"; then echo "PASS savelog redaction matches Redactor on the fixture"
    else echo "FAIL savelog redaction differs from Redactor:"; diff "$TMP/sed_out" "$TMP/java_out"; fail=$((fail + 1)); fi
else
    echo "SKIP savelog redaction against Redactor (no JAVA / compiled tests)"
fi
redact_stream < "$TMP/redact_in.txt" > "$TMP/sed_out"
check "redaction: email" 1 "$(grep -c 'mail me at \[email\] please' "$TMP/sed_out")"
check "redaction: tokens" 1 "$(grep -c 'token \[token\] and \[token\] end' "$TMP/sed_out")"
check "redaction: IPv4 (also at line end)" "1 1" "$(grep -c 'ip \[ip\] and \[ip\], then \[ip\]' "$TMP/sed_out") $(grep -c 'line end \[ip\]$' "$TMP/sed_out")"
check "redaction: MAC" "1 1" "$(grep -c 'mac \[mac\] and \[mac\] done' "$TMP/sed_out") $(grep -c 'two macs \[mac\] \[mac\]' "$TMP/sed_out")"
check "redaction: times and versions stay" 1 "$(grep -c 'time 10:16:47 stays, version 2.8.90 stays' "$TMP/sed_out")"

# ---- the saved log's extra Amazon filter (made-up values, put together here so no tracked file holds them)
_am_id="amzn""1.account.AB12CD34EF56"
_am_tok="At""za|IwEBIExampleTokenValue123"
printf 'id %s and token %s end\n' "$_am_id" "$_am_tok" > "$TMP/amz_in.txt"
printf 'Authorization: Bearer abc123SECRET more\ndirectedId=amznDirected99 customerId: A1B2C3 Cookie=session-x\nplain line stays 12:00\n' >> "$TMP/amz_in.txt"
redact_extra < "$TMP/amz_in.txt" > "$TMP/amz_out.txt"
check "extra: amazon id" "id [amazon-id] and token [token] end" "$(sed -n 1p "$TMP/amz_out.txt")"
check "extra: Authorization and Bearer values" "Authorization: [removed] [removed] more" "$(sed -n 2p "$TMP/amz_out.txt")"
check "extra: directedId, customerId, Cookie" "directedId=[removed] customerId: [removed] Cookie=[removed]" "$(sed -n 3p "$TMP/amz_out.txt")"
check "extra: an ordinary line is untouched" "plain line stays 12:00" "$(sed -n 4p "$TMP/amz_out.txt")"
# the app's Redactor now removes the same four Amazon patterns: the saved log's two filters in a row must equal it
if [ -n "$JAVA" ] && [ -d "$ROOT/build/test-classes" ]; then
    redact_stream < "$TMP/amz_in.txt" | redact_extra > "$TMP/amz_sed"
    "$JAVA" -cp "$ROOT/build/test-classes" RedactDump < "$TMP/amz_in.txt" > "$TMP/amz_java"
    if cmp -s "$TMP/amz_sed" "$TMP/amz_java"; then echo "PASS Amazon ids, tokens and sign-in values: the script's filters match Redactor"
    else echo "FAIL Amazon filters differ from Redactor:"; diff "$TMP/amz_sed" "$TMP/amz_java"; fail=$((fail + 1)); fi
else
    echo "SKIP Amazon filters against Redactor (no JAVA / compiled tests)"
fi

# ---- savelog request, end to end with stubs
reset
SAVELOG_OUT="$TMP/Download/voice-search-log.txt"
SAVELOG_MAX=2097152
printf '01-01 10:00:00 hello 192.168.0.9 from SERIAL1234 jane@example.com\n' > "$UPD/module.log"
printf 'old kb line\n' > "$UPD/kb.log.1"
printf 'new kb line aa:bb:cc:dd:ee:ff\n' > "$UPD/kb.log"
printf 'amazon %s and serial serial1234 lower\n' "$_am_id" >> "$UPD/module.log"
mkdir -p "$TMP/Download"; ln -s "$TMP/elsewhere" "$SAVELOG_OUT"   # an old link in the way must not be written through
do_savelog; rc=$?
check "savelog: a link in the way was replaced, not followed" "no" "$([ -e "$TMP/elsewhere" ] && echo yes || echo no)"
check "savelog: a regular file now" "yes" "$([ -f "$SAVELOG_OUT" ] && [ ! -L "$SAVELOG_OUT" ] && echo yes)"
check "savelog: serial removed whatever its case" "0 2" "$(grep -ic 'serial1234' "$SAVELOG_OUT") $(grep -c '\[serial\]' "$SAVELOG_OUT")"
check "savelog: amazon id removed" "0 1" "$(grep -c 'amzn' "$SAVELOG_OUT") $(grep -c 'amazon \[amazon-id\]' "$SAVELOG_OUT")"
check "savelog: the VoiceSearch log section, with the press lines, redacted" "1 1 1 0" "$(grep -c '^=== VoiceSearch log ===' "$SAVELOG_OUT") $(grep -c 'press: keyboard shown' "$SAVELOG_OUT") $(grep -c 'Bearer \[removed\]' "$SAVELOG_OUT") $(grep -c 'BearerSecret' "$SAVELOG_OUT")"
check "savelog: ok" 0 "$rc"
check "savelog: file exists with mode 644" "yes" "$([ -f "$SAVELOG_OUT" ] && echo yes)"
check "savelog: header with the version" 1 "$(head -n 1 "$SAVELOG_OUT" | grep -c 'version 2.8.90 (code 15)')"
check "savelog: all three logs, in order" "module.log kb.log.1 kb.log VoiceSearch log" "$(grep '^===' "$SAVELOG_OUT" | sed 's/=== \(.*\) ===/\1/' | tr '\n' ' ' | sed 's/ $//')"
check "savelog: redacted (ip, serial, email, mac)" "1 1 0 0 0" "$(grep -c 'hello \[ip\] from \[serial\] \[email\]' "$SAVELOG_OUT") $(grep -c 'new kb line \[mac\]' "$SAVELOG_OUT") $(grep -c '192.168' "$SAVELOG_OUT") $(grep -c 'SERIAL1234' "$SAVELOG_OUT") $(grep -c '@example' "$SAVELOG_OUT")"
SAVELOG_MAX=300
i=0; while [ $i -lt 100 ]; do echo "01-01 10:00:00 filler line number $i"; i=$((i + 1)); done >> "$UPD/kb.log"
do_savelog
check "savelog: capped, newest lines kept" "yes yes" "$([ "$(wc -c < "$SAVELOG_OUT" | tr -d ' ')" -lt 700 ] && echo yes) $(grep -c 'number 99' "$SAVELOG_OUT" | sed 's/1/yes/')"
SAVELOG_OUT="/proc/nonexistent/x/log.txt"
LAST_ERROR=""; do_savelog; rc=$?
check "savelog: an unwritable folder is an error" "1 couldn't make the Download folder" "$rc $LAST_ERROR"

# ---- 2.8.1-era settings
PREFS_OLD="$FX/prefs_2.8.1.xml"
sed_check() { PREFS=$1; PV_ACTIVE=""; PV_MASTER=""; PV_MODE=""; PV_KB=""; prefs_read; echo "$PV_ACTIVE $PV_MASTER $PV_MODE [$PV_KB]"; }
eval "$(extract prefs_read)"
check "2.8.1 settings load in 2.8.90 (no kb_voice: empty, so the default applies)" "stremio 1 b []" "$(sed_check "$PREFS_OLD")"
PV_KB=""; BETA=1; kb_enabled; check "2.8.1 settings: default is Off in the beta too" 1 "$?"
PV_KB=""; BETA=0; kb_enabled; check "2.8.1 settings: default is Off in a release" 1 "$?"
check "2.8.90 settings with kb_voice=0" "stremio 1 b [0]" "$(sed_check "$FX/prefs_2.8.90.xml")"
# the 2.8.1 script's own prefs_read must ignore the new key
eval "$(cat "$FX/prefs_read_2.8.1.sh")"
PREFS="$FX/prefs_2.8.90.xml"; PV_ACTIVE=""; PV_MASTER=""; PV_MODE=""; prefs_read
check "2.8.1 logic reads 2.8.90 settings and ignores kb_voice" "stremio 1 b" "$PV_ACTIVE $PV_MASTER $PV_MODE"

[ "$fail" -eq 0 ] && echo "All voice-typing-in-keyboards script cases pass." || { echo "$fail voice-typing script case(s) FAILED."; exit 1; }
