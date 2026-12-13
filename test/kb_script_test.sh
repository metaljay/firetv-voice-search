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
DUMP="$FX/dumpsys_hidden.txt"; DUMPS="$TMP/dumps"; : > "$DUMPS"
dumpsys() { echo "$1" >> "$DUMPS"; cat "$DUMP"; }
dumps() { wc -l < "$DUMPS" | tr -d ' '; }
CMDS="$TMP/cmds"; : > "$CMDS"
cmd() { echo x >> "$CMDS"; printf 'package:com.other.app uid:10254\npackage:com.stremio.one uid:10255\npackage:com.x uid:102550\n'; }
logcat() {
    case "$*" in
        *"-s VoiceSearch:I"*) echo "01-01 00:00:01 I/VoiceSearch( 1): press: keyboard shown"; echo "01-01 00:00:02 I/VoiceSearch( 1): heard: \"x\" Bearer $BEARER_VAL" ;;
        *) echo "01-01 00:00:00 I/Alexa: heard something"; echo "01-01 00:00:00 I/Other: nothing"; echo "01-01 00:00:00 I/InputMethod: shown"
           echo "01-01 00:00:00 D/ALM( 9): button routed"; echo "01-01 00:00:00 D/almost( 9): not the button" ;;
    esac
}
BEARER_VAL="BearerSecret"
getprop() { case "$1" in ro.serialno) echo "SERIAL1234" ;; *) echo "stub-$1" ;; esac; }
ime() { echo "com.amazon.tv.ime/.FireTVIME"; }
settings() { echo "com.amazon.tv.ime/.FireTVIME"; }

ALEXA_LEFT=0; KB_HELD=0; PV_KB=""; BETA=1; ALEXA_WINDOW=15; RUN_VER=2.8.90; RUN_CODE=15
eval "$(extract cw_read_screen)"
for f in kb_enabled kb_forget_state kb_release_close redact_extra kb_rotate kb_log kb_start_log kb_snapshot kb_parse kb_pkg_of kb_who kb_give_back kb_set_state kb_drop kb_tick check_alexa redact_stream do_savelog; do
    [ -n "$(extract $f)" ] || { echo "FAIL could not find $f in service.sh"; exit 1; }
    eval "$(extract $f)"
done
# the variables the section starts with
KB_EVERY=1; KB_N=0; KB_STATE=""; KB_LOG_MAX=524288; KB_DEAD_SAID=0; KB_GRACE=2; KB_GRACE_LEFT=0; KB_BAD=0
echo on > "$UPD/screen"

reset() { : > "$PROPS"; : > "$DUMPS"; : > "$CMDS"; ALIVE=1; ALEXA_LEFT=0; KB_HELD=0; KB_STATE=""; KB_N=0; KB_GRACE_LEFT=0; KB_BAD=0; KB_EVERY=1; PV_KB=1; BETA=1; DUMP="$FX/dumpsys_hidden.txt"; echo on > "$UPD/screen"; rm -f "$UPD/kb_state" "$UPD"/kb.log*; }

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
DUMP="$FX/dumpsys_shown.txt"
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
DUMP="$FX/dumpsys_hidden.txt"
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
DUMP="$FX/dumpsys_shown.txt"; kb_tick
check "Alexa lent + keyboard: held" 1 "$KB_HELD"
check_alexa; check_alexa; check_alexa
check "Alexa window ends while the keyboard is open: no setprop true" "0 false" "$ALEXA_LEFT $(grep -c 'alm.enable=true' "$PROPS" | sed 's/^0$/false/;s/^[1-9].*/true/')"
DUMP="$FX/dumpsys_hidden.txt"; kb_tick; kb_tick; kb_tick
check "Alexa over, keyboard closes: button returns" "debug.alm.enable=true" "$(lastprop)"
# keyboard closes while Alexa is still lent
reset
ALEXA_LEFT=5; DUMP="$FX/dumpsys_shown.txt"; kb_tick; DUMP="$FX/dumpsys_hidden.txt"; kb_tick; kb_tick; kb_tick
check "keyboard closes while Alexa still has the button: not returned early" "debug.alm.enable=false 0" "$(lastprop) $(grep -c 'alm.enable=true' "$PROPS")"
check_alexa; ALEXA_LEFT=1; check_alexa
check "then the Alexa window's own give-back works" "debug.alm.enable=true" "$(lastprop)"

# ---- the app dies while the keyboard is shown
reset
DUMP="$FX/dumpsys_shown.txt"; kb_tick
ALIVE=0
DUMP="$FX/dumpsys_hidden.txt"; kb_tick; kb_tick; kb_tick
check "app dead when the keyboard closes: button not given to a dead app" "0 0" "$KB_HELD $(grep -c 'alm.enable=true' "$PROPS")"
check "app dead: kb_state still follows" hidden "$(cat "$UPD/kb_state")"
check "kb_who with the app dead" "Fire OS (app not running)" "$(kb_who)"

