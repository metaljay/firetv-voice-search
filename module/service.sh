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
#    - Continue Watching: runs the root helper cw.dex once, beside this loop, and logs one line, when something can have
#      changed: the app asked (a file called "cw_request": the screen went off or on, a card was removed,
#      a setting changed), a covered app's history changed (every 15 seconds, mode b), Amazon's saved row
#      changed, or a picture is due to be retried. A run that can wait is put off for a few minutes at most
#      while swap is nearly full or an app has just been switched. It only runs while the home screen is not showing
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
# "beta=1" in module.prop: a beta build. It turns on the detailed keyboard log (kb.log) only; "Voice typing
# in keyboards" is Off until the user turns it On, in a beta as in a release. A release removes the line.
BETA=$(prop "$MODDIR/module.prop" beta)
[ "$BETA" = 1 ] || BETA=0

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

# The same removals as the app's Redactor (emails, GitHub tokens, IPv4 and IPv6 addresses, MAC addresses,
# account and user names), as a sed filter. The patterns can't look behind or ahead, so each address
# pattern takes the character before and after it and puts them back; every pattern runs twice so two
# addresses side by side are both caught.
redact_stream() {
    _rd_h='[0-9A-Fa-f]{1,4}'
    _rd_t="(${_rd_h}(:${_rd_h}){0,6})?"
    _rd_pre='(^|[^0-9A-Za-z:.])'
    _rd_post='($|[^0-9A-Za-z:])'
    _rd_z='(%[0-9A-Za-z]+)?'
    _rd_acct='(^|[^A-Za-z0-9_])(([Aa][Cc][Cc][Oo][Uu][Nn][Tt]|[Uu][Ss][Ee][Rr][Nn][Aa][Mm][Ee]|[Uu][Ss][Ee][Rr]_[Ii][Dd]|[Uu][Ss][Ee][Rr][Ii][Dd]|[Uu][Ss][Ee][Rr])[[:space:]]*[=:][[:space:]]*)[^[:space:],;]+'
    sed -E \
        -e 's/github_pat_[A-Za-z0-9_]{20,}|gh[pousr]_[A-Za-z0-9]{20,}/[token]/g' \
        -e 's/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/[email]/g' \
        -e 's/(^|[^0-9A-Fa-f:-])(([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2})($|[^0-9A-Fa-f:-])/\1[mac]\4/g' \
        -e 's/(^|[^0-9A-Fa-f:-])(([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2})($|[^0-9A-Fa-f:-])/\1[mac]\4/g' \
        -e "s/${_rd_pre}((${_rd_h}:){7}${_rd_h})${_rd_z}${_rd_post}/\\1[ip]\\5/g" \
        -e "s/${_rd_pre}((${_rd_h}:){7}${_rd_h})${_rd_z}${_rd_post}/\\1[ip]\\5/g" \
        -e "s/${_rd_pre}((${_rd_h}:){1,7}:${_rd_t})${_rd_z}${_rd_post}/\\1[ip]\\7/g" \
        -e "s/${_rd_pre}((${_rd_h}:){1,7}:${_rd_t})${_rd_z}${_rd_post}/\\1[ip]\\7/g" \
        -e "s/${_rd_pre}(::${_rd_t})${_rd_z}${_rd_post}/\\1[ip]\\6/g" \
        -e "s/${_rd_pre}(::${_rd_t})${_rd_z}${_rd_post}/\\1[ip]\\6/g" \
        -e 's/(^|[^0-9.])(([0-9]{1,3}\.){3}[0-9]{1,3})($|[^0-9])/\1[ip]\4/g' \
        -e 's/(^|[^0-9.])(([0-9]{1,3}\.){3}[0-9]{1,3})($|[^0-9])/\1[ip]\4/g' \
        -e "s/${_rd_acct}/\\1\\2[removed]/g"
}

# Amazon's own identifiers and sign-in values, for the saved log only (kept apart from redact_stream,
# which mirrors the app's Redactor exactly): account ids, tokens, and values after Bearer, Authorization,
# directedId, customerId and Cookie (the word after Bearer goes first, so "Authorization: Bearer x" loses x too).
redact_extra() {
    sed -E \
        -e 's/amzn1\.[A-Za-z0-9._-]+/[amazon-id]/g' \
        -e 's/Atz[a-z][|][^ ,;"]+/[token]/g' \
        -e 's/([Bb]earer[ ]+)[^ ,;"]+/\1[removed]/g' \
        -e 's/([Bb]earer|[Aa]uthorization|directedId|customerId|[Cc]ookie)([=:" ]+)[^ ,;"]+/\1\2[removed]/g'
}

SAVELOG_OUT=/sdcard/Download/voice-search-log.txt
SAVELOG_MAX=2097152   # about 2 MB; the newest lines are kept

# savelog: writes the logs, with the Redactor's removals, where the user can fetch them.
do_savelog() {
    mkdir -p "${SAVELOG_OUT%/*}" 2>/dev/null || { fail "couldn't make the Download folder"; return 1; }
    rm -f "$SAVELOG_OUT"   # always a fresh file, never written through a link left there
    set -- -e 's/^$//'
    for _sl_s in "$(getprop ro.serialno)" "$(getprop ro.boot.serialno)"; do
        case "$_sl_s" in ""|*[!A-Za-z0-9]*) continue ;; esac
        [ "${#_sl_s}" -ge 4 ] || continue
        # case ignored (the sed on the Mac has no I flag): each letter becomes [Aa]
        _sl_p=""; _sl_r=$_sl_s
        while [ -n "$_sl_r" ]; do
            _sl_c=${_sl_r%"${_sl_r#?}"}; _sl_r=${_sl_r#?}
            case "$_sl_c" in
                [A-Za-z]) _sl_u=$(echo "$_sl_c" | tr 'a-z' 'A-Z'); _sl_l=$(echo "$_sl_c" | tr 'A-Z' 'a-z'); _sl_p="$_sl_p[$_sl_u$_sl_l]" ;;
                *) _sl_p="$_sl_p$_sl_c" ;;
            esac
        done
        set -- "$@" -e "s/$_sl_p/[serial]/g"
    done
    _sl_body="$UPD/savelog.tmp"
    {
        for _sl_f in "$UPD/module.log" "$UPD/kb.log.1" "$UPD/kb.log"; do
            [ -f "$_sl_f" ] || continue
            echo "=== ${_sl_f##*/} ==="
            cat "$_sl_f"
        done
        # The app's own lines (every press, with whether a keyboard was showing): the tag VoiceService logs under.
        echo "=== VoiceSearch log ==="
        logcat -d -v time -s VoiceSearch:I 2>/dev/null | tail -n 200
    } | sed "$@" | redact_extra | redact_stream | tail -c "$SAVELOG_MAX" > "$_sl_body"
    if ! {
        echo "Voice Search log, version $RUN_VER (code $RUN_CODE), saved $(date '+%Y-%m-%d %H:%M:%S')"
        echo "Voice typing in keyboards: setting '${PV_KB:-not saved}', beta=$BETA"
        echo "Emails, tokens, IP and MAC addresses and user names are removed."
        echo
        cat "$_sl_body"
    } > "$SAVELOG_OUT"; then
        rm -f "$_sl_body"
        fail "couldn't write the log file"
        return 1
    fi
    rm -f "$_sl_body"
    chmod 644 "$SAVELOG_OUT"
    say "log saved to $SAVELOG_OUT"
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
        goback|restart|ack|remove|savelog)
            LAST_TOKEN=$rest
            case "$cmd" in
                remove) do_remove ;;
                goback) do_goback ;;
                restart) do_restart ;;
                ack) rm -f "$NOTICE" ;;
                savelog) do_savelog ;;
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
PV_ACTIVE=""; PV_MASTER=""; PV_MODE=""; PV_KB=""
PV_AGAIN=0   # 1: read once more next second (file dates are whole seconds, so a save in the same second as a read could be missed)

# pref KEY: a text setting the app saved (empty if not set), as last read by prefs_refresh.
pref() {
    case "$1" in
        active_target) echo "$PV_ACTIVE" ;;
        cw_master) echo "$PV_MASTER" ;;
        cw_mode) echo "$PV_MODE" ;;
        kb_voice) echo "$PV_KB" ;;
    esac
}

