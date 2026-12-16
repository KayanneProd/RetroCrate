// Renders every mockup to PNG at the AYN Thor main screen's 1920×1080 (960×540 dp at 2×).
// Usage: node design/mockups/render.js [outDir]
const { chromium } = require("playwright");
const fs = require("fs"), path = require("path");
(async () => {
  const dir = __dirname, out = path.resolve(process.argv[2] || path.join(dir, "renders"));
  fs.mkdirSync(out, { recursive: true });
  const proxy = process.env.HTTPS_PROXY ? { server: process.env.HTTPS_PROXY } : undefined;
  const browser = await chromium.launch({ proxy });
  const page = await browser.newPage({ viewport: { width: 960, height: 540 }, deviceScaleFactor: 2, ignoreHTTPSErrors: true });
  const only = process.argv[3];
  for (const f of fs.readdirSync(dir).filter(f => /^\d\d-.*\.html$/.test(f) && (!only || f.includes(only)))) {
    await page.goto("file://" + path.join(dir, f), { waitUntil: "networkidle" });
    await page.evaluate(() => document.fonts.ready);
    await page.screenshot({ path: path.join(out, f.replace(".html", ".png")) });
    console.log("rendered", f);
  }
  await browser.close();
})();
