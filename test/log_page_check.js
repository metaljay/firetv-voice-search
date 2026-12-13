// Runs the script inside docs/log/index.html against a fake page and checks what it does with different #ids.
// Usage: node test/log_page_check.js docs/log/index.html   (called by log_page_test.sh; exits non-zero on a failure)
const fs = require('fs');
const vm = require('vm');
const file = process.argv[2];
const html = fs.readFileSync(file, 'utf8');
const m = html.match(/<script>([\s\S]*?)<\/script>/);
if (!m) { console.log('FAIL no inline script found'); process.exit(1); }
let failures = 0;
function check(label, ok, detail) {
  if (!ok) failures++;
  console.log((ok ? 'PASS ' : 'FAIL ') + label + (detail ? ' -> ' + detail : ''));
}
function fresh(hash) {
  const els = {};
  function el(id) {
    return els[id] || (els[id] = { id, hidden: id === 'good' || id === 'bad', textContent: '', value: '', href: '', style: {},
      attrs: {}, listeners: {}, setAttribute(k, v) { this.attrs[k] = v; }, addEventListener(t, f) { this.listeners[t] = f; },
      select() { this.selected = true; }, setSelectionRange() {}, focus() {}, removeAttribute() {} });
  }
  const sandbox = {
    location: { hash }, navigator: {}, console,
    document: { getElementById: el, execCommand() { return false; }, addEventListener(t, f) { f(); } },
  };
  sandbox.window = sandbox;
  vm.createContext(sandbox);
  vm.runInContext(m[1], sandbox);
  return { els, sandbox };
}
const page = (els) => JSON.stringify(Object.values(els).map((e) => [e.textContent, e.value, e.href]));
const ok = fresh('#AB12cd34');
const text = page(ok.els);
check('a good id shows the dpaste link', text.includes('https://dpaste.com/AB12cd34'), text);
const issues = Object.values(ok.els).map((e) => e.href).filter(Boolean);
check('the new-report link has the dpaste link in its body', issues.some((h) => h.startsWith('https://github.com/metaljay/firetv-voice-search/issues/new?') && h.includes(encodeURIComponent('https://dpaste.com/AB12cd34'))), issues.join(' | '));
check('the issues link goes to the repo', issues.includes('https://github.com/metaljay/firetv-voice-search/issues'), issues.join(' | '));
check('no bad-link message for a good id', !text.includes("isn't complete"), '');
for (const bad of ['', '#', '#<script>', '#AB12-CD', '#AB12/../x', '#a b', '#' + 'A'.repeat(33), '#AB12%3Cscript%3E', '#https://evil.example/x', '#AB12?x=1']) {
  const r = fresh(bad);
  const t = page(r.els);
  const hrefs = Object.values(r.els).map((e) => e.href).filter((h) => h && h.includes('dpaste'));
  check('bad id ' + JSON.stringify(bad) + ' shows the incomplete message, hides the rest and builds no dpaste link',
    r.els.bad.hidden === false && r.els.good.hidden === true && !t.includes('https://dpaste.com/') && hrefs.length === 0, t);
}
check('the incomplete message is in the page, in the element the script reveals',
  /<p id="bad"[^>]*>This link isn't complete\. Scan the code on the TV again\.<\/p>/.test(html), '');
check('a good id reveals the good part and not the message', ok.els.good.hidden === false && ok.els.bad.hidden === true, '');
const long = fresh('#' + 'A'.repeat(32));
check('32 characters is still fine', page(long.els).includes('https://dpaste.com/' + 'A'.repeat(32)), '');
console.log(failures === 0 ? 'All page script cases pass.' : failures + ' page script case(s) FAILED.');
process.exit(failures === 0 ? 0 : 1);