# Reads the four settings from the file, with one sed.
prefs_read() {
    _pv=$(sed -n \
        -e 's/.*<string name="active_target">\(.*\)<\/string>.*/active=\1/p' \
        -e 's/.*<string name="cw_master">\(.*\)<\/string>.*/master=\1/p' \
        -e 's/.*<string name="cw_mode">\(.*\)<\/string>.*/mode=\1/p' \
        -e 's/.*<string name="kb_voice">\(.*\)<\/string>.*/kb=\1/p' "$PREFS" 2>/dev/null)
    PV_ACTIVE=""; PV_MASTER=""; PV_MODE=""; PV_KB=""
    while IFS= read -r _pv_l; do
        case "$_pv_l" in
            active=*) PV_ACTIVE=${_pv_l#active=} ;;
            master=*) PV_MASTER=${_pv_l#master=} ;;
            mode=*) PV_MODE=${_pv_l#mode=} ;;
            kb=*) PV_KB=${_pv_l#kb=} ;;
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
        kb_log "Alexa hand-off start: button is Alexa's for ${ALEXA_WINDOW} s (keyboard hold: $KB_HELD)"
    elif [ "$ALEXA_LEFT" -gt 0 ]; then
        ALEXA_LEFT=$((ALEXA_LEFT - 1))
        if [ "$ALEXA_LEFT" -eq 0 ]; then
            if [ "$KB_HELD" = 1 ]; then
                # A keyboard is open: the button stays with Fire TV; kb_tick gives it back when the keyboard closes.
                say "Alexa hand-off over, the button stays with Fire TV while the keyboard is open"
                kb_log "Alexa hand-off end: keyboard still open, button stays with Fire TV"
            elif pidof "$PKG" >/dev/null 2>&1; then
                setprop debug.alm.enable true
                say "Alexa hand-off over: the voice button is ours again"
                kb_log "Alexa hand-off end: button is Voice Search's again"
            fi
        fi
    fi
}

# ---------- voice typing in keyboards ----------

# While an on-screen keyboard is showing, the voice button goes to Fire TV (so the keyboard's own voice
# typing works) instead of to Voice Search. While the setting is on, ONE background reader follows the
# Amazon keyboard's own lines in the system log ("Input method window is visible to user" / "hidden from
# user") and writes shown or hidden to a state file; kb_tick reads that file once a second with the shell's
# own "read" (no program is started). Only Amazon's keyboard (FireTVIME) is watched. dumpsys input_method
# is NOT polled (each call makes the keyboard and the focused app dump themselves, which cost the stick 3
# to 13 points of CPU); it is run once, on an open, to log the keyboard and the app.
KB_N=0            # calls so far
KB_HELD=0         # 1: a keyboard is showing and the button is held with Fire TV
KB_GRACE=2        # seconds the hold lasts after the keyboard seems to close (Fire TV's voice overlay can hide it briefly)
KB_GRACE_LEFT=0   # seconds of that grace still to go; 0 when not in grace
KB_PROC=/proc                              # where kb_tick looks for the keyboard's process
KB_RAW=/data/adb/stremio_voice_kb_raw       # shown or hidden, written by the reader (root's own folder: never a link the app could plant)
KB_LCPID=/data/adb/stremio_voice_kb_lc.pid  # the reader's logcat, so it can be stopped
KB_READER=""      # pid of the reader (the loop reading logcat); empty when none
KB_NEXT=0         # the earliest call at which the reader may be started again
KB_START_SAID=0   # 1: "can't start" has been logged
KB_STATE=""       # what was last written to the app's "kb_state" file: shown or hidden
KB_SHOWN=""; KB_IME=""; KB_UID=""; KB_PKG=""   # the last parse (kb_parse)
KBLOG="$UPD/kb.log"        # beta only; the app's folder, owned like module.log
KB_LOG_MAX=524288          # 512 KB, then it moves to kb.log.1
KB_DEAD_SAID=0             # 1: "app not running" has been logged for this stretch
KB_WAS=""                  # on or off: the setting as kb_tick last saw it (beta log only); empty before the first tick
KB_KPID=""; KB_LASTPID=""  # the keyboard's pid now, and at the last open (beta log only)

# Is "Voice typing in keyboards" on? Only a saved 1 (nothing saved: off, in a beta too).
kb_enabled() {
    [ "$PV_KB" = 1 ]
}

# Moves kb.log to kb.log.1 when it has passed 512 KB.
kb_rotate() {
    _kb_sz=$(wc -c < "$KBLOG" 2>/dev/null)
    _kb_sz=${_kb_sz##* }
    if [ "${_kb_sz:-0}" -gt "$KB_LOG_MAX" ]; then
        mv -f "$KBLOG" "$KBLOG.1" && own "$KBLOG.1"
        : > "$KBLOG"; own "$KBLOG"
    fi
}

# One line in kb.log (beta only).
kb_log() {
    [ "$BETA" = 1 ] || return 0
    [ -d "$UPD" ] || return 0
    [ -f "$KBLOG" ] || { : > "$KBLOG"; own "$KBLOG"; }
    echo "$(date '+%m-%d %H:%M:%S') $1" >> "$KBLOG"
    kb_rotate
}

# The keyboard's pid (Amazon's, first one if several) into KB_KPID; empty when it isn't running.
kb_kbpid() {
    KB_KPID=$(pidof com.amazon.tv.ime 2>/dev/null)
    KB_KPID=${KB_KPID%% *}
}

# The voice state, a few lines in kb.log (beta only): what decides whether the keyboard's voice button
# shows. $1 says why it was written. "ime list" is slow, so this runs on a change or at boot only.
kb_voice_state() {
    [ "$BETA" = 1 ] || return 0
    read -r _kv_up _kv_rest 2>/dev/null < /proc/uptime
    kb_log "voice state ($1): uptime ${_kv_up%%.*} s, debug.alm.enable=$(getprop debug.alm.enable) locale=$(getprop persist.sys.locale)"
    kb_log "voice state: voice_interaction_service=$(settings get secure voice_interaction_service 2>/dev/null) voice_recognition_service=$(settings get secure voice_recognition_service 2>/dev/null) assistant=$(settings get secure assistant 2>/dev/null)"
    kb_log "voice state: default_input_method=$(settings get secure default_input_method 2>/dev/null) enabled_input_methods=$(settings get secure enabled_input_methods 2>/dev/null)"
    kb_log "voice state: ime list: $(ime list -s 2>/dev/null | tr '\n' ' ')"
    kb_kbpid
    if [ -n "$KB_KPID" ]; then
        # The system's own ps (Magisk's busybox ps has no -p); its last line, as it may print an empty header.
        _kv_ps=/system/bin/ps; [ -x "$_kv_ps" ] || _kv_ps=ps
        kb_log "voice state: keyboard pid $KB_KPID, running $("$_kv_ps" -o ETIME= -p "$KB_KPID" 2>/dev/null | tail -n 1 | tr -d ' ')"
    else
        kb_log "voice state: keyboard not running"
    fi
}

# The setting was turned On or Off (beta only): say so, then the voice state and the filtered system log.
kb_setting_changed() {
    [ "$BETA" = 1 ] || return 0
    read -r _kc_up _kc_rest 2>/dev/null < /proc/uptime
    kb_log "setting $1: uptime ${_kc_up%%.*} s"
    kb_voice_state "setting $1"
    kb_snapshot
}

# Once at start (beta only; run in the background, "ime list" is slow).
kb_start_log() {
    [ "$BETA" = 1 ] || return 0
    kb_log "start: Voice Search $RUN_VER (code $RUN_CODE) beta"
    kb_log "start: model=$(getprop ro.product.model) fireos=$(getprop ro.build.version.name) display=$(getprop ro.build.display.id) android=$(getprop ro.build.version.release) locale=$(getprop persist.sys.locale)"
    kb_log "start: ime list: $(ime list -s 2>/dev/null | tr '\n' ' ')"
    kb_log "start: current ime: $(settings get secure default_input_method 2>/dev/null)"
    kb_log "start: only Amazon's keyboard (IME-FireTVIME log lines) is watched; other keyboards never hold the button"
    if kb_enabled; then kb_log "boot: Voice typing in keyboards is on"; else kb_log "boot: Voice typing in keyboards is off"; fi
    kb_voice_state boot
}

# The filtered system log, after a keyboard that held the button has closed (beta only).
kb_snapshot() {
    [ "$BETA" = 1 ] || return 0
    [ -f "$KBLOG" ] || return 0
    {
        echo "--- logcat snapshot (filtered) ---"
        logcat -d -v time -t 400 2>/dev/null | grep -iE 'alexa|[^a-z]alm[^a-z]|voice|speech|vui|inputmethod|FireTVIME|keyboard|search' | tail -n 150
        echo "--- end of snapshot ---"
    } >> "$KBLOG"
    kb_rotate
}

# Reads the text of "dumpsys input_method". Sets KB_SHOWN (true, false or empty if not found),
# KB_IME (the keyboard's id) and KB_UID (the app's uid, from mCurClient; empty when none). The fields
# are in the middle of lines, so each is looked for as a token:
#   mCurMethodId=com.amazon.tv.ime/.FireTVIME
#   mCurClient=ClientState{8fc124d uid=10255 pid=3079 displayId=0} mCurSeq=15
#   mShowRequested=true ... mInputShown=true
kb_parse() {
    KB_SHOWN=""; KB_IME=""; KB_UID=""
    while IFS= read -r _kb_l; do
        case "$_kb_l" in
            *mInputShown=true*) [ -z "$KB_SHOWN" ] && KB_SHOWN=true ;;
            *mInputShown=false*) [ -z "$KB_SHOWN" ] && KB_SHOWN=false ;;
        esac
        case "$_kb_l" in
            *mCurMethodId=*)
                if [ -z "$KB_IME" ]; then _kb_x=${_kb_l#*mCurMethodId=}; KB_IME=${_kb_x%% *}; fi ;;
        esac
        case "$_kb_l" in
            *mCurClient=ClientState*" uid="*)
                if [ -z "$KB_UID" ]; then _kb_x=${_kb_l#*mCurClient=ClientState*" uid="}; KB_UID=${_kb_x%%[!0-9]*}; fi ;;
        esac
    done <<EOF
$1
EOF
}

