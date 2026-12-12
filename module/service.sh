#!/system/bin/sh
# Voice Search: runs as root late in every boot (Magisk "late_start service").
#
# 1. Waits for the system, then gives the app the two things it needs.
# 2. Installs the setup app (the "Voice Search" tile app, which puts a tile on Amazon's home
#    screen; that screen hides system apps like ours) when it is missing or the add-on's copy is
#    newer. Never a downgrade.
# 3. Starts the app's service.
# 4. Every second (the app's "Alexa" hand-off, and the TiviMate helper), every 10 seconds (the rest):
#    - points the voice button at our app while the app is alive, and hands it
#      back to Alexa when the app is not (restarting the app);
#    - does what the app asked for in its updates folder: install a downloaded
#      update, go back to the kept previous version, remove the add-on (at the next
#      restart), or restart the stick;
#    - after an update, watches the first start of the new version and goes back
#      to the old one if the new one never runs;
#    - when the app has asked for it (a file called "alexa" in its folder), gives the voice
#      button to real Alexa for 15 seconds, then takes it back;
#    - switches the app's TiviMate helper (an accessibility helper limited to TiviMate) on
#      while TiviMate is the chosen app, and off again otherwise;
#    - Continue Watching: runs the root helper cw.dex once, and logs one line, when something can have
#      changed: the app asked (a file called "cw_request": the screen went off or on, a card was removed,
#      a setting changed), a covered app's history changed (every 15 seconds, mode b), Amazon's saved row
#      changed, or a picture is due to be retried. It only runs while the home screen is not showing
#      (see cw_home_showing). The app also writes the screen state to a file called "screen", so this
#      script never has to ask the system whether the screen is on; and the settings are read again
#      only when their file changes (prefs_refresh).
#
# The app (no root) checks GitHub, downloads and proves the zip is genuine. This
# script (root) does the rest. They talk through two files in the app's own
# private folder: the app writes "request", this script writes "status".

