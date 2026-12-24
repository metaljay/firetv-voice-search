#!/bin/sh
# Checks the Open Shelf / store listing files (fastlane/metadata/android/en-US) exist with the right
# pixel sizes, that the three version pins agree, and the app manifest's graphics settings. Plain sh; run: sh test/store_art_test.sh (build.sh test does)
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
M="$ROOT/fastlane/metadata/android/en-US"
fail=0
check() { # label expected actual
    if [ "$2" = "$3" ]; then echo "PASS $1 -> \"$3\""; else echo "FAIL $1 -> \"$3\" (expected \"$2\")"; fail=$((fail + 1)); fi
}
# width x height from a PNG's header (bytes 16-23), or "missing" / "not a png"
size() {
    [ -f "$1" ] || { echo missing; return; }
    [ "$(head -c 8 "$1" | od -An -tx1 | tr -d ' \n')" = 89504e470d0a1a0a ] || { echo "not a png"; return; }
    od -An -tu1 -j16 -N8 "$1" | tr '\n' ' ' | awk '{ printf "%dx%d", $1*16777216+$2*65536+$3*256+$4, $5*16777216+$6*65536+$7*256+$8 }'
}
check "store art: icon" 512x512 "$(size "$M/images/icon.png")"
check "store art: TV banner" 320x180 "$(size "$M/images/tvBanner.png")"
check "store art: feature graphic" 1024x500 "$(size "$M/images/featureGraphic.png")"
for n in 1 2 3; do check "store art: TV screenshot $n" 1280x720 "$(size "$M/images/tvScreenshots/$n.png")"; done
check "store art: no fourth screenshot" 3 "$(ls "$M/images/tvScreenshots" | wc -l | tr -d ' ')"
check "store art: title.txt" "Voice Search" "$(cat "$M/title.txt" 2>/dev/null)"

# the current version, in the three places that carry it
check "version: app" "2.9.1.1 18" "$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$ROOT/app/AndroidManifest.xml" | head -n 1) $(sed -n 's/.*android:versionCode="\([0-9]*\)".*/\1/p' "$ROOT/app/AndroidManifest.xml" | head -n 1)"
check "version: add-on" "2.9.1.1 18" "$(sed -n 's/^version=//p' "$ROOT/module/module.prop") $(sed -n 's/^versionCode=//p' "$ROOT/module/module.prop")"
check "version: setup app (its code goes up every release)" "2.9.1.1 6" "$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$ROOT/tile/AndroidManifest.xml" | head -n 1) $(sed -n 's/.*android:versionCode="\([0-9]*\)".*/\1/p' "$ROOT/tile/AndroidManifest.xml" | head -n 1)"

# Graphics memory: off for the application (so the windows the services open hold none), on for every activity
# (comments are dropped first: one mentions the attribute)
tags() { # the manifest's opening tags of one kind, one per line
    awk -v tag="$1" '{ all = all $0 " " }
        END { while ((a = index(all, "<!--")) > 0) { b = index(substr(all, a), "-->"); all = substr(all, 1, a - 1) substr(all, a + b + 2) }
              n = split(all, part, "<"); for (i = 1; i <= n; i++) if (part[i] ~ ("^" tag "[ >]")) { sub(/>.*/, "", part[i]); print part[i] } }' "$ROOT/app/AndroidManifest.xml"
}
check "graphics: off for the application" 1 "$(tags application | grep -c 'android:hardwareAccelerated="false"')"
check "graphics: there are activities to check" yes "$([ "$(tags activity | wc -l)" -gt 0 ] && echo yes || echo no)"
check "graphics: on for every activity" "$(tags activity | wc -l | tr -d ' ')" "$(tags activity | grep -c 'android:hardwareAccelerated="true"')"

[ "$fail" -eq 0 ] && echo "All store listing and version cases pass." || { echo "$fail store listing / version case(s) FAILED."; exit 1; }