# The package for a uid, from "package:com.stremio.one uid:10255" lines. Only on an open
# transition (the call is slow), never every tick. Empty if not found.
kb_pkg_of() {
    case "$1" in ""|*[!0-9]*) KB_PKG=""; return 0 ;; esac
    KB_PKG=$(cmd package list packages -U 2>/dev/null | grep -E "uid:$1( |\$)" | head -n 1)
    KB_PKG=${KB_PKG#package:}
    KB_PKG=${KB_PKG%% *}
}

# Who has the voice button right now, in words (for kb.log).
kb_who() {
    if [ "$KB_HELD" = 1 ]; then
        _kb_w="Fire TV (keyboard open)"
        [ "$ALEXA_LEFT" -gt 0 ] && _kb_w="$_kb_w, Alexa lent for ${ALEXA_LEFT} s more"
    elif [ "$ALEXA_LEFT" -gt 0 ]; then
        _kb_w="Alexa (hand-off, ${ALEXA_LEFT} s left)"
    elif pidof "$PKG" >/dev/null 2>&1; then
        _kb_w="Voice Search"
    else
        _kb_w="Fire OS (app not running)"
    fi
    echo "$_kb_w"
}

# The voice button goes back to us, as the Alexa hand-off does: only if the app is alive and Alexa
# does not have it.
kb_give_back() {
    [ "$ALEXA_LEFT" -eq 0 ] || return 0
    pidof "$PKG" >/dev/null 2>&1 || return 0
    setprop debug.alm.enable true
}

# Tells the app (a file it can read, "kb_state": shown or hidden) when the state changes.
kb_set_state() {
    [ "$KB_STATE" = "$1" ] && return 0
    KB_STATE=$1
    [ -d "$UPD" ] || return 0
    echo "$1" > "$UPD/kb_state.tmp" && own "$UPD/kb_state.tmp" && mv -f "$UPD/kb_state.tmp" "$UPD/kb_state"
}

# The switch went off, or the screen went off: let go of the button if a keyboard held it.
kb_drop() {
    KB_GRACE_LEFT=0
    if [ "$KB_HELD" = 1 ]; then
        KB_HELD=0
        kb_give_back
        kb_log "hold released ($1); button: $(kb_who)"
    fi
    [ "$KB_STATE" = shown ] && kb_set_state hidden
    return 0
}

# With the setting off there is no kb_state file at all (the app reads a missing file as "unknown").
kb_forget_state() {
    [ -n "$KB_STATE" ] || return 0
    KB_STATE=""
    rm -f "$UPD/kb_state"
}

# The hold ends: the keyboard has been closed for the whole grace.
kb_release_close() {
    KB_HELD=0; KB_GRACE_LEFT=0
    kb_give_back
    kb_set_state hidden
    kb_log "keyboard closed for ${KB_GRACE} s, hold over; button: $(kb_who)"
    kb_snapshot
}

# Is this process our reader's logcat? (Only checked where /proc can tell, so a stale pid number that something else
# has since taken is never killed.)
kb_is_logcat() {
    [ -r "/proc/$1/cmdline" ] || return 0
    grep -q 'IME-FireTVIME' "/proc/$1/cmdline" 2>/dev/null   # our reader's own logcat, never any other
}

# What the reader does with each line the Amazon keyboard logs. The window lines make the state; the
# voice, speech, mic, recognition and start lines go to kb.log (beta), because they say why voice typing is or isn't there.
kb_reader_loop() {
    while IFS= read -r _kr_l; do
        case "$_kr_l" in
            *"Input method window is visible to user"*)
                # The keyboard's pid comes too ("I/IME-FireTVIME( 1792): ..."), so a hold can end if that
                # process dies without ever saying "hidden".
                _kr_p=${_kr_l#*IME-FireTVIME(}; _kr_p=${_kr_p%%)*}; _kr_p=${_kr_p##* }
                case "$_kr_p" in ""|*[!0-9]*) echo shown > "$KB_RAW" ;; *) echo "shown $_kr_p" > "$KB_RAW" ;; esac ;;
            *"Input method window is hidden from user"*) echo hidden > "$KB_RAW" ;;
            *[Vv]oice*|*[Ss]peech*|*[Mm]ic*|*[Rr]ecogn*|*onStartInput*) kb_log "keyboard says: ${_kr_l#*: }" ;;
        esac
    done
}

# Starts the reader: logcat from now on (-T 1), the keyboard's tag only. Never clears the system log.
kb_reader_start() {
    command -v logcat >/dev/null 2>&1 || return 1
    rm -f "$KB_RAW" "$KB_LCPID"
    { logcat -v time -s IME-FireTVIME:I -T 1 2>/dev/null & echo $! > "$KB_LCPID"; wait; } | kb_reader_loop &
    KB_READER=$!
    return 0
}

# Stops the reader and forgets what it wrote.
kb_reader_stop() {
    _ks_p=""
    [ -f "$KB_LCPID" ] && read -r _ks_p < "$KB_LCPID"
    case "$_ks_p" in
        ""|*[!0-9]*) ;;
        *) kb_is_logcat "$_ks_p" && kill "$_ks_p" 2>/dev/null ;;
    esac
    [ -n "$KB_READER" ] && kill "$KB_READER" 2>/dev/null
    KB_READER=""
    rm -f "$KB_LCPID" "$KB_RAW"
}