MODDIR=${0%/*}
PKG=com.metaljay.stremiovoice
SERVICE="$PKG/.VoiceService"
TAG=VoiceSearchModule
MODID=stremio_voice

# Writes to the system log, and also keeps the last ~200 lines in a file in the app's shared
# folder ("module.log"), which the app reads for "Send a problem report" (the app can't read
# this script's lines from the system log). Trimmed when it passes 300 lines.
say() {
    log -t "$TAG" "$1"
    [ -d "$UPD" ] || return 0
    _say_f="$UPD/module.log"   # _say_ names: say runs in the caller's shell, so a plain n or f would clobber its own
    [ -f "$_say_f" ] || { : > "$_say_f"; own "$_say_f"; }
    echo "$(date '+%m-%d %H:%M:%S') $1" >> "$_say_f"
    _say_n=$(wc -l < "$_say_f")
    if [ "${_say_n:-0}" -gt 300 ]; then
        tail -n 200 "$_say_f" > "$_say_f.tmp" && own "$_say_f.tmp" && mv -f "$_say_f.tmp" "$_say_f"
    fi
}

# ---------- updates ----------

UPD=/data/data/$PKG/files/update        # the app's folder for requests and downloads
BACKUP=/data/adb/stremio_voice_prev     # the previous version, kept for "Go back"
TRIAL=/data/adb/stremio_voice_trial     # present while a new version is on trial
NOTICE=/data/adb/stremio_voice_notice   # one-time "went back" message for the app
STAGED=/data/adb/modules_update/$MODID  # where Magisk looks, at the next boot, for a module to apply
LOG=/data/adb/stremio_voice_update.log
STAGE_TMP=/data/adb/stremio_voice_stage # where a version is unpacked and checked before it is put in place

LAST_TOKEN=""
LAST_RESULT=""
LAST_ERROR=""

# prop FILE KEY: the value of KEY=value in FILE.
prop() { grep "^$2=" "$1" 2>/dev/null | head -n 1 | cut -d= -f2- | tr -d '\r'; }

RUN_VER=$(prop "$MODDIR/module.prop" version)
RUN_CODE=$(prop "$MODDIR/module.prop" versionCode)

# A kept copy that isn't older than the running version (for example after a zip was
# installed by hand) isn't a "previous version": drop it, so Go back never shows it.
if [ -f "$BACKUP/module.prop" ]; then
    b_code=$(prop "$BACKUP/module.prop" versionCode)
    if [ "${b_code:-0}" -ge "${RUN_CODE:-0}" ] 2>/dev/null; then rm -rf "$BACKUP"; fi
fi

# Magisk's own busybox: the unzip that Magisk itself unpacks modules with.
BB=/data/adb/magisk/busybox

# Left over from a crash part-way through staging: nothing there is ever used.
rm -rf "$STAGE_TMP" "$BACKUP.tmp"

fail() { LAST_ERROR="$1"; say "update: $1"; return 1; }

# Gives a file the owner and SELinux label of the app's folder, so the app can read it.
own() {
    uid=$(stat -c %u "$UPD" 2>/dev/null)
    [ -n "$uid" ] && chown "$uid:$uid" "$1"
    chcon --reference="$UPD" "$1" 2>/dev/null
    chmod 600 "$1"
}

# Tells the app where things stand, if that has changed. Called every round, so the
# status is also fresh after a restart (it would otherwise still describe the old version).
write_status() {
    [ -d "$UPD" ] || return 0
    tmp="$UPD/status.tmp"
    {
        echo "running=$RUN_VER"
        [ -f "$MODDIR/remove" ] && echo "removing=1"
        [ -f "$STAGED/module.prop" ] && echo "staged=$(prop "$STAGED/module.prop" version)"
        [ -f "$BACKUP/module.prop" ] && echo "prev=$(prop "$BACKUP/module.prop" version)"
        # The notice file holds the message, then the version that failed (the app skips it).
        [ -f "$NOTICE" ] && echo "notice=$(sed -n 1p "$NOTICE")" && echo "notice_version=$(sed -n 2p "$NOTICE")"
        echo "last_token=$LAST_TOKEN"
        echo "result=$LAST_RESULT"
        echo "error=$LAST_ERROR"
    } > "$tmp"
    if cmp -s "$tmp" "$UPD/status"; then
        rm -f "$tmp"
        return 0
    fi
    own "$tmp"
    mv -f "$tmp" "$UPD/status"
}

# Gives a module folder the owner, modes and label Magisk gives modules it installs.
fix_perms() {
    chown -R 0:0 "$1"
    find "$1" -type d -exec chmod 755 {} \;
    find "$1" -type f -exec chmod 644 {} \;
    find "$1" -type f -name '*.sh' -exec chmod 755 {} \;
    chcon -R u:object_r:system_file:s0 "$1" 2>/dev/null
}

# Makes the folder in $STAGE_TMP the module Magisk applies at the next boot. It was unpacked
# or copied elsewhere first and is moved in with ONE rename, so Magisk never sees a half-written
# copy, and nothing is written into the running module (not even its module.prop).
publish_stage() {
    fix_perms "$STAGE_TMP"
    mkdir -p "$(dirname "$STAGED")" || return 1
    rm -rf "$STAGED"
    mv "$STAGE_TMP" "$STAGED" || return 1
    touch "$MODDIR/update"
    return 0
}

# Stages the kept previous version.
stage_backup() {
    rm -rf "$STAGE_TMP"
    if ! cp -a "$BACKUP" "$STAGE_TMP" || ! publish_stage; then
        rm -rf "$STAGE_TMP"
        return 1
    fi
    return 0
}

# install SHA256: install the zip the app downloaded (the app has already proved it genuine).
do_install() {
    sha=$1
    zip="$UPD/update.zip"
    case "$sha" in
        *[!0-9a-f]*|"") fail "bad request"; return 1 ;;
    esac
    [ "${#sha}" -eq 64 ] || { fail "bad request"; return 1; }
    [ -f "$zip" ] || { fail "no download was found"; return 1; }
    got=$(sha256sum "$zip" | cut -d' ' -f1)
    if [ "$got" != "$sha" ]; then
        rm -f "$zip"
        fail "the download changed on the way"
        return 1
    fi
    [ -x "$BB" ] || { fail "Magisk's tools weren't found"; return 1; }
    props=$("$BB" unzip -p "$zip" module.prop 2>/dev/null | tr -d '\r')
    new_id=$(echo "$props" | grep '^id=' | head -n 1 | cut -d= -f2-)
    new_ver=$(echo "$props" | grep '^version=' | head -n 1 | cut -d= -f2-)
    new_code=$(echo "$props" | grep '^versionCode=' | head -n 1 | cut -d= -f2-)
    if [ "$new_id" != "$MODID" ] || [ -z "$new_ver" ]; then
        rm -f "$zip"
        fail "the download isn't a Voice Search update"
        return 1
    fi
    if [ "${new_code:-0}" -le "${RUN_CODE:-0}" ] 2>/dev/null; then
        rm -f "$zip"
        fail "the download isn't newer than this version"
        return 1
    fi

    # Keep the running version first, to a temporary place, so a failed install
    # leaves any earlier "Go back" copy alone. The stamps are dropped on purpose:
    # without them the cached app details refresh when this copy is restored.
    rm -rf "$BACKUP.tmp"
    if ! cp -a "$MODDIR" "$BACKUP.tmp"; then
        rm -rf "$BACKUP.tmp"
        fail "couldn't keep the current version"
        return 1
    fi
    rm -f "$BACKUP.tmp/apk.sha256" "$BACKUP.tmp/tile.sha256" "$BACKUP.tmp/update" \
        "$BACKUP.tmp/remove" "$BACKUP.tmp/disable"

    # Unpack into a temporary folder and check it there. Never META-INF (the signature files);
    # the module has no customize.sh, so nothing else Magisk's installer does is needed.
    # A version that was already staged, and the running module, are not touched until the
    # new one is complete and moved into place in one step.
    rm -rf "$STAGE_TMP"
    mkdir -p "$STAGE_TMP"
    if ! "$BB" unzip -o "$zip" -x 'META-INF/*' -d "$STAGE_TMP" > "$LOG" 2>&1 \
        || [ ! -f "$STAGE_TMP/module.prop" ] \
        || [ ! -f "$STAGE_TMP/system/priv-app/StremioVoice/StremioVoice.apk" ] \
        || [ "$(prop "$STAGE_TMP/module.prop" id)" != "$MODID" ] \
        || [ "$(prop "$STAGE_TMP/module.prop" versionCode)" != "$new_code" ] \
        || ! publish_stage; then
        rm -rf "$STAGE_TMP" "$BACKUP.tmp"
        fail "the update couldn't be unpacked"
        return 1
    fi

    rm -rf "$BACKUP"
    mv "$BACKUP.tmp" "$BACKUP"
    {
        echo "new_ver=$new_ver"
        echo "new_code=$new_code"
        echo "prev_ver=$RUN_VER"
        echo "prev_code=$RUN_CODE"
    } > "$TRIAL"
    chmod 600 "$TRIAL"
    rm -f "$zip" "$NOTICE"
    TRIAL_ON=0   # an update installed during a trial must not be undone by that trial's revert
    say "update $new_ver staged, restart to finish"
    return 0
}

# goback: stage the kept previous version. It is one step only: the copy is then removed.
do_goback() {
    if [ ! -f "$BACKUP/module.prop" ]; then
        fail "no earlier version is kept"
        return 1
    fi
    helper_off_for_version_change
    if ! stage_backup; then
        HELPER_LOCKED=0; LAST_WANT=""   # nothing was staged: let the helper follow the app's choice again
        fail "couldn't get the earlier version ready"
        return 1
    fi
    rm -f "$TRIAL" "$NOTICE"
    rm -rf "$BACKUP"
    TRIAL_ON=0   # likewise: going back during a trial must not be undone by a revert
    say "going back to $(prop "$STAGED/module.prop" version), restart to finish"
    return 0
}

# remove: take the add-on away at the next restart (the same "remove" file Magisk's own Remove
# button creates; uninstall.sh then takes our accessibility entry out). A restart is then allowed.
do_remove() {
    touch "$MODDIR/remove" || { fail "couldn't mark the add-on for removal"; return 1; }
    say "removal requested, restart to finish"
    return 0
}

# restart: only when something is waiting for it. The caller restarts after writing the status.
do_restart() {
    if [ ! -f "$STAGED/module.prop" ] && [ ! -f "$MODDIR/remove" ]; then
        fail "nothing is waiting for a restart"
        return 1
    fi
    RESTART_NOW=1
    return 0
}

# Handles one request from the app, if there is one.
handle_request() {
    [ -f "$UPD/request" ] || return 0
    line=$(head -n 1 "$UPD/request" | tr -d '\r')
    rm -f "$UPD/request"
    cmd=${line%% *}
    rest=${line#* }
    LAST_ERROR=""
    RESTART_NOW=0
    case "$cmd" in
        install)
            arg=${rest%% *}
            LAST_TOKEN=${rest#* }
            do_install "$arg"
            ;;
        goback|restart|ack|remove)
            LAST_TOKEN=$rest
            case "$cmd" in
                remove) do_remove ;;
                goback) do_goback ;;
                restart) do_restart ;;
                ack) rm -f "$NOTICE" ;;
            esac
            ;;
        *)
            LAST_TOKEN=$rest
            fail "unknown request"
            ;;
    esac
    if [ $? -eq 0 ]; then LAST_RESULT=ok; else LAST_RESULT=failed; fi
    write_status
    if [ "$RESTART_NOW" = 1 ]; then
        say "restarting at the user's request"
        sync
        reboot
    fi
}

# The new version never ran properly: stage the kept old one and tell the user.
# The stick is never restarted by itself; someone may be watching a programme.
do_revert() {
    t_new=$(prop "$TRIAL" new_ver)
    t_prev=$(prop "$TRIAL" prev_ver)
    rm -f "$TRIAL"
    helper_off_for_version_change
    if [ -f "$BACKUP/module.prop" ] && stage_backup; then
        printf '%s\n%s\n' "Went back to $t_prev because $t_new didn’t start." "$t_new" > "$NOTICE"
        chmod 600 "$NOTICE"
        rm -rf "$BACKUP"
        say "$t_new didn't start; $t_prev is staged, waiting for a restart"
        # Posted as the "shell" user: Android drops notifications posted by root.
        SU=$(command -v su 2>/dev/null)
        [ -z "$SU" ] && SU=/product/bin/su
        "$SU" 2000 -c "cmd notification post -S bigtext -t 'Voice Search' voice-search-revert 'Voice Search $t_new didn’t start. Restart to go back to $t_prev.'" >/dev/null 2>&1
    else
        HELPER_LOCKED=0; LAST_WANT=""
        say "$t_new didn't start and there is no earlier version to go back to"
    fi
    write_status
}

# Is this the first run of a version that was just installed by an update?
TRIAL_ON=0
if [ -f "$TRIAL" ]; then
    t_code=$(prop "$TRIAL" new_code)
    if [ "$t_code" = "$RUN_CODE" ]; then
        TRIAL_ON=1
    elif [ "${t_code:-0}" -gt "${RUN_CODE:-0}" ] 2>/dev/null && [ -d "$STAGED" ]; then
        :   # the update is staged but the stick hasn't restarted yet
    else
        rm -f "$TRIAL"  # left over from something else
    fi
fi

# ---------- the TiviMate helper ----------

. "$MODDIR/a11y_list.sh"   # adds or removes our entry in Android's list of accessibility helpers

PREFS=/data/data/$PKG/shared_prefs/voice_search.xml
LAST_WANT=""
HELPER_LOCKED=0   # set when a version change is staged: the helper stays off until the restart

# The settings this script follows are remembered here, not read again every second: "active_target"
# (the app the voice button really searches in), "cw_master" and "cw_mode" (Continue Watching).
# prefs_refresh, called once a second, reads the settings file again only when it is newer than a
# marker file. The shell's own "-nt" does that comparison, so an idle second starts no program.
PREFS_MARK=$UPD/vs_prefs.mark   # in the app's own folder: /data/local/tmp can be written by adb's user, and root must not follow a link planted there
PV_ACTIVE=""; PV_MASTER=""; PV_MODE=""
PV_AGAIN=0   # 1: read once more next second (file dates are whole seconds, so a save in the same second as a read could be missed)

# pref KEY: a text setting the app saved (empty if not set), as last read by prefs_refresh.
pref() {
    case "$1" in
        active_target) echo "$PV_ACTIVE" ;;
        cw_master) echo "$PV_MASTER" ;;
        cw_mode) echo "$PV_MODE" ;;
    esac
}

# Reads the three settings from the file, with one sed.
prefs_read() {
    _pv=$(sed -n \
        -e 's/.*<string name="active_target">\(.*\)<\/string>.*/active=\1/p' \
        -e 's/.*<string name="cw_master">\(.*\)<\/string>.*/master=\1/p' \
        -e 's/.*<string name="cw_mode">\(.*\)<\/string>.*/mode=\1/p' "$PREFS" 2>/dev/null)
    PV_ACTIVE=""; PV_MASTER=""; PV_MODE=""
    while IFS= read -r _pv_l; do
        case "$_pv_l" in
            active=*) PV_ACTIVE=${_pv_l#active=} ;;
            master=*) PV_MASTER=${_pv_l#master=} ;;
            mode=*) PV_MODE=${_pv_l#mode=} ;;
        esac
    done <<EOF
$_pv
EOF
}