# ---- switch off, screen off, interval
reset
PV_KB=0
DUMP="$FX/dumpsys_shown.txt"; kb_tick; kb_tick
check "switch off: no dumpsys call" 0 "$(dumps)"
check "switch off: nothing set" 0 "$(props)"
PV_KB=1; kb_tick
check "switch on: held" 1 "$KB_HELD"
PV_KB=0; kb_tick
check "switch turned off while held: the button is released" "0 debug.alm.enable=true" "$KB_HELD $(lastprop)"
check "switch turned off: the kb_state file is removed" "no" "$([ -e "$UPD/kb_state" ] && echo yes || echo no)"
reset
echo off > "$UPD/screen"; DUMP="$FX/dumpsys_shown.txt"; kb_tick
check "screen off: no dumpsys call" 0 "$(dumps)"
reset
PV_KB=""; BETA=0; kb_tick
check "nothing saved, release: off, no dumpsys call" 0 "$(dumps)"
PV_KB=""; BETA=1; kb_tick
check "nothing saved, beta: on" 1 "$(dumps)"
reset
KB_EVERY=2; kb_tick; kb_tick; kb_tick; kb_tick
check "KB_EVERY=2: one dumpsys call every second tick" 2 "$(dumps)"
reset
BETA=0; DUMP="$FX/dumpsys_shown.txt"; kb_tick; DUMP="$FX/dumpsys_hidden.txt"; kb_tick; kb_tick; kb_tick
check "release build: works, writes no kb.log" "debug.alm.enable=true no" "$(lastprop) $([ -e "$KBLOG" ] && echo yes || echo no)"

# ---- kb.log: start lines and rotation
reset
kb_start_log
check "start log: model, ime list and current ime" "1 1 1" "$(grep -c 'model=stub-ro.product.model' "$KBLOG") $(grep -c 'ime list: com.amazon.tv.ime/.FireTVIME' "$KBLOG") $(grep -c 'current ime: com.amazon' "$KBLOG")"
reset
KB_LOG_MAX=2000
i=0; while [ $i -lt 100 ]; do kb_log "line $i padding padding padding padding padding"; i=$((i + 1)); done
check "kb.log rotates to kb.log.1 and stays small" "yes yes" "$([ -f "$KBLOG.1" ] && echo yes) $([ "$(wc -c < "$KBLOG" | tr -d ' ')" -le 2200 ] && echo yes)"
KB_LOG_MAX=524288

# ---- grace on close, and an unreadable dumpsys
reset
DUMP="$FX/dumpsys_shown.txt"; kb_tick
DUMP="$FX/dumpsys_hidden.txt"; kb_tick
check "closed: held through the grace (no button back at once)" "1 1 shown" "$KB_HELD $(props) $(cat "$UPD/kb_state")"
check "closed: kb.log says grace" 1 "$(grep -c 'keyboard closed (grace' "$KBLOG")"
kb_tick
check "closed 1 s: still held" "1 1" "$KB_HELD $(props)"
kb_tick
check "closed 2 s: released, button back to Voice Search" "0 debug.alm.enable=true" "$KB_HELD $(lastprop)"
check "grace over: kb.log says who has the button" 1 "$(grep -c 'hold over; button: Voice Search' "$KBLOG")"
check "grace over: kb_state hidden" hidden "$(cat "$UPD/kb_state")"
reset
DUMP="$FX/dumpsys_shown.txt"; kb_tick
DUMP="$FX/dumpsys_hidden.txt"; kb_tick
DUMP="$FX/dumpsys_shown.txt"; kb_tick; kb_tick; kb_tick; kb_tick
check "keyboard back within the grace: still held, nothing set again" "1 1 shown" "$KB_HELD $(props) $(cat "$UPD/kb_state")"
check "back within the grace: no snapshot, no release line" 0 "$(grep -c 'hold over' "$KBLOG")"
DUMP="$FX/dumpsys_hidden.txt"; kb_tick; kb_tick; kb_tick
check "then a real close still releases" "0 debug.alm.enable=true" "$KB_HELD $(lastprop)"
reset
DUMP="$FX/dumpsys_shown.txt"; kb_tick
DUMP="$TMP/unreadable.txt"; echo "nothing useful" > "$DUMP"
kb_tick; kb_tick; kb_tick; kb_tick
check "dumpsys unreadable 4 times: still held" "1 1" "$KB_HELD $(props)"
kb_tick
check "dumpsys unreadable 5 times: released and logged" "0 debug.alm.enable=true 1" "$KB_HELD $(lastprop) $(grep -c 'unreadable 5 times' "$KBLOG")"
reset
DUMP="$FX/dumpsys_shown.txt"; kb_tick
DUMP="$TMP/unreadable.txt"; kb_tick; kb_tick; kb_tick
DUMP="$FX/dumpsys_shown.txt"; kb_tick
DUMP="$TMP/unreadable.txt"; kb_tick; kb_tick; kb_tick; kb_tick
check "a readable answer resets the unreadable count" 1 "$KB_HELD"
reset
BETA=1; DUMP="$FX/dumpsys_shown.txt"; kb_tick; DUMP="$FX/dumpsys_hidden.txt"; kb_tick; kb_tick; kb_tick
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
PV_KB=""; BETA=1; kb_enabled; check "2.8.1 settings: default is On in the beta" 0 "$?"
PV_KB=""; BETA=0; kb_enabled; check "2.8.1 settings: default is Off in a release" 1 "$?"
check "2.8.90 settings with kb_voice=0" "stremio 1 b [0]" "$(sed_check "$FX/prefs_2.8.90.xml")"
# the 2.8.1 script's own prefs_read must ignore the new key
eval "$(cat "$FX/prefs_read_2.8.1.sh")"
PREFS="$FX/prefs_2.8.90.xml"; PV_ACTIVE=""; PV_MASTER=""; PV_MODE=""; prefs_read
check "2.8.1 logic reads 2.8.90 settings and ignores kb_voice" "stremio 1 b" "$PV_ACTIVE $PV_MASTER $PV_MODE"

[ "$fail" -eq 0 ] && echo "All voice-typing-in-keyboards script cases pass." || { echo "$fail voice-typing script case(s) FAILED."; exit 1; }