# Called once a second. A close is only believed after KB_GRACE seconds, counted in these calls (not
# the clock): Fire TV's own voice overlay can hide the keyboard for a moment while it is dictating.
kb_tick() {
    if [ "$BETA" = 1 ]; then
        if kb_enabled; then _kb_now=on; else _kb_now=off; fi
        if [ "$_kb_now" != "$KB_WAS" ]; then
            [ -n "$KB_WAS" ] && kb_setting_changed "$_kb_now"
            KB_WAS=$_kb_now
        fi
    fi
    if ! kb_enabled; then
        if [ -n "$KB_READER" ] || [ -e "$KB_RAW" ]; then kb_reader_stop; fi
        kb_drop "setting off"; kb_forget_state
        return 0
    fi
    KB_N=$((KB_N + 1))
    # The reader has died (kill -0 is the shell's own): let go of the button, try again in 10 seconds.
    if [ -n "$KB_READER" ] && ! kill -0 "$KB_READER" 2>/dev/null; then
        kb_reader_stop   # its logcat too, if that is still going; what it last wrote is no longer news
        KB_NEXT=$((KB_N + 10))
        say "keyboard watcher stopped"
        kb_log "keyboard watcher stopped"
        kb_drop "keyboard watcher stopped"
    fi
    if [ -z "$KB_READER" ] && [ "$KB_N" -ge "$KB_NEXT" ]; then
        if kb_reader_start; then
            kb_log "keyboard watcher started"
        else
            KB_NEXT=$((KB_N + 30))
            if [ "$KB_START_SAID" = 0 ]; then KB_START_SAID=1; say "keyboard watcher couldn't start"; kb_log "keyboard watcher couldn't start (no logcat); the keyboard won't hold the button"; fi
        fi
    fi
    cw_read_screen
    if [ "$CW_SCREEN" = off ]; then kb_drop "screen off"; return 0; fi
    _kb_raw=""; _kb_pid=""
    [ -f "$KB_RAW" ] && read -r _kb_raw _kb_pid < "$KB_RAW"
    # The keyboard said "shown" but its process has since gone (killed, crashed): that is a close.
    if [ "$_kb_raw" = shown ] && [ -n "$_kb_pid" ] && [ -d "$KB_PROC/self" ] && [ ! -d "$KB_PROC/$_kb_pid" ]; then
        _kb_raw=hidden
        echo hidden > "$KB_RAW"
        kb_log "keyboard process $_kb_pid has gone without saying hidden: taken as a close"
    fi
    case "$_kb_raw" in
        shown)
            if [ "$KB_GRACE_LEFT" -gt 0 ]; then
                KB_GRACE_LEFT=0
                kb_log "keyboard back within the grace: the hold carries on"
            fi
            if [ "$KB_HELD" != 1 ]; then
                KB_HELD=1
                setprop debug.alm.enable false
                kb_set_state shown
                if [ "$BETA" = 1 ]; then
                    # The one dumpsys, on an open only: which keyboard, and which app (by uid).
                    kb_parse "$(dumpsys input_method 2>/dev/null)"
                    kb_pkg_of "$KB_UID"
                    kb_kbpid
                    kb_log "keyboard open: ime=${KB_IME:-?} app=${KB_PKG:-?} (uid ${KB_UID:-?}); debug.alm.enable=$(getprop debug.alm.enable) keyboard pid=${KB_KPID:-?}; button: $(kb_who)"
                    if [ -n "$KB_LASTPID" ] && [ "$KB_LASTPID" != "$KB_KPID" ]; then
                        kb_log "keyboard restarted: pid $KB_LASTPID -> ${KB_KPID:-?} since the last open"
                    fi
                    KB_LASTPID=$KB_KPID
                fi
            fi
            return 0
            ;;
        hidden)
            if [ "$KB_HELD" != 1 ]; then kb_set_state hidden; return 0; fi
            if [ "$KB_GRACE_LEFT" -eq 0 ]; then
                KB_GRACE_LEFT=$KB_GRACE
                kb_log "keyboard closed (grace ${KB_GRACE} s): ime=${KB_IME:-?}; button: $(kb_who)"
                return 0
            fi
            ;;
    esac
    if [ "$KB_GRACE_LEFT" -gt 0 ]; then
        KB_GRACE_LEFT=$((KB_GRACE_LEFT - 1))
        [ "$KB_GRACE_LEFT" -eq 0 ] && kb_release_close
    fi
    return 0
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

# ---------- memory log ----------

# A private log of what closes the apps on the stick and what set it off. Off unless the file ML_FLAG
# exists (only root can make it); with no such file nothing here writes anything or starts a program.
# It is root's own file: it is not part of the saved log or the Help report, and it is never uploaded.
# Lines: boot (logging started), run (one Continue Watching helper run), after (about 5 and 15 seconds
# after it), tick (every 5 minutes while the screen is on), ev (a line from the system log about an app
# starting, closing or crashing), top (the processes holding most memory) and front (which app came to
# the front). The system-log lines come from Continue Watching's event reader, which is kept going while
# this log is on, with Continue Watching off too (cw_events_tick).
ML_FLAG=/data/adb/stremio_voice_memlog     # exists: logging is on
ML_LOG=/data/adb/stremio_voice_mem.log     # mode 600; moved to .1 when it passes ML_MAX (the main loop only)
ML_MAX=5242880                             # 5 MB
ML_TAGLIST="lowmemorykiller:I killinfo:I am_kill:I am_proc_died:I am_crash:I am_anr:I am_proc_start:I am_mem_factor:I wm_set_resumed_activity:I"
ML_MEMINFO=/proc/meminfo; ML_VMSTAT=/proc/vmstat; ML_PSI=/proc/pressure/memory; ML_UPTIME=/proc/uptime; ML_PROC=/proc
ML_ON=0            # 1: logging is on (ml_tick)
ML_TAGS=""         # the extra tags for the event reader's logcat; empty when off
ML_S=""            # the last sample (ml_sample)
ML_UP=""           # the last uptime read, whole seconds (ml_up)
ML_UP0=""; ML_S0=""; ML_UP1=""; ML_S1=""   # before and straight after a helper run
ML_A5=0; ML_A15=0  # the ticks at which the two "after" lines are due (0: none)
ML_TOP_LAST=-60    # uptime of the event reader's last "top" (at most one a minute)
ML_NICE=""         # set to run "top" at low priority

# One line in the log.
ml_line() {
    [ "$ML_ON" = 1 ] || return 0
    [ -f "$ML_LOG" ] || { : >> "$ML_LOG"; chmod 600 "$ML_LOG"; }
    printf '%s\n' "$1" >> "$ML_LOG"
}

ml_up() {
    [ "$ML_ON" = 1 ] || return 0
    ML_UP=""
    [ -r "$ML_UPTIME" ] || return 0
    read -r _ml_up _ml_rest < "$ML_UPTIME"
    ML_UP=${_ml_up%%.*}
}

# ML_S: memory available and swap free (kB), major page faults and pages swapped in (counts since
# boot), and the time in microseconds that some, or all, programs have waited for memory. Only the
# shell's "read" is used; a missing file leaves its values empty.
ml_sample() {
    [ "$ML_ON" = 1 ] || return 0
    _ml_ma=""; _ml_sf=""; _ml_maj=""; _ml_si=""; _ml_ps=""; _ml_pf=""
    if [ -r "$ML_MEMINFO" ]; then
        while read -r _ml_k _ml_v _ml_rest; do
            case "$_ml_k" in MemAvailable:) _ml_ma=$_ml_v ;; SwapFree:) _ml_sf=$_ml_v ;; esac
            [ -n "$_ml_ma" ] && [ -n "$_ml_sf" ] && break
        done < "$ML_MEMINFO"
    fi
    if [ -r "$ML_VMSTAT" ]; then
        while read -r _ml_k _ml_v _ml_rest; do
            case "$_ml_k" in pgmajfault) _ml_maj=$_ml_v ;; pswpin) _ml_si=$_ml_v ;; esac
            [ -n "$_ml_maj" ] && [ -n "$_ml_si" ] && break
        done < "$ML_VMSTAT"
    fi
    if [ -r "$ML_PSI" ]; then
        while read -r _ml_k _ml_rest; do
            case "$_ml_k" in some) _ml_ps=${_ml_rest##*total=} ;; full) _ml_pf=${_ml_rest##*total=} ;; esac
            [ -n "$_ml_ps" ] && [ -n "$_ml_pf" ] && break
        done < "$ML_PSI"
    fi
    ML_S="ma=$_ml_ma sf=$_ml_sf maj=$_ml_maj si=$_ml_si ps=$_ml_ps pf=$_ml_pf"
}