# Once a second: picks up a changed settings file, and only then. The marker is touched before the
# file is read, so a save made while it is being read still counts as newer next time.
prefs_refresh() {
    # (busybox's "-nt" is false when the marker does not exist yet, so a missing marker is tested first)
    if [ -f "$PREFS" ] && { [ ! -e "$PREFS_MARK" ] || [ "$PREFS" -nt "$PREFS_MARK" ]; }; then
        touch "$PREFS_MARK"
        prefs_read
        PV_AGAIN=1
    elif [ "$PV_AGAIN" = 1 ]; then
        PV_AGAIN=0
        prefs_read
    fi
}

# Makes Android's list match what the app is using: our helper is on only while TiviMate is
# the app the voice button searches in. Works only when that has changed since the last look
# (the settings tool is slow to start). Other apps' entries in the list are never touched.
sync_helper() {
    [ "$HELPER_LOCKED" = 1 ] && return 0
    # "active_target" is the app the voice button really searches in (the app writes it: the saved
    # choice, or the fallback when nothing is saved or the saved app is gone). Not written yet
    # (just booted, or an older version): leave things as they are.
    active=$PV_ACTIVE   # (what pref active_target gives, without starting a copy of the shell every second)
    [ -z "$active" ] && return 0
    want=0
    [ "$active" = tivimate ] && want=1
    [ "$want" = "$LAST_WANT" ] && return 0
    LAST_WANT=$want
    if [ "$want" = 1 ]; then
        a11y_enable && say "TiviMate helper switched on"
    else
        a11y_disable && say "TiviMate helper switched off"
    fi
}

