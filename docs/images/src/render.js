const { chromium } = require('playwright');
const fs = require('fs'), path = require('path');
const { render, lists } = require('./mock.js');
const OUT = process.argv[2];
const W = 360;
// Phone-width screen, cropped to its content: no status or navigation bar, rounded like a screen.
const SETTINGS_CSS = `html, body { width: ${W}px !important; height: auto !important; overflow: visible !important; }
  .status, .nav { display: none !important; } .list { overflow: visible !important; padding-bottom: 8px; }`;
const SETUP_CSS = `body { width: ${W}px !important; height: auto !important; }
  .status { height: 8px !important; } .scroll { overflow: visible !important; padding: 8px 20px 0 !important; }`;
(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: W, height: 400 }, deviceScaleFactor: 2 });
  async function shoot(url, css, out) {
    await page.goto(url);
    if (css) await page.addStyleTag({ content: css });
    const box = await page.evaluate(() => { const r = document.body.getBoundingClientRect(); return { width: Math.ceil(r.width), height: Math.ceil(r.height) }; });
    // A window of its own, made the content's size, taken whole: Chrome draws a page in tiles when a window is resized
    // under it, or a clip is larger than the window.
    const shot = await browser.newPage({ viewport: { width: Math.max(box.width, W), height: box.height }, deviceScaleFactor: 2 });
    await shot.goto(url);
    if (css) await shot.addStyleTag({ content: css });
    await shot.screenshot({ path: path.join(OUT, out) });
    await shot.close();
  }
  const here = 'file://' + __dirname + '/';
  await shoot(here + 'settings4.html?screen=main&state=ready', SETTINGS_CSS, 'settings.png');
  await shoot(here + 'settings4.html?screen=offline', SETTINGS_CSS, 'settings-offline-model.png');
  await shoot(here + 'settings4.html?screen=credits', SETTINGS_CSS, 'settings-credits.png');
  await shoot(here + 'glyphs.html', null, 'glyphs.png');
  const setups = [['phone', 1, 'checklist-phone-use.png'], ['first-run', 1, 'checklist-first-run.png']];
  for (const [name, i, out] of setups) {
    const f = path.join(__dirname, `${name}-${i}.html`);
    fs.writeFileSync(f, render(lists[name], lists[name].states[i]));
    await shoot('file://' + f, SETUP_CSS, out);
  }
  await browser.close();
})();