# The 12 processes holding most memory (their own memory plus what is swapped out), biggest first, as
# name:pid:anonKB:swapKB. Kernel threads (no RssAnon) are left out. The status files go through "cat",
# which carries on when a process has gone meanwhile (awk would stop). The full name comes from cmdline
# (status cuts it to 15 characters), for those 12 only.
ml_top() {
    [ "$ML_ON" = 1 ] || return 0
    ml_up
    _ml_line="top up=$ML_UP"
    _ml_list=$(cat "$ML_PROC"/[0-9]*/status 2>/dev/null | $ML_NICE awk '
        function done_one() { if (anon != "") print anon + swap, pid, anon, swap + 0, name; anon = ""; swap = 0 }
        /^Name:/ { done_one(); name = $0; sub(/^Name:[ \t]*/, "", name) }
        /^Pid:/ { pid = $2 }
        /^RssAnon:/ { anon = $2 }
        /^VmSwap:/ { swap = $2 }
        END { done_one() }' | sort -rn | head -n 12)
    while read -r _ml_t _ml_p _ml_a _ml_w _ml_n; do
        [ -n "$_ml_p" ] || continue
        _ml_c=$(tr '\000' '\n' 2>/dev/null < "$ML_PROC/$_ml_p/cmdline" | head -n 1)
        _ml_line="$_ml_line ${_ml_c:-$_ml_n}:$_ml_p:$_ml_a:$_ml_w"
    done <<EOF
$_ml_list
EOF
    ml_line "$_ml_line"
}

# What the event reader does with a line, by its tag ("-v time" pads a short tag with spaces).
ml_event() {
    [ "$ML_ON" = 1 ] || return 0
    _ml_tag=${1#*/}; _ml_tag=${_ml_tag%%\(*}; _ml_tag=${_ml_tag%% *}
    case "$_ml_tag" in
        lowmemorykiller)
            ml_line "ev $1"
            case "$1" in
                *"Kill "*)
                    ml_up
                    if [ $((${ML_UP:-0} - ML_TOP_LAST)) -ge 60 ]; then ML_TOP_LAST=${ML_UP:-0}; ml_top; fi ;;
            esac ;;
        killinfo|am_kill|am_proc_died|am_crash|am_anr|am_proc_start|am_mem_factor) ml_line "ev $1" ;;
        wm_set_resumed_activity) ml_sample; ml_line "front $1 $ML_S" ;;
    esac
}

ml_before() {
    [ "$ML_ON" = 1 ] || return 0
    ml_up; ML_UP0=$ML_UP
    ml_sample; ML_S0=$ML_S
}

ml_end() {
    [ "$ML_ON" = 1 ] || return 0
    ml_up; ML_UP1=$ML_UP
    ml_sample; ML_S1=$ML_S
}

# ml_run ANSWER [REASON TRY]: the line for one helper run, and the two "after" lines to come.
ml_run() {
    [ "$ML_ON" = 1 ] || return 0
    ml_line "run $(date '+%m-%d %H:%M:%S') up=$ML_UP0..$ML_UP1 reason=${2:-$CW_REASON} try=${3:-$CW_TRIES} | before $ML_S0 | end $ML_S1 | $1"
    ML_A5=$((CW_TICK + 5)); ML_A15=$((CW_TICK + 15))
}

# ml_after SECONDS
ml_after() {
    [ "$ML_ON" = 1 ] || return 0
    ml_up; ml_sample
    ml_line "after +$1 up=$ML_UP $ML_S"
}

# The 5-minute line, with the Wi-Fi frequency, and "top" in the background so the loop is not held up.
ml_periodic() {
    [ "$ML_ON" = 1 ] || return 0
    ml_up; ml_sample
    _ml_iw=$(iw dev wlan0 link 2>/dev/null)
    _ml_f=""
    case "$_ml_iw" in *"freq: "*) _ml_f=${_ml_iw#*freq: }; _ml_f=${_ml_f%%[!0-9]*} ;; esac
    ml_line "tick $(date '+%m-%d %H:%M:%S') up=$ML_UP $ML_S wifi=$_ml_f"
    ( ML_NICE="nice -n 10"; ml_top ) &
}

ml_rotate() {
    [ "$ML_ON" = 1 ] || return 0
    _ml_sz=$(wc -c 2>/dev/null < "$ML_LOG")
    _ml_sz=${_ml_sz##* }
    if [ "${_ml_sz:-0}" -gt "$ML_MAX" ]; then
        mv -f "$ML_LOG" "$ML_LOG.1"
        : >> "$ML_LOG"; chmod 600 "$ML_LOG"
    fi
}

# Once a second, from cw_tick: notices the switch file appearing or going (the event reader is then
# stopped, and cw_events_tick starts it again with the right tags), and writes what is due.
ml_tick() {
    if [ -e "$ML_FLAG" ]; then _ml_now=1; else _ml_now=0; fi
    if [ "$_ml_now" != "$ML_ON" ]; then
        ML_ON=$_ml_now
        ML_TAGS=""; ML_A5=0; ML_A15=0
        if [ "$ML_ON" = 1 ]; then
            ML_TAGS=$ML_TAGLIST
            ml_up
            ml_line "boot $(date '+%m-%d %H:%M:%S') up=$ML_UP version=$RUN_VER"
        fi
        cw_reader_stop
    fi
    [ "$ML_ON" = 1 ] || return 0
    if [ "$ML_A5" -gt 0 ] && [ "$CW_TICK" -ge "$ML_A5" ]; then ML_A5=0; ml_after 5; fi
    if [ "$ML_A15" -gt 0 ] && [ "$CW_TICK" -ge "$ML_A15" ]; then ML_A15=0; ml_after 15; fi
    if [ $((CW_TICK % 300)) -eq 0 ]; then
        cw_read_screen
        [ "$CW_SCREEN" = on ] && ml_periodic
    fi
    [ $((CW_TICK % 60)) -eq 0 ] && ml_rotate
    return 0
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
CW_WATCH=0         # 1: the row is missing; look at Amazon's files once a minute
CW_MISS=0          # runs that found the row missing since the last good one (spaces the watch's runs out)
CW_ART_AT=0        # the tick at which a picture waiting for a retry is due (0: none)
CW_HELD=0          # the tick at which a due run was first held back by the home screen (0: not held)
CW_TRIES=0         # runs in a row that failed
CW_QUIET=0         # seconds a due run has been held for low swap or an app switch (at most CW_QUIET_MAX)
CW_QUIET_AT=""     # the tick of the last look that held it for that ("" when the last look didn't)
CW_QUIET_MAX=180   # after this long it runs anyway
CW_SWITCH_AT=-15   # the tick of the last app switch
CW_MEMINFO=/proc/meminfo
CW_RUNNING=0       # 1: a helper run is going on beside the loop (cw_maybe_run starts it, cw_finish ends it)
CW_RUN_BG=""       # pid of the shell waiting for it
CW_RUN_REASON=""   # why it was started, and the try number it had
CW_RUN_TRIES=0
CW_SAVED_IN_RUN=0  # 1: a covered app saved its history while the helper was going
CW_RUN_BASE=/data/adb/stremio_voice_cw_run        # the helper's answer (root's own folder), one name per run of this script
CW_RUN_OUT=$CW_RUN_BASE.$$
CW_RUN_PID=/data/adb/stremio_voice_cw_helper.pid  # the helper's pid: never two at once, even across a restart of this script
CW_PROC=/proc
CW_JOURNAL_SAID=0  # 1: the "journal files missing" hold has been logged (once per stretch)
CW_TIMEOUT_OK=""   # "": not probed yet; 1: this busybox has a usable timeout; 0: it has not
CW_LIMIT=180       # seconds a helper run may take before it is killed
CW_HIST_MARK=$UPD/vs_history.mark   # (app's folder, see PREFS_MARK) empty; its date is "the last look at the history files"
CW_FP=""           # fingerprint of the history at the last look (which episode each title is on)
CW_FP_NEW=""       # a different fingerprint seen, waiting for its turn (title runs come at most once a minute)
CW_POS_MOVED=0     # 1: only a position moved since the last run
CW_LAST_TITLE=-60  # the tick of the last "title" run
CW_LAST_WIPE=-60   # the tick of the last "wipe" run (at most one a minute)
CW_EV_WIPE=/data/adb/stremio_voice_cw_wipe       # exists: Amazon threw our row away (written by the event reader; root's own folder, like the keyboard's)
CW_EV_LEFT=/data/adb/stremio_voice_cw_left       # exists: the home screen went behind another app
CW_EV_SWITCH=/data/adb/stremio_voice_cw_switch   # exists: some app went behind another (a moment to leave the stick alone)
CW_EV_LCPID=/data/adb/stremio_voice_cw_lc.pid    # the event reader's logcat, so it can be stopped
CW_READER=""       # pid of the event reader (the loop reading logcat); empty when none
CW_EV_NEXT=0       # the earliest tick at which the event reader may be started again
CW_EV_IGNORE=0     # events before this tick are dropped (logcat replays its last matching line when the reader starts)
CW_EV_SAID=0       # 1: "event watcher couldn't start" has been logged
CW_EV_OFF=0        # 1: the reader is going for the memory log only (Continue Watching is off)

# Marks the row as due. The reason decides how soon to look at the home screen again.
# Reasons: boot, sleep, wake, remove, switch, minute, title, refresh, art, stamp, wipe, left.
cw_due() {
    # The last run found Amazon's row missing and Amazon's files are being watched: a new title or a moved
    # position is no reason to run. The run that follows reads all the history, so nothing is lost. (Found
    # on the stick: a title watched about once a minute made the helper run every ~35 seconds for 18
    # minutes.) Sleep, wake, switch, remove and the rest still run.
    if [ "$CW_LAST" = waiting ]; then
        case "$1" in title|minute|wipe) return 0 ;; esac
    fi
    [ "$1" = stamp ] || CW_WATCH=0   # anything but a change of Amazon's files: the run itself says whether to watch again
    case "$1" in sleep|wake|switch|remove) CW_MISS=0 ;; esac   # and these start the watch's spacing afresh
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
#  - only the position moved: "minutes left" is refreshed once 15 minutes have passed since the last
#    helper run (a "minute" run), and not while the screen is off (the sleep and wake runs read it all).
# The first look only records. A history file saved in the same second as a look is seen at its next save.
cw_history_check() {
    # (the settings kept by prefs_refresh, which runs just before cw_tick each second: no copy of the shell)
    [ "$PV_MODE" = a ] && return 0
    [ "$PV_MASTER" = 0 ] && return 0
    if cw_history_changed; then
        touch "$CW_HIST_MARK"   # before the file is read, so a save during the read is seen next time
        [ "$CW_RUNNING" = 1 ] && CW_SAVED_IN_RUN=1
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
    elif [ "$CW_POS_MOVED" = 1 ] && [ "$CW_RUNNING" = 0 ] && [ $((CW_TICK - CW_LAST_RUN)) -ge 900 ]; then
        cw_read_screen
        if [ "$CW_SCREEN" != off ]; then
            CW_POS_MOVED=0
            cw_due minute
        fi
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

# Is this a bad moment to start the helper (it takes 100-150 MB)? Yes for 15 seconds after an app
# switch, or with free swap under 5% of all swap (where Fire OS starts closing apps). No swap, or
# nothing readable: no. Only the shell's own "read" is used.
cw_busy() {
    [ $((CW_TICK - CW_SWITCH_AT)) -lt 15 ] && return 0
    _cw_st=""; _cw_sf=""
    [ -r "$CW_MEMINFO" ] || return 1
    while read -r _cw_k _cw_v _cw_rest; do
        case "$_cw_k" in SwapTotal:) _cw_st=$_cw_v ;; SwapFree:) _cw_sf=$_cw_v ;; esac
        [ -n "$_cw_st" ] && [ -n "$_cw_sf" ] && break
    done < "$CW_MEMINFO"
    case "$_cw_st" in ""|*[!0-9]*) return 1 ;; esac
    case "$_cw_sf" in ""|*[!0-9]*) return 1 ;; esac
    [ "$_cw_st" -gt 0 ] && [ $((_cw_sf * 20)) -lt "$_cw_st" ]
}