# Before a different version is staged (going back, or an automatic revert) our entry comes out:
# the other version knows nothing about it, and would leave it behind.
helper_off_for_version_change() {
    HELPER_LOCKED=1
    a11y_disable
    say "TiviMate helper switched off for the version change"
}

# ---------- the "Alexa" hand-off ----------

ALEXA_WINDOW=15   # seconds the voice button stays with real Alexa
ALEXA_LEFT=0      # seconds of that window still to go; 0 when the app has the button

# Called once a second. The app writes "alexa" to its folder when the listener says just "Alexa".
# Alexa's own text input can't be reached, so the next press goes to her: the diversion switch goes
# off now (it is read live, like when the app dies) and back on once the window has been counted
# down. Counted in these calls, not with the clock, so a clock jump can't stretch or cut it short.
check_alexa() {
    if [ -f "$UPD/alexa" ]; then
        rm -f "$UPD/alexa"
        setprop debug.alm.enable false
        ALEXA_LEFT=$ALEXA_WINDOW
        say "Alexa hand-off: the voice button is Alexa's for ${ALEXA_WINDOW} s"
    elif [ "$ALEXA_LEFT" -gt 0 ]; then
        ALEXA_LEFT=$((ALEXA_LEFT - 1))
        if [ "$ALEXA_LEFT" -eq 0 ] && pidof "$PKG" >/dev/null 2>&1; then
            setprop debug.alm.enable true
            say "Alexa hand-off over: the voice button is ours again"
        fi
    fi
}

# ---------- the tile app ----------

TILE_PKG=com.metaljay.voicesearchtile
TILE_APK="$MODDIR/tile/VoiceSearchTile.apk"
TILE_STAMP="$MODDIR/tile.sha256"
TILE_VERSION="$MODDIR/tile.version"   # the versionCode of the app in tile/, written by build.sh

. "$MODDIR/tile_check.sh"   # tile_should_install

