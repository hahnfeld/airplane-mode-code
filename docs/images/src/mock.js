// Mock of Checklist.render + MainActivity.showChecklist, from the strings and numbers in the code.
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');
const OUT = path.dirname(__dirname);
const WORK = __dirname;

const C = { bg: '#15130F', bar: '#1D1A15', orange: '#E07A3A', soft: '#B8B1A6', muted: '#8F887D', dim: '#6F695F', red: '#E56B5E', white: '#FFFFFF' };
const G = {
  terminal: 'M4.5,4.5h15a2,2 0 0 1 2,2v11a2,2 0 0 1 -2,2h-15a2,2 0 0 1 -2,-2v-11a2,2 0 0 1 2,-2z M7,9.5l3,2.5l-3,2.5 M12.5,15h4.5',
  key: 'M7.5,8a4,4 0 1 1 0,8a4,4 0 1 1 0,-8z M11.5,12h9.5 M17.5,12v3.5 M21,12v3',
  phone: 'M8.5,2.5h7a2,2 0 0 1 2,2v15a2,2 0 0 1 -2,2h-7a2,2 0 0 1 -2,-2v-15a2,2 0 0 1 2,-2z M10.5,18.5h3',
  dev: 'M8,7L3,12L8,17 M16,7L21,12L16,17 M14,4.5L10,19.5',
  download: 'M12,3.5v11 M7.5,10l4.5,4.5l4.5,-4.5 M4.5,15.5v3a1.5,1.5 0 0 0 1.5,1.5h12a1.5,1.5 0 0 0 1.5,-1.5v-3',
  package: 'M3.5,7.5L12,3.5L20.5,7.5V16.5L12,20.5L3.5,16.5Z M3.5,7.5L12,11.5L20.5,7.5 M12,11.5V20.5',
  model: 'M8.5,6.5h7a2,2 0 0 1 2,2v7a2,2 0 0 1 -2,2h-7a2,2 0 0 1 -2,-2v-7a2,2 0 0 1 2,-2z M10,3v3.5 M14,3v3.5 M10,17.5V21 M14,17.5V21 M3,10h3.5 M3,14h3.5 M17.5,10H21 M17.5,14H21',
};

const glyph = (d, ink) => `<svg width="32" height="32" viewBox="0 0 24 24"><path d="${d}" fill="none" stroke="${ink}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>`;

function diagram(dg, done) {
  if (!dg) return '';
  let h = '<div class="diagram">';
  dg.nodes.forEach((n, i) => {
    const lit = i === 0 || done[dg.links[i - 1]];
    const ink = lit ? C.orange : C.dim;
    if (i > 0) h += `<div class="link" style="border-top:2.67px ${lit ? 'solid' : 'dashed'} ${ink}"></div>`;
    h += glyph(G[n], ink);
  });
  return h + '</div>';
}

function mark(kind) {
  const s = 12, o = 4;
  const m = { done: C.muted, failed: C.red, now: C.orange, later: C.dim }[kind];
  let inner = '';
  if (kind === 'done') inner = `<path d="M${o},${o + s * .55} L${o + s * .38},${o + s * .9} L${o + s},${o + s * .12}" fill="none" stroke="${m}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>`;
  if (kind === 'failed') inner = `<path d="M${o},${o} L${o + s},${o + s} M${o + s},${o} L${o},${o + s}" stroke="${m}" stroke-width="2" stroke-linecap="round"/>`;
  if (kind === 'now') inner = `<circle cx="10" cy="10" r="6" fill="${m}"/>`;
  if (kind === 'later') inner = `<circle cx="10" cy="10" r="5" fill="none" stroke="${m}" stroke-width="2"/>`;
  if (kind === 'working') return `<div class="mark"><div class="spin"></div></div>`;
  return `<svg class="mark" width="20" height="20">${inner}</svg>`;
}

const linkify = s => s.replace(/\[(.+?)\]\((https:\/\/\S+?)\)/g, '<u>$1</u>');