# Starts the helper once if it is due and the home screen allows it. It runs beside the loop, so the voice
# button is never held up; cw_finish deals with its answer.
cw_maybe_run() {
    [ "$CW_DUE" = 1 ] || return 0
    [ "$CW_RUNNING" = 1 ] && return 0   # one at a time: what came in meanwhile runs next
    [ "$CW_TICK" -ge "$CW_NEXT" ] || return 0
    [ -f "$CW_DEX" ] || { CW_DUE=0; return 0; }
    if cw_home_showing; then
        # hold it until the home screen next goes to the background: look again every 10 seconds (2 for
        # a sleep or a removal, which come as the screen goes off), every 30 after two minutes of waiting
        [ "$CW_HELD" -gt 0 ] || CW_HELD=$CW_TICK
        CW_QUIET_AT=""   # waiting for the home screen doesn't count towards CW_QUIET_MAX
        case "$CW_REASON" in sleep|remove) _cw_gap=2 ;; *) _cw_gap=10 ;; esac
        [ $((CW_TICK - CW_HELD)) -ge 120 ] && _cw_gap=30
        CW_NEXT=$((CW_TICK + _cw_gap))
        return 0
    fi
    CW_HELD=0
    # A run that can wait (screen on) is held for a quieter moment, but no longer than CW_QUIET_MAX in all.
    # A new request doesn't start that count again. The home screen is looked at again after every hold.
    case "$CW_REASON" in
        wipe|left|title|minute|refresh|stamp|art)
            if [ "$CW_SCREEN" = on ] && cw_busy; then
                [ -n "$CW_QUIET_AT" ] && CW_QUIET=$((CW_QUIET + CW_TICK - CW_QUIET_AT))
                CW_QUIET_AT=$CW_TICK
                if [ "$CW_QUIET" -lt "$CW_QUIET_MAX" ]; then
                    CW_NEXT=$((CW_TICK + 10))
                    return 0
                fi
            fi ;;
    esac
    CW_QUIET_AT=""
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
    # A helper left by an earlier run of this script is waited for.
    if cw_helper_alive; then CW_NEXT=$((CW_TICK + 10)); return 0; fi
    CW_QUIET=0
    cw_own
    # A time limit, so a slow network can't stall the loop that keeps the voice button working.
    # (Probed once: if this busybox has no usable "timeout", run without one and say so.)
    if [ -z "$CW_TIMEOUT_OK" ]; then
        if timeout -s KILL 5 true >/dev/null 2>&1; then CW_TIMEOUT_OK=1; else CW_TIMEOUT_OK=0; say "cw: no timeout command here, the helper runs without a time limit"; fi
    fi
    ml_before
    rm -f "$CW_RUN_OUT" "$CW_RUN_OUT.tmp" "$CW_RUN_PID"
    CW_DUE=0
    CW_RUN_REASON=$CW_REASON
    CW_RUN_TRIES=$CW_TRIES
    CW_SAVED_IN_RUN=0
    CW_RUNNING=1
    cw_run_helper < /dev/null > /dev/null 2>&1 &
    CW_RUN_BG=$!
}

# The part that runs beside the loop: the helper, then its exit code, the memory sample at its end and
# what it printed, to a file cw_finish reads.
cw_run_helper() {
    trap - EXIT TERM INT HUP   # this script's own traps would stop the log readers when this part ends
    # At low priority (nice), so a run never takes the processor from something being watched.
    _cw_all=$(
        if [ "$CW_TIMEOUT_OK" = 1 ]; then
            CLASSPATH="$CW_DEX" nice -n 10 timeout -s KILL "$CW_LIMIT" app_process /system/bin com.metaljay.cw.Main run 2>&1 &
        else
            CLASSPATH="$CW_DEX" nice -n 10 app_process /system/bin com.metaljay.cw.Main run 2>&1 &
        fi
        echo $! > "$CW_RUN_PID"
        wait $!
    )
    _cw_rc=$?
    ml_end
    umask 077   # the answer is root's alone (only from here: the helper's own files, the pictures among them, keep their usual modes)
    { echo "$_cw_rc"; echo "$ML_UP1"; echo "$ML_S1"; printf '%s\n' "$_cw_all"; } > "$CW_RUN_OUT.tmp" && mv -f "$CW_RUN_OUT.tmp" "$CW_RUN_OUT"
}

# Is a helper still running? By its pid, and only if that process is still ours.
cw_helper_alive() {
    _cw_h=""
    [ -f "$CW_RUN_PID" ] && read -r _cw_h < "$CW_RUN_PID"
    case "$_cw_h" in ""|*[!0-9]*) return 1 ;; esac
    grep -q 'com.metaljay.cw.Main' "$CW_PROC/$_cw_h/cmdline" 2>/dev/null
}