# Installs the setup app when it is missing, or when the add-on's copy has a higher versionCode
# than the installed one (see tile_check.sh). Never a downgrade: the app is also installed on its
# own from app stores, and a newer copy stays.
install_tile() {
    [ -f "$TILE_APK" ] || return 0
    tile_should_install "$TILE_PKG" "$TILE_VERSION" || return 0
    new=$(sha256sum "$TILE_APK" | cut -d' ' -f1)
    # The package manager can't read the add-on's folder, so hand it a copy.
    tmp=/data/local/tmp/VoiceSearchTile.apk
    cp "$TILE_APK" "$tmp" && chmod 644 "$tmp"
    # If Android refuses the in-place update (a copy signed with another key), replace it
    # (the setup app holds no settings).
    if pm install -r "$tmp" >/dev/null 2>&1 \
        || { pm uninstall "$TILE_PKG" >/dev/null 2>&1; pm install "$tmp" >/dev/null 2>&1; }; then
        echo "$new" > "$TILE_STAMP"
        say "tile app installed"
    else
        say "tile app install failed"
    fi
    rm -f "$tmp"
}

# ---------- Continue Watching ----------

CWDIR=/data/data/$PKG/files/cw          # the helper's working folder (owned by the app)
CW_DEX="$MODDIR/cw.dex"                 # the root helper: runs once, then exits
CW_STREMIO=/data/data/com.stremio.one/shared_prefs/core.xml
CW_NUVIO=/data/data/com.nuvio.tv/files/datastore/watch_progress_recent_preferences.preferences_pb
CW_WUPLAY=/data/data/app.wuplay.androidtv/files/datastore/library.preferences_pb
CW_STDIR=/data/data/org.smarttube.stable/files/app_prefs   # SmartTube: one *_state_updater_data file per account (the shell only looks at dates and sizes, never names)
CW_TIVI=/data/data/ar.tvplayer.tv/databases/TvPlayer.db   # TiviMate's database (WAL: its news lands in the -wal file first)
CW_TICK=0          # seconds since the loop began (counted in calls, so a clock jump can't confuse it)
CW_DUE=0           # 1: the home screen's row should be brought up to date
CW_REASON=""       # why (see cw_due)
CW_NEXT=0          # the next tick at which to look again (only used while waiting for the home screen to go away)
CW_HOME_DB=/data/data/com.amazon.tv.launcher/databases/mbcache.db   # Amazon's cache; only its dates are looked at
CW_STAMP=""        # its dates and sizes after our last run
CW_LAST=""         # how our last run ended: ok, waiting or error
CW_LAST_RUN=0      # the tick of our last run
CW_WATCH=0         # 1: the retries for a missing row have run out; look at Amazon's files once a minute
CW_ART_AT=0        # the tick at which a picture waiting for a retry is due (0: none)
CW_HELD=0          # the tick at which a due run was first held back by the home screen (0: not held)
CW_TRIES=0         # runs in a row that found the row missing or failed
CW_JOURNAL_SAID=0  # 1: the "journal files missing" hold has been logged (once per stretch)
CW_TIMEOUT_OK=""   # "": not probed yet; 1: this busybox has a usable timeout; 0: it has not
CW_LIMIT=180       # seconds a helper run may take before it is killed
CW_HIST_MARK=$UPD/vs_history.mark   # (app's folder, see PREFS_MARK) empty; its date is "the last look at the history files"
CW_FP=""           # fingerprint of the history at the last look (which episode each title is on)
CW_FP_NEW=""       # a different fingerprint seen, waiting for its turn (title runs come at most once a minute)
CW_POS_MOVED=0     # 1: only a position moved since the last run
CW_LAST_TITLE=-60  # the tick of the last "title" run

# Marks the row as due. The reason decides how soon to look at the home screen again.
# Reasons: boot, sleep, wake, remove, switch, minute, title, refresh, art, stamp.
cw_due() {
    [ "$1" = stamp ] || CW_WATCH=0   # anything but a change of Amazon's files starts the count for a missing row afresh
    CW_DUE=1
    CW_REASON=$1
    CW_NEXT=0
    CW_TRIES=0
    CW_HELD=0
}

# Reads the request the app left ("cw_request": the reason word, first line) and clears it.
cw_take_request() {
    _cw_r=$(head -n 1 "$UPD/cw_request" 2>/dev/null | tr -d '\r' | tr -cd 'a-z')
    rm -f "$UPD/cw_request"
    cw_due "${_cw_r:-switch}"
    # The screen just came on: Amazon may have replaced the saved row while the stick slept. Give the
    # stick 45 seconds to settle before looking (it is busy closing apps and starting others then).
    [ "$_cw_r" = wake ] && CW_NEXT=$((CW_TICK + 45))
}