// state: { done: [bool], running: idx|null, failed: [idx, msg]|null, tapped: [idx], agreed, complete, lastLine,
//          blocker: { line, button } (the current row's thing to do first, as Step.blocker) }
function render(list, st) {
  const done = list.steps.map((_, i) => !!st.done[i]);
  const next = done.findIndex(d => !d);
  let rows = '';
  list.steps.forEach((step, i) => {
    const current = i === next;
    const error = st.failed && st.failed[0] === i && current ? st.failed[1] : null;
    const working = st.running === i || (current && !error && step.work && (!step.download || st.agreed));
    const kind = working ? 'working' : done[i] ? 'done' : error ? 'failed' : current ? 'now' : 'later';
    let col = `<div class="title" style="color:${current ? C.white : C.muted}">${step.title}</div>`;
    const block = current && !error && st.running == null && step.button ? st.blocker : null;
    if (current) {
      const line = error ? null : working ? (st.lastLine || step.detail) : block ? block.line : step.detail;
      if (line) col += `<div class="line ${working ? 'one' : ''}" style="color:${block ? C.orange : C.soft}">${working ? line : linkify(line)}</div>`;
      if (error) col += `<div class="line three" style="color:${C.red}">${error}</div>`;
      if (step.help && (error || (st.tapped || []).includes(i))) col += `<div class="line help" style="color:${C.muted}">${step.help.replace(/\n/g, '<br>')}</div>`;
    }
    if (current && st.running == null) {
      let b = '';
      if (error) b += `<span class="pill">Retry</span>`;
      else if (step.download && !st.agreed) b += `<span class="pill">Download</span>`;
      else if (block) b += `<span class="pill">${block.button}</span><span class="ghost">${step.button}</span>`;
      else if (step.button) b += `<span class="pill">${step.button}</span>`;
      if (b) col += `<div class="buttons">${b}</div>`;
    }
    rows += `<div class="row">${mark(kind)}<div class="col">${col}</div></div>`;
  });
  let summary = '';
  if (st.complete && list.summary) list.summary.split('\n').forEach((l, i) => {
    summary += i === 0 ? `<div class="lead">${l}</div>` : `<div class="hint">${l}</div>`;
  });
  const heading = !st.complete ? list.title : list.module ? `${list.module} is on` : list.title;
  let footer = '';
  if (st.running == null) footer = !list.module ? (list.footer || []).map(f => `<span>${f}</span>`).join('')
    : st.complete ? '<span>Later</span><span>Restart Claude</span>' : '<span>Turn off</span><span>Later</span>';
  // AlertDialog (DeviceDefault dark) over the screen, as offerRestart shows it.
  const dialog = st.dialog ? `<div class="scrim"><div class="dialog"><div class="dt">${st.dialog.title}</div><div class="dm">${st.dialog.message}</div><div class="db">${st.dialog.buttons.map(b => `<span>${b}</span>`).join('')}</div></div></div>` : '';
  return `<!doctype html><html><head><meta charset="utf-8"><style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body { width: 412px; height: 915px; background: ${C.bg}; font-family: Inter, sans-serif; color: ${C.white}; display: flex; flex-direction: column; -webkit-font-smoothing: antialiased; }
  .status { height: 28px; }
  .scroll { flex: 1; overflow: hidden; padding: 12px 24px 0; }
  h1 { font-size: 24px; font-weight: 400; text-align: center; padding: 16px 0; line-height: 32px; }
  .diagram { display: flex; justify-content: center; align-items: center; padding: 8px 0 20px; }
  .link { width: 32px; margin: 0 6px; height: 0; }
  .row { display: flex; padding: 10px 0; }
  .mark { width: 20px; height: 20px; margin: 1px 16px 0 0; flex: none; display: flex; align-items: center; justify-content: center; }
  .spin { width: 16px; height: 16px; border: 2px solid ${C.orange}; border-right-color: transparent; border-radius: 50%; }
  .col { flex: 1; min-width: 0; }
  .title { font-size: 16px; line-height: 22px; }
  .line { font-size: 14px; line-height: 20px; padding-top: 2px; }
  .line.one { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .line.three { display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden; }
  .line.help { padding-top: 4px; }
  .buttons { padding: 12px 0 4px; display: flex; }
  .pill { height: 40px; line-height: 40px; padding: 0 20px; border-radius: 20px; background: ${C.orange}; color: ${C.bg}; font-size: 15px; font-weight: 500; margin-right: 8px; }
  .ghost { height: 40px; line-height: 40px; padding: 0 20px; color: ${C.muted}; font-size: 15px; font-weight: 500; }
  .lead { font-size: 16px; line-height: 22px; padding-top: 20px; }
  .hint { font-size: 14px; line-height: 20px; padding-top: 8px; color: ${C.soft}; }
  .details { font-size: 13px; color: ${C.muted}; height: 48px; line-height: 48px; }
  .log { font-size: 12px; line-height: 16px; color: ${C.muted}; padding: 4px 0 16px; white-space: pre-wrap; }
  .footer { display: flex; justify-content: flex-end; padding: 0 8px; }
  .footer span { color: ${C.orange}; font-size: 14px; font-weight: 500; padding: 14px 16px; }
  .scrim { position: fixed; inset: 0; background: rgba(0,0,0,.6); display: flex; align-items: center; justify-content: center; }
  .dialog { width: 340px; background: #2B2B2B; border-radius: 26px; padding: 24px 24px 12px; }
  .dt { font-size: 22px; line-height: 28px; padding-bottom: 14px; }
  .dm { font-size: 14px; line-height: 20px; color: #C8C8C8; }
  .db { display: flex; justify-content: flex-end; padding-top: 20px; }
  .db span { color: #8AB4F8; font-size: 14px; font-weight: 500; padding: 12px 12px; }
  .keys { height: 40px; background: ${C.bar}; display: flex; justify-content: space-around; align-items: center; color: #D3D3D3; font-size: 14px; }
  </style></head><body><div class="status"></div><div class="scroll">
  <h1>${heading}</h1>${diagram(list.diagram, done)}${rows}${summary}
  <div class="details">${st.details ? '▾' : '▸'} Details</div>${st.details ? `<div class="log">${st.details}</div>` : ''}
  </div><div class="footer">${footer}</div>
  <div class="keys">${['esc', 'tab', '⇧tab', 'ctrl', '←', '↑', '↓', '→', '🎤'].map(k => `<span style="visibility:hidden">${k}</span>`).join('')}<span><svg width="24" height="24" viewBox="0 0 24 24" style="display:block"><path d="M12,5.5v0.01 M12,12v0.01 M12,18.5v0.01" fill="none" stroke="#CCCCCC" stroke-width="3" stroke-linecap="round"/></svg></span></div>${dialog}
  </body></html>`;
}

