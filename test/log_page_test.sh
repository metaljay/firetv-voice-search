#!/bin/sh
# Checks docs/log/index.html, the small page the QR code on the Help screen opens on a phone.
# Grep-level checks (always run) and, if node is installed, the page's own script run against a fake page.
# Touches no network. Plain sh; run: sh test/log_page_test.sh (build.sh test does)
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
P="$ROOT/docs/log/index.html"
fail=0
ok() { echo "PASS $1"; }
bad() { echo "FAIL $1"; fail=$((fail + 1)); }

[ -f "$P" ] && ok "docs/log/index.html exists" || { bad "docs/log/index.html is missing"; echo "$fail log page case(s) FAILED."; exit 1; }

# the id: letters and digits only, a length limit, read from the part after #
grep -q '\^\[A-Za-z0-9\]{1,32}\$' "$P" && ok "the id must match ^[A-Za-z0-9]{1,32}\$" || bad "the id check ^[A-Za-z0-9]{1,32}\$ is missing"
grep -q 'location\.hash' "$P" && ok "the id is read from location.hash (never sent to a server)" || bad "the page doesn't read location.hash"
grep -q "isn't complete. Scan the code on the TV again." "$P" && ok "bad-link message present" || bad "bad-link message missing"
grep -q "Copied. Paste it into a GitHub comment." "$P" && ok "copied message present" || bad "copied message missing"

# the only paste link built is https://dpaste.com/
n=$(grep -o "https\?://dpaste[^'\" ]*" "$P" | sort -u | tr '\n' ' ')
[ "$n" = "https://dpaste.com/ " ] && ok "the only dpaste address is https://dpaste.com/" || bad "dpaste addresses in the page: $n"

# every http(s) address in the page, and the allowed ones only
others=$(grep -o "https\?://[^'\" <>)]*" "$P" | sort -u | grep -v '^https://dpaste.com/$' | grep -v '^https://github.com/metaljay/firetv-voice-search\(/issues\(/new\)\?\)\?$' | grep -v '^https://github.com/metaljay/firetv-voice-search/issues/new?' || true)
[ -z "$others" ] && ok "no web address but dpaste.com and this repo's GitHub pages" || bad "other web addresses: $others"

# nothing is loaded from outside
for pat in '<script[^>]*src=' '<link[^>]*href=' '<img' '<iframe' '<embed' '<object' '@import' 'url(' '<video' '<audio' '<source' 'XMLHttpRequest' 'fetch(' 'sendBeacon' 'WebSocket' 'localStorage' 'sessionStorage' 'document.cookie' 'innerHTML' 'eval(' 'new Function'; do
    if grep -qi -- "$pat" "$P"; then bad "the page contains '$pat'"; else ok "no '$pat'"; fi
done
grep -qi '<meta name="viewport"' "$P" && ok "phone viewport set" || bad "no viewport meta"

# the page's own script, against a fake page
if command -v node >/dev/null 2>&1; then
    node "$ROOT/test/log_page_check.js" "$P" || fail=$((fail + 1))
else
    echo "SKIP running the page's script (node isn't installed)"
fi

[ "$fail" -eq 0 ] && echo "All log page cases pass." || { echo "$fail log page case(s) FAILED."; exit 1; }
