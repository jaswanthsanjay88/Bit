const puppeteer = require('puppeteer-core');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

(async () => {
  const browser = await puppeteer.launch({ executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe', headless: 'new', args: ['--no-sandbox','--disable-extensions'] });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 900 });
  await page.emulateMediaFeatures([{ name: 'prefers-reduced-motion', value: 'no-preference' }]);
  await page.goto('http://localhost:3000/', { waitUntil: 'domcontentloaded' });
  await page.evaluate(() => sessionStorage.clear());
  const errors = [];
  page.on('pageerror', (e) => errors.push('[pageerror] ' + e.message));
  page.on('console', (m) => { if (m.type() === 'error') errors.push('[console] ' + m.text()); });

  const snap = () => page.evaluate(() => {
    const root = document.querySelector('.bit-intro-container');
    if (!root) return { intro: false, seen: (() => { try { return sessionStorage.getItem('bit-intro-seen'); } catch { return null; } })(), bodyText: (document.body.innerText||'').length, overflow: document.documentElement.style.overflow };
    const c = root.children[0], b = root.children[1], s = root.children[2];
    return {
      intro: true,
      rootOpacity: getComputedStyle(root).opacity,
      rootVis: getComputedStyle(root).visibility,
      curtainClip: c ? c.style.clipPath : null,
      curtainBg: c ? getComputedStyle(c).backgroundColor : null,
      botTransform: b ? b.style.transform : null,
      botOpacity: b ? getComputedStyle(b).opacity : null,
      story: s ? Array.from(s.querySelectorAll('span')).map((sp) => getComputedStyle(sp).transform) : [],
      skipOpacity: root.querySelector('button') ? getComputedStyle(root.querySelector('button')).opacity : null,
      overflow: document.documentElement.style.overflow,
    };
  });

  const marks = [400, 1500, 2500, 4000, 5500, 7000];
  let last = 0;
  for (const m of marks) { await sleep(m - last); last = m; console.log(m + 'ms', JSON.stringify(await snap())); }

  // skip
  await page.evaluate(() => document.querySelector('.bit-intro-container button')?.click());
  await sleep(500);
  console.log('after Skip', JSON.stringify(await snap()));
  console.log('pageerrors/errors:', errors.length ? errors : 'none');
  await browser.close();
})();