// ---- the lists, as in the code ----
const PREVIEW = "For more models, go to Developer options → AICore Settings and turn on AICore Developer Preview.";
const lists = {
  phone: {
    title: 'Turning on Phone Use', module: 'Phone Use',
    diagram: { nodes: ['terminal', 'key', 'phone'], links: [2, 4] },
    summary: 'Claude can now use apps on its own phone screen, in a small window. You can keep using your phone.\nTo use that screen yourself, tap the small window and make it full size. Claude waits until you hand it back.\nTo try it, tap Restart Claude, then ask Claude to open Settings on the phone screen.',
    steps: [
      { title: 'Download Shizuku-Next', work: true, download: true, detail: 'Phone Use needs this free app. About 8 MB, from GitHub.', help: "Didn't work? Tap Retry. Or get it from [its GitHub page](https://github.com/rushiranpise/Shizuku-Next/releases/latest) and install it yourself." },
      { title: 'Install Shizuku-Next', button: 'Install', detail: 'Android asks you to allow installs from this app. Allow it, go back, then tap Install.', help: "Closed Android's screen? Tap Install again.\nPlay Protect asks? Tap More details, then Install anyway." },
      { title: 'Start Shizuku-Next', button: 'Open Shizuku-Next', detail: 'Tap Start via Wireless debugging and follow its steps. You type a pairing code into its notification. Then come back.', help: "Wireless debugging needs Wi-Fi.\nNo Developer options? Go to Settings → About phone and tap Build number 7 times.\nNo notification? Allow notifications for Shizuku-Next.\nIt says it's running? Start it again anyway." },
      { title: 'Allow this app in Shizuku-Next', button: 'Allow', detail: 'Tap Always allow. Allow once ends when this app restarts.', help: "Shizuku-Next didn't ask? Tap Allow again.\nSaid no before? In Shizuku-Next's list of apps, turn on Airplane Mode Code." },
      { title: 'Turn on phone screen access', button: 'Turn on', detail: 'Lets Claude read the buttons and text on its phone screen.', help: 'Still off? In Settings → Accessibility, turn on "Airplane Mode Code phone screen".\nAndroid says "Restricted setting"? Go to Settings → Apps → Airplane Mode Code → ⋮ → Allow restricted settings. Then try again.' },
      { title: 'Keep working after a phone restart', button: 'Open Shizuku-Next', optional: true, detail: "In Shizuku-Next's Settings, turn on Start on boot. Then come back.", help: 'After a restart, it starts when the phone is on Wi-Fi.\nNo Start on boot? Tap Skip. Then start Shizuku-Next again after each restart.' },
    ],
    states: [
      { done: [true, true, true, true] },
      { done: [true, true, true, true], tapped: [4] },
      { done: [true, true, true, true, true, true], complete: true },
      { done: [true, true], blocker: { line: 'First turn on Developer options. In About phone, tap Build number 7 times. Then come back.', button: 'Open About phone' } },
      { done: [true, true], blocker: { line: 'Connect to Wi-Fi first. Wireless debugging needs it.', button: 'Open Wi-Fi' } },
    ],
  },
  dev: {
    title: 'Turning on App Development', module: 'App Development',
    diagram: { nodes: ['phone', 'terminal', 'dev', 'package'], links: [0, 1, 2] },
    summary: 'Claude can now build Android apps and take APKs apart.\nTo try it, tap Restart Claude, then ask Claude to build a small app.',
    steps: [
      { title: "Copy the phone's libraries", work: true, download: true, detail: 'Copies about 260 MB from this phone, then downloads about 450 MB. Use Wi-Fi and keep the app open.' },
      { title: 'Install the build tools', work: true, download: true, detail: 'Downloading. Keep the app open.' },
      { title: 'Install apktool and jadx', work: true, download: true, detail: 'Downloading. Keep the app open.' },
    ],
    states: [
      { done: [] },
      { done: [true], agreed: true, running: 1, lastLine: 'Installing packages: 14 of 52' },
      { done: [true, true], agreed: true, failed: [2, 'jadx.zip: download failed (exit 6): could not resolve host github.com'] },
      { done: [true, true, true], complete: true },
    ],
  },
  offline: {
    title: 'Turning on Offline Model', module: 'Offline Model',
    diagram: { nodes: ['terminal', 'phone', 'model'], links: [0, 1] },
    summary: "With no internet, Claude Code now starts on the phone's own model.\nThis model is not Claude. It is much weaker, so give it small tasks.\nIt works only while the app is on the screen.\nTo try it now, go to ⋮ → Settings → Offline Model and choose Always.",
    steps: [
      { title: 'Find Gemini Nano', work: true, help: `This needs a phone with Google's AICore, like a Pixel 9 or newer or a Galaxy S25 or newer, with a locked bootloader.\n${PREVIEW}` },
      { title: 'Get a model ready', work: true, download: true, detail: 'If the phone has no model, AICore downloads one. It can be a few GB, so use Wi-Fi.', help: PREVIEW },
    ],
    states: [
      { done: [true] },
      { done: [true], agreed: true, failed: [1, 'The model is too small: Gemini Nano (4,096). Claude Code needs 8,000 tokens.'] },
      { done: [false], failed: [0, 'AICore has no model for this app on this phone.'] },
      { done: [true, true], complete: true },
    ],
  },
  'first-run': {
    title: 'Setting up',
    diagram: { nodes: ['phone', 'terminal', 'download', 'package'], links: [2, 3, 4] },
    steps: [
      { title: 'Get alerts from Claude', button: 'Allow', optional: true, detail: 'When Claude needs you, or when a long task is done.' },
      { title: "Let Claude use this phone's files", button: 'Allow', optional: true, detail: 'Android calls this All files access.' },
      { title: 'Unpack Alpine Linux', work: true },
      { title: 'Get Claude Code', work: true, download: true, detail: "Made by Anthropic, not part of this app. About 200 MB. If you download it, you accept [Anthropic's terms](https://code.claude.com/docs/en/legal-and-compliance)." },
      { title: 'Install the base tools', work: true, detail: 'bash, Python, Node.js, git and more' },
    ],
    states: [
      { done: [true, true, true] },
      { done: [true, true, true, true], running: 4, lastLine: '(23/87) Installing python3 (3.12.11-r0)' },
      { done: [true, true, true], agreed: true, failed: [3, "It didn't finish. Open Details to see why."], details: 'npm error code ECONNRESET\nnpm error network aborted\nGet Claude Code: failed: It didn\'t finish. Open Details to see why.' },
    ],
  },
};

