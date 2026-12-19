const puppeteer = require('puppeteer-core');
(async () => {
  const browser = await puppeteer.launch({ executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe', headless: 'new', args: ['--no-sandbox','--disable-extensions'] });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 900 });
  await page.emulateMediaFeatures([{ name: 'prefers-reduced-motion', value: 'no-preference' }]);
  page.on('pageerror', (e) => console.log('[pageerror]', e.message));
  page.on('console', (m) => { if (m.type() === 'error' || m.text().includes('BitIntro')) console.log(`[${m.type()}]`, m.text().slice(0,300)); });
  await page.goto('http://localhost:3000/', { waitUntil: 'domcontentloaded' });
  await page.evaluate(() => sessionStorage.clear());
  const marks = [100, 300, 700, 1200, 2000, 3500, 5500];
  let last = 0;
  for (const m of marks) {
    await new Promise(r => setTimeout(r, m - last));
    last = m;
    const s = await page.evaluate(() => {
      const root = document.querySelector('.bit-intro-container');
      return {
        intro: !!root,
        seen: (() => { try { return sessionStorage.getItem('bit-intro-seen'); } catch { return null; } })(),
        overflow: document.documentElement.style.overflow,
        bodyText: (document.body.innerText||'').length,
      };
    });
    console.log(m + 'ms', JSON.stringify(s));
  }
  await browser.close();
})();