# The covered apps' history files (SmartTube's and WuPlay's join the two lists below, one line each).
# Has one of them been written since the marker was touched? (the shell's own "-nt": no new program)
cw_history_changed() {
    for _cw_f in "$CW_STREMIO" "$CW_NUVIO" "$CW_WUPLAY" "$CW_TIVI" "$CW_TIVI-wal" "$CW_STDIR"/*_state_updater_data; do
        [ -f "$_cw_f" ] || continue
        # busybox's "-nt" is false when the marker does not exist yet, so a missing marker means "never looked"
        if [ ! -e "$CW_HIST_MARK" ] || [ "$_cw_f" -nt "$CW_HIST_MARK" ]; then return 0; fi
    done
    return 1
}

# A cheap fingerprint of which episode each title is on (not how far in): the ids and episode ids
# in the history, sorted (Stremio re-orders the list on every save, newest first, so the order must not
# count; found on the stick: otherwise every save looked like a new title), then run through cksum. Stremio's file has its quotes written as &quot; and is read by
# splitting it at every "&" and keeping the two pieces after each id: the same result as a pattern
# search, about six times cheaper on the stick (40 ms instead of 250 ms on a 370 kB file), and
# the cost is paid on every save while something plays. Magisk's own tools, when present (the
# system's tr is much slower).
# Nuvio's, WuPlay's and SmartTube's files and TiviMate's database are folded in by their size only (not their dates): Nuvio
# rewrites its file every few seconds while something plays, and TiviMate's news lands in its -wal
# file, so a date would look like a new title each time. A new title or episode makes Nuvio's file
# grow; a TiviMate channel change leaves the sizes alone and counts as "position moved" (a minute
# run, at most every 5 minutes; the main trigger is the screen going off anyway). One stat, and
# only when cw_history_changed has said a file was saved.
cw_fingerprint() {
    _cw_b=""
    [ -x "$BB" ] && _cw_b=$BB
    # The files go into the shell's own argument list, not a string, so a name with a space or a * stays whole.
    set --
    for _cw_f in "$CW_NUVIO" "$CW_WUPLAY" "$CW_TIVI" "$CW_STDIR"/*_state_updater_data; do
        [ -f "$_cw_f" ] && set -- "$@" "$_cw_f"
    done
    {
        if [ -f "$CW_STREMIO" ]; then
            $_cw_b tr '&' '\n' < "$CW_STREMIO" 2>/dev/null | $_cw_b grep -F -A2 -e 'quot;video_id' -e 'quot;_id' | $_cw_b sort
        else
            echo none
        fi
        [ $# -gt 0 ] && stat -c '%n %s' "$@" 2>/dev/null
    } | cksum
}

# Every 15 seconds, in mode b only: did a covered app save its history since the last look?
#  - a different title or episode: the card should change soon (a "title" run, at most one a minute);
#  - only the position moved: "minutes left" is refreshed once 5 minutes have passed since the last
#    helper run (a "minute" run).
# The first look only records. A history file saved in the same second as a look is seen at its next save.
cw_history_check() {
    # (the settings kept by prefs_refresh, which runs just before cw_tick each second: no copy of the shell)
    [ "$PV_MODE" = a ] && return 0
    [ "$PV_MASTER" = 0 ] && return 0
    if cw_history_changed; then
        touch "$CW_HIST_MARK"   # before the file is read, so a save during the read is seen next time
        _cw_fp=$(cw_fingerprint)
        if [ -z "$CW_FP" ]; then
            CW_FP=$_cw_fp
        elif [ "$_cw_fp" = "$CW_FP" ]; then
            CW_FP_NEW=""
            CW_POS_MOVED=1
        else
            CW_FP_NEW=$_cw_fp
        fi
    fi
    if [ -n "$CW_FP_NEW" ] && [ $((CW_TICK - CW_LAST_TITLE)) -ge 60 ]; then
        CW_FP=$CW_FP_NEW; CW_FP_NEW=""; CW_POS_MOVED=0; CW_LAST_TITLE=$CW_TICK
        cw_due title
    elif [ "$CW_POS_MOVED" = 1 ] && [ $((CW_TICK - CW_LAST_RUN)) -ge 300 ]; then
        CW_POS_MOVED=0
        cw_due minute
    fi
}

# The screen state the app last wrote ("on", "off"; empty if the file is missing: the app is not up yet),
# left in CW_SCREEN.
cw_read_screen() {
    CW_SCREEN=""
    [ -f "$UPD/screen" ] && read -r CW_SCREEN < "$UPD/screen"
}

# Is the home screen on the screen right now? Only then is it NOT safe to change its row (Amazon's
# own refresh, and ours, are only noticed while it is in the background). The screen being off
# counts as the background: the home screen app is still the "resumed" one then, so the power state
# is looked at first.
cw_home_showing() {
    # The app writes "on" or "off" to a file whenever the screen changes. Only when that file is
    # missing (the app is not up yet) is the system asked.
    cw_read_screen
    case "$CW_SCREEN" in
        off) return 1 ;;
        on) ;;
        *)
            _cw_w=$(dumpsys power 2>/dev/null | grep -m1 'mWakefulness=')
            case "$_cw_w" in *Awake*) ;; *) return 1 ;; esac
            ;;
    esac
    _cw_top=$(dumpsys activity activities 2>/dev/null | grep -m1 'ResumedActivity')
    case "$_cw_top" in *com.amazon.tv.launcher*) return 0 ;; esac
    return 1
}

# Gives the helper's working folder the app's owner, and its files too (the helper runs as root).
cw_own() {
    _cw_uid=$(stat -c %u "$UPD" 2>/dev/null)
    # The folder belongs to the app, so root never follows a link in it (the folder itself, or a file).
    [ -L "$CWDIR" ] && rm -f "$CWDIR"
    [ -d "$CWDIR" ] || mkdir -p "$CWDIR"
    [ -n "$_cw_uid" ] && chown -h "$_cw_uid:$_cw_uid" "$CWDIR"
    chcon --reference="$UPD" "$CWDIR" 2>/dev/null
    chmod 700 "$CWDIR"
    for _cw_f in "$CWDIR"/*; do
        [ -L "$_cw_f" ] && continue
        [ -f "$_cw_f" ] && own "$_cw_f"
    done
}

# Runs the helper once if it is due and the home screen allows it.
cw_maybe_run() {
    [ "$CW_DUE" = 1 ] || return 0
    [ "$CW_TICK" -ge "$CW_NEXT" ] || return 0
    [ -f "$CW_DEX" ] || { CW_DUE=0; return 0; }
    if cw_home_showing; then
        # hold it until the home screen next goes to the background: look again every 10 seconds (2 for
        # a sleep or a removal, which come as the screen goes off), every 30 after two minutes of waiting
        [ "$CW_HELD" -gt 0 ] || CW_HELD=$CW_TICK
        case "$CW_REASON" in sleep|remove) _cw_gap=2 ;; *) _cw_gap=10 ;; esac
        [ $((CW_TICK - CW_HELD)) -ge 120 ] && _cw_gap=30
        CW_NEXT=$((CW_TICK + _cw_gap))
        return 0
    fi
    CW_HELD=0
    # Only when Amazon's home screen app is running and its two journal files exist. If they are
    # missing, opening the cache as root would create them itself (with the wrong owner and SELinux
    # label), and Amazon's own app then can't use them. Look again in 30 seconds; say so once.
    if [ -z "$(pidof com.amazon.tv.launcher 2>/dev/null)" ] || [ ! -e "$CW_HOME_DB-wal" ] || [ ! -e "$CW_HOME_DB-shm" ]; then
        [ "$CW_JOURNAL_SAID" = 1 ] || say "cw: held, the home screen app isn't running or its cache journal files are missing [$CW_REASON]"
        CW_JOURNAL_SAID=1
        CW_NEXT=$((CW_TICK + 30))
        return 0
    fi
    CW_JOURNAL_SAID=0
    cw_own
    # A time limit, so a slow network can't stall the loop that keeps the voice button working.
    # (Probed once: if this busybox has no usable "timeout", run without one and say so.)
    if [ -z "$CW_TIMEOUT_OK" ]; then
        if timeout -s KILL 5 true >/dev/null 2>&1; then CW_TIMEOUT_OK=1; else CW_TIMEOUT_OK=0; say "cw: no timeout command here, the helper runs without a time limit"; fi
    fi
    # At low priority (nice), so a run never takes the processor from something being watched.
    if [ "$CW_TIMEOUT_OK" = 1 ]; then
        _cw_all=$(CLASSPATH="$CW_DEX" nice -n 10 timeout -s KILL "$CW_LIMIT" app_process /system/bin com.metaljay.cw.Main run 2>&1)
    else
        _cw_all=$(CLASSPATH="$CW_DEX" nice -n 10 app_process /system/bin com.metaljay.cw.Main run 2>&1)
    fi
    _cw_rc=$?
    _cw_out=$(echo "$_cw_all" | tail -n 1)
    # Killed by the limit: 137 (KILL) or 124/143. Counts as a failure, so it is retried a few times only.
    case "$_cw_rc" in 124|137|143) _cw_out="cw: state=error reason=timed out after $CW_LIMIT s" ;; esac
    cw_own
    say "$_cw_out [$CW_REASON]"
    CW_LAST_RUN=$CW_TICK
    CW_STAMP=$(cw_cache_stamp)   # taken after the run, so our own write doesn't count as Amazon's change
    # A picture still waiting for a retry ("art=<seconds>"): look again then, but not within 2 minutes.
    _cw_a=""
    case "$_cw_out" in *" art="*) _cw_a=${_cw_out#* art=}; _cw_a=${_cw_a%% *} ;; esac
    case "$_cw_a" in ""|*[!0-9]*) CW_ART_AT=0 ;; *) [ "$_cw_a" -lt 120 ] && _cw_a=120; CW_ART_AT=$((CW_TICK + _cw_a)) ;; esac
    case "$_cw_out" in
        *"state=held"*)
            # The helper found the home screen in front just before writing (the downloads took a
            # while): nothing was written. Look again in 10 seconds; not a failure, so no retry count.
            CW_NEXT=$((CW_TICK + 10))
            ;;
        *"state=waiting"*|*"state=error"*)
            # The row was missing (Amazon is downloading it again, which can take a long while after it
            # dropped the row in the night) or something failed. Try again after 30 seconds (four times),
            # then 1, 2, 4, 8 and 16 minutes: nine retries in about half an hour. A failure ("error") is
            # retried only three times. After that, a "missing" row is only looked at again when Amazon's
            # cache files change (cw_watch_check); an error waits for the 30-minute check. The next
            # sleep, wake or other request starts the count afresh.
            case "$_cw_out" in *"state=waiting"*) CW_LAST=waiting ;; *) CW_LAST=error ;; esac
            CW_TRIES=$((CW_TRIES + 1))
            _cw_max=4
            if [ "$CW_LAST" = waiting ]; then
                _cw_max=10
                # Asleep (the app says the screen is off): one retry, then only watch Amazon's files.
                # Last night every one of these retries found the row still missing; it came back only
                # when Amazon's files changed.
                cw_read_screen
                [ "$CW_SCREEN" = off ] && _cw_max=2
            fi
            if [ "$CW_TRIES" -lt "$_cw_max" ] && [ "$CW_WATCH" = 0 ]; then
                case "$CW_TRIES" in
                    1|2|3|4) _cw_gap=30 ;; 5) _cw_gap=60 ;; 6) _cw_gap=120 ;; 7) _cw_gap=240 ;; 8) _cw_gap=480 ;; *) _cw_gap=960 ;;
                esac
                CW_NEXT=$((CW_TICK + _cw_gap))
            else
                CW_DUE=0; CW_TRIES=0
                [ "$CW_LAST" = waiting ] && CW_WATCH=1
            fi
            ;;
        *)
            CW_LAST=ok
            CW_WATCH=0
            CW_DUE=0
            CW_TRIES=0
            ;;
    esac
}

# Amazon's own cache files for the home screen: date and size of each, on one line. It changes
# whenever the home screen saves something, which is the only way our row can have been replaced.
cw_cache_stamp() {
    echo $(stat -c '%Y %s' "$CW_HOME_DB" "$CW_HOME_DB-wal" 2>/dev/null)
}

# Every 30 minutes: only worth a run if Amazon's cache files have changed since our last run or the
# last run failed. (It used to run every time. A picture waiting for a retry has its own timer,
# CW_ART_AT in cw_tick, so it does not need this.)
cw_refresh_check() {
    if [ "$(cw_cache_stamp)" != "$CW_STAMP" ] || [ "$CW_LAST" = error ]; then
        cw_due refresh
    fi
}

# Every minute, once the retries for a missing row have run out: run again only if Amazon's cache
# files have changed since (it is probably downloading the row), and not within 5 minutes of the last
# run (in case our own change is what makes Amazon write).
cw_watch_check() {
    [ "$CW_WATCH" = 1 ] || return 0
    [ $((CW_TICK - CW_LAST_RUN)) -ge 300 ] || return 0
    [ "$(cw_cache_stamp)" != "$CW_STAMP" ] && cw_due stamp
}

# Called once a second.
cw_tick() {
    CW_TICK=$((CW_TICK + 1))
    [ -f "$UPD/cw_request" ] && cw_take_request
    [ $((CW_TICK % 15)) -eq 0 ] && cw_history_check
    [ $((CW_TICK % 60)) -eq 0 ] && cw_watch_check
    [ $((CW_TICK % 1800)) -eq 0 ] && cw_refresh_check
    if [ "$CW_ART_AT" -gt 0 ] && [ "$CW_TICK" -ge "$CW_ART_AT" ]; then CW_ART_AT=0; cw_due art; fi
    cw_maybe_run
}

# ---------- start ----------

# Wait for the system to finish booting.
while [ "$(getprop sys.boot_completed)" != "1" ]; do
    sleep 3
done

# Wait until the package manager knows our app (give up after about two minutes).
tries=0
until pm path "$PKG" >/dev/null 2>&1; do
    tries=$((tries + 1))
    if [ "$tries" -gt 40 ]; then
        say "app not installed, leaving the voice button with Alexa"
        setprop debug.alm.enable false
        [ "$TRIAL_ON" = 1 ] && do_revert
        exit 0
    fi
    sleep 3
done

rm -f "$PREFS_MARK" "$CW_HIST_MARK"
# An old screen file may be stale (from before a restart): remove it so the app, starting now, writes
# a fresh one. If the app is already running (this script was restarted by hand) it has written its
# file and keeps it.
pidof "$PKG" >/dev/null 2>&1 || rm -f "$UPD/screen"
pm grant "$PKG" android.permission.RECORD_AUDIO
appops set "$PKG" SYSTEM_ALERT_WINDOW allow
install_tile
am start-foreground-service -n "$SERVICE" >/dev/null 2>&1
say "started"
sleep 3
cw_due boot

alive_run=0   # checks in a row that the app was running
dead=0        # checks that found it not running (trial only)
ticks=0       # checks since the trial began
while true; do
    prefs_refresh
    handle_request
    write_status
    sync_helper

    if pidof "$PKG" >/dev/null 2>&1; then
        # While the button is lent to Alexa it stays hers; check_alexa takes it back.
        [ "$ALEXA_LEFT" -eq 0 ] && setprop debug.alm.enable true
        alive_run=$((alive_run + 1))
    else
        # App is gone: Alexa gets the button back at once, then we try to bring the app back.
        setprop debug.alm.enable false
        say "app not running, button handed back to Alexa, restarting app"
        am start-foreground-service -n "$SERVICE" >/dev/null 2>&1
        alive_run=0
        dead=$((dead + 1))
    fi

    if [ "$TRIAL_ON" = 1 ]; then
        ticks=$((ticks + 1))
        if [ "$alive_run" -ge 12 ]; then
            # Running steadily for two minutes: the new version is good.
            rm -f "$TRIAL"
            TRIAL_ON=0
            say "new version runs well, trial over"
        elif [ "$dead" -ge 3 ] || [ "$ticks" -ge 36 ]; then
            do_revert
            TRIAL_ON=0
        fi
    fi
    # Ten one-second waits instead of one ten-second wait, so the hand-off, and the helper after a
    # by-name TiviMate search, are noticed within a second.
    wait_tick=0
    while [ "$wait_tick" -lt 10 ]; do
        sleep 1
        check_alexa
        prefs_refresh
        sync_helper
        cw_tick
        wait_tick=$((wait_tick + 1))
    done
done