# At start: what an earlier run of this script left behind. A helper still going keeps its pid file.
cw_run_clean() {
    rm -f "$CW_RUN_BASE".*
    cw_helper_alive || rm -f "$CW_RUN_PID"
}

# Called once a second: when the helper has answered (or has gone without one), deals with it.
cw_finish() {
    [ "$CW_RUNNING" = 1 ] || return 0
    # the file is looked for again after the process: it may have written and ended in between
    [ -f "$CW_RUN_OUT" ] || ! kill -0 "$CW_RUN_BG" 2>/dev/null || return 0
    CW_RUNNING=0
    _cw_rc=1; _cw_all=""; ML_UP1=""; ML_S1=""
    [ -f "$CW_RUN_OUT" ] && { read -r _cw_rc; IFS= read -r ML_UP1; IFS= read -r ML_S1; _cw_all=$(cat); } < "$CW_RUN_OUT"
    rm -f "$CW_RUN_OUT" "$CW_RUN_OUT.tmp"
    cw_helper_alive || rm -f "$CW_RUN_PID"
    # Our own signal makes Amazon log the same "removing the row" line a wipe does, a second or two before
    # the run ends: what the event reader caught during the run is our own echo, not news.
    rm -f "$CW_EV_WIPE" "$CW_EV_LEFT"
    # The helper's answer is its last "cw: state=" line (something printed after it, a warning from the
    # system say, doesn't hide it); with no such line, the last line of all, which is then a failure below.
    _cw_out=$(echo "$_cw_all" | grep '^cw: state=' | tail -n 1)
    [ -n "$_cw_out" ] || _cw_out=$(echo "$_cw_all" | tail -n 1)
    # Killed by the limit: 137 (KILL) or 124/143. Counts as a failure, so it is retried a few times only.
    case "$_cw_rc" in 124|137|143) _cw_out="cw: state=error reason=timed out after $CW_LIMIT s" ;; esac
    # Only a "cw: state=..." line the helper wrote itself is an answer. Nothing at all, or something else (a
    # crash, a class that wouldn't load), is a failure, so it is retried a few times and then left to the
    # 30-minute check instead of being taken for success.
    case "$_cw_out" in
        "cw: state=on"*|"cw: state=off"*|"cw: state=paused"*|"cw: state=held"*|"cw: state=waiting"*|"cw: state=error"*) ;;
        *)
            _cw_raw=$(echo "$_cw_out" | cut -c1-80 | tr -d '=')
            _cw_out="cw: state=error reason=no usable answer from the helper (${_cw_raw:-nothing})"
            ;;
    esac
    cw_own
    say "$_cw_out [$CW_RUN_REASON]"
    ml_run "$_cw_out" "$CW_RUN_REASON" "$CW_RUN_TRIES"
    CW_LAST_RUN=$CW_TICK
    CW_STAMP=$(cw_cache_stamp)   # taken after the run, so our own write doesn't count as Amazon's change
    # A picture still waiting for a retry ("art=<seconds>"): look again then, but not within 2 minutes.
    _cw_a=""
    case "$_cw_out" in *" art="*) _cw_a=${_cw_out#* art=}; _cw_a=${_cw_a%% *} ;; esac
    case "$_cw_a" in ""|*[!0-9]*) CW_ART_AT=0 ;; *) [ "$_cw_a" -lt 120 ] && _cw_a=120; CW_ART_AT=$((CW_TICK + _cw_a)) ;; esac
    # CW_DUE=1 here means a request came in during the run: it is kept and runs next, whatever this one said.
    case "$_cw_out" in
        *"state=held"*)
            # The helper found the home screen in front just before writing (the downloads took a
            # while): nothing was written. Look again in 10 seconds; not a failure, so no retry count.
            if [ "$CW_DUE" != 1 ]; then CW_DUE=1; CW_REASON=$CW_RUN_REASON; CW_NEXT=$((CW_TICK + 10)); fi
            ;;
        *"state=waiting"*)
            # The row is missing (Amazon is downloading it again, which can take a long while after it
            # dropped the row in the night). Timed retries never helped: it comes back when Amazon's cache
            # files change, so watch those (cw_watch_check), further apart each time it is still missing.
            CW_LAST=waiting
            CW_MISS=$((CW_MISS + 1))
            # (a title, a position or a wipe is no reason to run while the row is missing: see cw_due)
            case "$CW_REASON" in title|minute|wipe|stamp) CW_DUE=0 ;; esac
            if [ "$CW_DUE" != 1 ]; then CW_TRIES=0; CW_WATCH=1; fi
            ;;
        *"state=error"*)
            # Something failed: try again after 30 seconds, three times. After that it waits for the
            # 30-minute check. The next sleep, wake or other request starts the count afresh.
            CW_LAST=error
            if [ "$CW_DUE" != 1 ]; then
                CW_TRIES=$((CW_RUN_TRIES + 1))
                if [ "$CW_TRIES" -lt 4 ] && [ "$CW_WATCH" = 0 ]; then
                    CW_DUE=1; CW_REASON=$CW_RUN_REASON; CW_NEXT=$((CW_TICK + 30))
                else
                    CW_TRIES=0
                fi
            fi
            ;;
        *)
            # state=on, off or paused (anything else was made an error above); "paused" stops here too, nothing to retry
            CW_LAST=ok
            CW_WATCH=0
            CW_MISS=0
            [ "$CW_DUE" = 1 ] || CW_TRIES=0
            # it read the positions too, unless one was saved while it was going
            case "$_cw_out" in *"state=on"*) [ "$CW_SAVED_IN_RUN" = 1 ] || CW_POS_MOVED=0 ;; esac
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
    [ "$CW_RUNNING" = 1 ] && return 0   # (our own write is changing Amazon's files)
    if [ "$(cw_cache_stamp)" != "$CW_STAMP" ] || [ "$CW_LAST" = error ]; then
        cw_due refresh
    fi
}

# Every minute, while the row is missing: run again only if Amazon's cache files have changed since (it
# is probably downloading the row), and not within 5 minutes of the last run (in case our own change is
# what makes Amazon write). Each run that still finds it missing doubles that: 5, 10, 20, then 30 minutes.
cw_watch_check() {
    [ "$CW_WATCH" = 1 ] || return 0
    [ "$CW_RUNNING" = 1 ] && return 0
    case "$CW_MISS" in 0|1) _cw_gap=300 ;; 2) _cw_gap=600 ;; 3) _cw_gap=1200 ;; *) _cw_gap=1800 ;; esac
    [ $((CW_TICK - CW_LAST_RUN)) -ge "$_cw_gap" ] || return 0
    [ "$(cw_cache_stamp)" != "$CW_STAMP" ] && cw_due stamp
}

# What one line from the event reader's logcat is: wipe (Amazon removed the objects tagged cw/home from its
# cache), left (the home screen app was paused: something else came to the front) or nothing. The answer is
# left in CW_EV_KIND. CW_EV_SWITCHED is 1 for any app pausing (the home screen's too). The tag list can hold
# several tags; only the exact element cw/home counts (not cw/prime_video).
cw_event_of() {
    CW_EV_KIND=""
    CW_EV_SWITCHED=0
    case "$1" in *wm_pause_activity*) CW_EV_SWITCHED=1 ;; esac
    case "$1" in
        *MediaBrowseCacheContext*"Removing all objects with tags: ["*)
            case "$1" in
                *"[cw/home]"*|*"[cw/home,"*|*" cw/home,"*|*" cw/home]"*|*",cw/home,"*|*",cw/home]"*) CW_EV_KIND=wipe ;;
            esac ;;
        *wm_pause_activity*"com.amazon.tv.launcher/"*) CW_EV_KIND=left ;;
    esac
}

# What the event reader does with each line: one small file per kind of event.
cw_reader_loop() {
    while IFS= read -r _cr_l; do
        cw_event_of "$_cr_l"
        case "$CW_EV_KIND" in
            wipe) : > "$CW_EV_WIPE" ;;
            left) : > "$CW_EV_LEFT" ;;
        esac
        [ "$CW_EV_SWITCHED" = 1 ] && : > "$CW_EV_SWITCH"
        ml_event "$_cr_l"   # the memory log's own lines; nothing when it is off
    done
}