const RESTART = { title: 'Restart Claude?', message: 'Claude sees the change only after a restart. This conversation stays in ⋮ → Recent sessions.', buttons: ['Later', 'Restart'] };
Object.assign(lists, {
  reinstall: {
    title: 'Setting up',
    diagram: { nodes: ['phone', 'terminal', 'download', 'package'], links: [3, 4, 5] },
    steps: [{ title: 'Clear the old setup', work: true }, ...lists['first-run'].steps],
    states: [
      { done: [false, true, true] },
      { done: [true, true, true], running: 3, lastLine: 'unpacking Alpine rootfs…' },
      { done: [true, true, true, true] },
    ],
  },
  turnoff: {
    title: 'Turning off App Development', footer: ['Later'],
    steps: [{ title: 'Delete its files', work: true }],
    states: [
      { done: [], running: 0, lastLine: '(2/4) Purging openjdk17-jdk (17.0.15_p6-r0)' },
      { done: [true], complete: true, dialog: RESTART },
      { done: [], failed: [0, 'apk del openjdk17-jdk: exit 1'], details: '(1/4) Purging patchelf (0.18.0-r3)\nERROR: unable to lock database: Resource temporarily unavailable\nDelete its files: failed: apk del openjdk17-jdk: exit 1' },
    ],
  },
  failed: {
    title: 'Starting Claude', footer: ['Clean reinstall'],
    diagram: { nodes: ['phone', 'terminal'], links: [0] },
    steps: [{ title: 'Start Claude', work: true, help: 'Make sure the phone has free space, then tap Retry.' }],
    states: [
      { done: [], failed: [0, 'write failed: No space left on device'] },
      { done: [], failed: [0, 'write failed: No space left on device'], details: 'Start Claude: failed: write failed: No space left on device' },
      { done: [], running: 0 },
    ],
  },
});
const only = process.argv.slice(2);

module.exports = { render, lists };
if (require.main === module) (async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 412, height: 915 }, deviceScaleFactor: 2 });
  for (const [name, list] of Object.entries(lists)) {
    if (only.length && !only.includes(name)) continue;
    const shots = [];
    for (const [i, st] of list.states.entries()) {
      const f = path.join(WORK, `${name}-${i}.html`);
      fs.writeFileSync(f, render(list, st));
      await page.goto('file://' + f);
      const png = path.join(WORK, `${name}-${i}.png`);
      await page.screenshot({ path: png });
      shots.push(png);
    }
    // The states side by side.
    const n = shots.length;
    const sheet = path.join(WORK, `${name}-sheet.html`);
    fs.writeFileSync(sheet, `<!doctype html><body style="margin:0;background:#000;display:flex;gap:16px;padding:16px">${shots.map(s => `<img src="file://${s}" width="412" height="915" style="outline:1px solid #333">`).join('')}</body>`);
    const p2 = await browser.newPage({ viewport: { width: 16 + n * 428, height: 947 }, deviceScaleFactor: 2 });
    await p2.goto('file://' + sheet);
    await p2.screenshot({ path: path.join(OUT, `setup-${name}.png`) });
    await p2.close();
  }
  await browser.close();
})();
