#!/bin/sh
# Checks the GitHub front page (README.md) and the full guide (docs/GUIDE.md): the root section the setup
# app's QR code links to, the Buy Me a Coffee links, every local picture, every guide link, and the length.
# Plain sh; run: sh test/readme_test.sh (build.sh test does)
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
R="$ROOT/README.md"
G="$ROOT/docs/GUIDE.md"
fail=0
ok() { echo "PASS $1"; }
bad() { echo "FAIL $1"; fail=$((fail + 1)); }

grep -qx '## Root your Fire TV' "$R" && ok "README has '## Root your Fire TV' (the setup app's QR code links to it)" || bad "README lost the '## Root your Fire TV' line"

n=$(grep -o 'https://buymeacoffee.com/metaljay' "$R" | wc -l | tr -d ' ')
[ "$n" -ge 2 ] && ok "README links Buy Me a Coffee $n times" || bad "README links Buy Me a Coffee $n times (need at least 2)"
grep -qx '## ☕ Support' "$R" && ok "README has the ☕ Support heading" || bad "README lost the '## ☕ Support' heading"

# local pictures: src="..." and ![](...) that are not http(s)
check_pictures() { # file
    dir="$(dirname "$1")"
    { sed -n 's/.*src="\([^"]*\)".*/\1/p' "$1"; sed -n 's/.*!\[[^]]*\](\([^)]*\)).*/\1/p' "$1"; } | grep -v '^http' | sort -u | while read -r p; do
        [ -f "$dir/$p" ] && echo "PASS picture $p" || echo "FAIL picture $p is missing (from $(basename "$1"))"
    done
}
out="$(check_pictures "$R"; check_pictures "$G")"
echo "$out" | grep '^FAIL' || true
fail=$((fail + $(echo "$out" | grep -c '^FAIL')))
ok "$(echo "$out" | grep -c '^PASS') local pictures exist"

# guide anchors, by GitHub's rule: lower case, drop punctuation except - and spaces, spaces to -
anchors="$(grep '^#' "$G" | sed 's/^#* *//' | tr 'A-Z' 'a-z' | sed 's/[^a-z0-9 _-]//g; s/ /-/g')"
links="$(grep -o 'docs/GUIDE\.md#[A-Za-z0-9_-]*' "$R" | sed 's/.*#//' | sort -u)"
for a in $links; do
    echo "$anchors" | grep -qx "$a" && ok "guide anchor #$a" || bad "README links to docs/GUIDE.md#$a but the guide has no such heading"
done
# links inside the guide to its own headings
for a in $(grep -o '](#[A-Za-z0-9_-]*)' "$G" | sed 's/](#//; s/)//' | sort -u); do
    echo "$anchors" | grep -qx "$a" && ok "guide-internal anchor #$a" || bad "docs/GUIDE.md links to #$a but has no such heading"
done
grep -o '(\.\./README\.md#[a-z-]*)' "$G" | sed 's/.*#//; s/)//' | sort -u | while read -r a; do
    grep '^#' "$R" | sed 's/^#* *//' | tr 'A-Z' 'a-z' | sed 's/[^a-z0-9 _-]//g; s/ /-/g' | grep -qx "$a" || echo "FAIL guide links to ../README.md#$a but README has no such heading"
done | grep '^FAIL' && fail=$((fail + 1))

# the page the Help screen's QR code opens (served by GitHub Pages from docs/)
[ -f "$ROOT/docs/log/index.html" ] && ok "docs/log/index.html exists (the page the Help screen's QR code opens)" || bad "docs/log/index.html is missing"

lines=$(wc -l < "$R" | tr -d ' ')
[ "$lines" -lt 160 ] && ok "README is $lines lines (under 160)" || bad "README is $lines lines (limit 160)"

[ "$fail" -eq 0 ] && echo "All README and guide cases pass." || { echo "$fail README / guide case(s) FAILED."; exit 1; }