# Is this process our event reader's logcat? (Only checked where /proc can tell, so a stale pid number that
# something else has since taken is never killed.)
cw_is_logcat() {
    [ -r "/proc/$1/cmdline" ] || return 0
    grep -q 'MediaBrowseCacheContext' "/proc/$1/cmdline" 2>/dev/null   # our event reader's own logcat, never any other
}

# Starts the event reader: one logcat for both buffers, from now on (-T 1), with only the two tags it needs
# (and the memory log's tags while that is on: ML_TAGS, unquoted on purpose, empty otherwise).
# Never clears the system log.
cw_reader_start() {
    command -v logcat >/dev/null 2>&1 || return 1
    rm -f "$CW_EV_WIPE" "$CW_EV_LEFT" "$CW_EV_SWITCH" "$CW_EV_LCPID"
    { logcat -v time -b main,events -T 1 -s MediaBrowseCacheContext:I wm_pause_activity:I $ML_TAGS 2>/dev/null & echo $! > "$CW_EV_LCPID"; wait; } | cw_reader_loop &
    CW_READER=$!
    return 0
}

# Stops the event reader and forgets what it wrote.
cw_reader_stop() {
    _cs_p=""
    [ -f "$CW_EV_LCPID" ] && read -r _cs_p < "$CW_EV_LCPID"
    case "$_cs_p" in
        ""|*[!0-9]*) ;;
        *) cw_is_logcat "$_cs_p" && kill "$_cs_p" 2>/dev/null ;;
    esac
    [ -n "$CW_READER" ] && kill "$CW_READER" 2>/dev/null
    CW_READER=""
    rm -f "$CW_EV_LCPID" "$CW_EV_WIPE" "$CW_EV_LEFT" "$CW_EV_SWITCH"
}

# Every second: keeps the event reader going while Continue Watching or the memory log is on, then, with
# Continue Watching on, turns what it caught into runs (with it off, what it caught is thrown away).
#  - wipe: Amazon threw our row away. A run in 5 seconds (its own removal is done by then), at most one a minute
#    (a second wipe inside the minute waits for the minute to end).
#    Ignored while the row is known to be missing (the back-off must hold), and for 3 seconds after our own run
#    (a late echo of our own signal).
#  - left: the home screen went behind another app. If Amazon's files have changed since our last run, a run in
#    15 seconds (not at once: the app that is opening needs the stick's memory first). A run that is already due
#    stays as it is; if the home screen is showing, the hold logic runs it.
cw_events_tick() {
    _ce_cw=1
    { [ "$PV_MASTER" = 0 ] || [ ! -f "$CW_DEX" ]; } && _ce_cw=0
    if [ "$_ce_cw" = 0 ] && [ "$ML_ON" != 1 ]; then
        if [ -n "$CW_READER" ] || [ -e "$CW_EV_WIPE" ] || [ -e "$CW_EV_LEFT" ] || [ -e "$CW_EV_SWITCH" ]; then cw_reader_stop; fi
        return 0
    fi
    # The reader has died (kill -0 is the shell's own): clean up after it, try again in 10 seconds.
    if [ -n "$CW_READER" ] && ! kill -0 "$CW_READER" 2>/dev/null; then
        cw_reader_stop
        CW_EV_NEXT=$((CW_TICK + 10))
        say "cw: event watcher stopped"
    fi
    if [ -z "$CW_READER" ] && [ "$CW_TICK" -ge "$CW_EV_NEXT" ]; then
        if cw_reader_start; then
            CW_EV_IGNORE=$((CW_TICK + 2))
        else
            CW_EV_NEXT=$((CW_TICK + 30))
            [ "$CW_EV_SAID" = 1 ] || { CW_EV_SAID=1; say "cw: event watcher couldn't start (no logcat), cards are put back by the timers only"; }
        fi
    fi
    # Continue Watching off: nothing is made due. Back on: what was caught just before is old news.
    if [ "$_ce_cw" = 0 ] || [ "$CW_EV_OFF" = 1 ]; then
        CW_EV_OFF=0
        [ "$_ce_cw" = 0 ] && CW_EV_OFF=1
        if [ -e "$CW_EV_WIPE" ] || [ -e "$CW_EV_LEFT" ] || [ -e "$CW_EV_SWITCH" ]; then rm -f "$CW_EV_WIPE" "$CW_EV_LEFT" "$CW_EV_SWITCH"; fi
        return 0
    fi
    # An app switch: remembered so that a run that can wait is not started on top of it (cw_busy). The
    # line logcat replays when the reader starts is not one.
    if [ -e "$CW_EV_SWITCH" ]; then
        rm -f "$CW_EV_SWITCH"
        [ "$CW_TICK" -ge "$CW_EV_IGNORE" ] && CW_SWITCH_AT=$CW_TICK
    fi
    # While the helper is going, what is caught is left for cw_finish to throw away (our own echo).
    [ "$CW_RUNNING" = 1 ] && return 0
    [ -e "$CW_EV_WIPE" ] || [ -e "$CW_EV_LEFT" ] || return 0
    if [ "$CW_TICK" -lt "$CW_EV_IGNORE" ]; then rm -f "$CW_EV_WIPE" "$CW_EV_LEFT"; return 0; fi
    if [ -e "$CW_EV_WIPE" ]; then
        rm -f "$CW_EV_WIPE"
        # A wipe run already on its way covers this one too. One that comes within a minute of the last wipe
        # run is not dropped but put off until the minute is up: Amazon sometimes wipes twice in a row, and the
        # second one takes away the cards the first run has just put back.
        if [ "$CW_LAST" != waiting ] && [ $((CW_TICK - CW_LAST_RUN)) -ge 3 ] && ! { [ "$CW_DUE" = 1 ] && [ "$CW_REASON" = wipe ]; }; then
            _ce_at=$((CW_TICK + 5))
            [ "$_ce_at" -lt $((CW_LAST_WIPE + 60)) ] && _ce_at=$((CW_LAST_WIPE + 60))
            cw_due wipe
            CW_NEXT=$_ce_at
            CW_LAST_WIPE=$_ce_at
        fi
    fi
    if [ -e "$CW_EV_LEFT" ]; then
        rm -f "$CW_EV_LEFT"
        if [ "$CW_DUE" != 1 ] && [ "$(cw_cache_stamp)" != "$CW_STAMP" ]; then
            cw_due left
            CW_NEXT=$((CW_TICK + 15))
        fi
    fi
}

# Called once a second.
cw_tick() {
    CW_TICK=$((CW_TICK + 1))
    ml_tick
    cw_finish
    [ -f "$UPD/cw_request" ] && cw_take_request
    cw_events_tick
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
rm -f "$UPD/kb_state"   # a keyboard can't be showing at boot; the app reads a missing file as "not showing"
pm grant "$PKG" android.permission.RECORD_AUDIO
appops set "$PKG" SYSTEM_ALERT_WINDOW allow
install_tile
am start-foreground-service -n "$SERVICE" >/dev/null 2>&1
say "started"
prefs_read   # so the start log says whether the switch is on (the loop reads the settings again: the marker was removed above)
kb_start_log &
sleep 3
cw_due boot

# The keyboard watcher (a logcat reader) never outlives this script. One left by an earlier run is stopped now.
kb_reader_stop
cw_reader_stop
cw_run_clean
trap 'kb_reader_stop; cw_reader_stop' EXIT
trap 'kb_reader_stop; cw_reader_stop; exit 0' TERM INT HUP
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
        # (and while a keyboard is open it stays with Fire TV; kb_tick gives it back)
        [ "$ALEXA_LEFT" -eq 0 ] && [ "$KB_HELD" != 1 ] && setprop debug.alm.enable true
        alive_run=$((alive_run + 1))
        if [ "$KB_DEAD_SAID" = 1 ]; then KB_DEAD_SAID=0; kb_log "app is running again"; fi
    else
        # App is gone: Alexa gets the button back at once, then we try to bring the app back.
        setprop debug.alm.enable false
        say "app not running, button handed back to Alexa, restarting app"
        if [ "$KB_DEAD_SAID" = 0 ]; then KB_DEAD_SAID=1; kb_log "app not running: button handed back to Alexa (keyboard hold: $KB_HELD), restarting app"; fi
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
        kb_tick
        cw_tick
        wait_tick=$((wait_tick + 1))
    done
done
