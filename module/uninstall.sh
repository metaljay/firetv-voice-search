#!/system/bin/sh
# Voice Search: run by Magisk when the add-on is removed.
# Takes our entry out of Android's list of enabled accessibility helpers (the TiviMate helper),
# takes our Continue Watching cards off the home screen (otherwise they would stay for up to 14
# days, pointing at an app that is gone), and nothing else. Magisk runs this early in the boot,
# before Android's settings are available, so the work is done in the background once the boot has
# finished. (It does not run when the add-on is only switched off with the "disable" file.)

. "${0%/*}/a11y_list.sh"   # read now: the module folder is gone by the time the background part runs

# The helper is copied out of the module folder for the same reason. /data/adb is root's own.
CW_KEEP=/data/adb/vs_cw_uninstall
rm -rf "$CW_KEEP"
if [ -f "${0%/*}/cw.dex" ] && mkdir -p "$CW_KEEP" && cp "${0%/*}/cw.dex" "$CW_KEEP/cw.dex"; then :; else CW_KEEP=""; fi

# The private memory log and its switch file, if there are any.
rm -f /data/adb/stremio_voice_memlog /data/adb/stremio_voice_mem.log /data/adb/stremio_voice_mem.log.1
# What Continue Watching's event reader and helper runs leave behind.
rm -f /data/adb/stremio_voice_cw_switch /data/adb/stremio_voice_cw_run.* /data/adb/stremio_voice_cw_helper.pid

(
    while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 3; done
    a11y_disable
    if [ -n "$CW_KEEP" ]; then
        # Wait (up to about 10 minutes) for Amazon's home screen app and its journal files: opening
        # the cache without them would make the files with the wrong owner and label.
        _db=/data/data/com.amazon.tv.launcher/databases/mbcache.db
        _n=0
        while [ "$_n" -lt 200 ]; do
            [ -n "$(pidof com.amazon.tv.launcher 2>/dev/null)" ] && [ -e "$_db-wal" ] && [ -e "$_db-shm" ] && break
            sleep 3; _n=$((_n + 1))
        done
        if [ "$_n" -lt 200 ]; then
            # "clear" is what the master switch does when it is off: our records go, Amazon's stay.
            # Its own working folder and no pictures: the add-on's folders are going away.
            _lim=""; command -v timeout >/dev/null 2>&1 && _lim="timeout -s KILL 180"   # no limit if this shell has none
            CLASSPATH="$CW_KEEP/cw.dex" $_lim app_process /system/bin com.metaljay.cw.Main clear \
                --cwdir "$CW_KEEP/work" --prefs /dev/null --noart
        fi
        rm -rf "$CW_KEEP"
    fi
) >/dev/null 2>&1 &
