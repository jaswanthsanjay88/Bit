const puppeteer = require('puppeteer-core');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function run(label, { seen, reduced }) {
  const browser = await puppeteer.launch({ executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe', headless: 'new', args: ['--no-sandbox','--disable-extensions'] });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 900 });
  if (reduced) await page.emulateMediaFeatures([{ name: 'prefers-reduced-motion', value: 'reduce' }]);
  // clear seen BEFORE any script runs
  await page.evaluateOnNewDocument(() => sessionStorage.clear());
  const errors = [];
  page.on('pageerror', (e) => errors.push('[pageerror] ' + e.message));
  page.on('console', (m) => { if (m.type() === 'error') errors.push('[console] ' + m.text()); });
  await page.goto('http://localhost:3000/', { waitUntil: 'networkidle0' });
  if (seen === 'no') await page.evaluate(() => sessionStorage.setItem('bit-intro-seen','1'));
  await sleep(1200);
  const state = await page.evaluate(() => ({
    intro: !!document.querySelector('.bit-intro-container'),
    seen: (() => { try { return sessionStorage.getItem('bit-intro-seen'); } catch { return null; } })(),
    bodyText: (document.body.innerText||'').length,
  }));
  console.log(`\n### ${label} ###`, JSON.stringify(state));
  console.log('errors:', errors.length ? errors.slice(0,4) : 'none');
  await browser.close();
}

(async () => {
  await run('INTRO ON (fresh seen)', { seen: 'yes' });
  await run('INTRO OFF (seen preset)', { seen: 'no' });
})();