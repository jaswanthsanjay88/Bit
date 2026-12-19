const puppeteer = require('puppeteer-core');
(async () => {
  const browser = await puppeteer.launch({ executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe', headless: 'new', args: ['--no-sandbox','--disable-extensions'] });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 900 });
  await page.emulateMediaFeatures([{ name: 'prefers-reduced-motion', value: 'no-preference' }]);
  page.on('pageerror', (e) => console.log('[pageerror]', e.message));
  await page.goto('http://localhost:3000/', { waitUntil: 'networkidle0' });
  for (const t of [300, 800, 1500, 2500, 4000, 6000]) {
    await new Promise(r => setTimeout(r, t === 300 ? 300 : t - (t===800?300:t===1500?800:t===2500?1500:t===4000?2500:4000)));
    const s = await page.evaluate(() => {
      const root = document.querySelector('.bit-intro-container');
      return {
        t: Date.now() % 100000,
        intro: !!root,
        seen: (() => { try { return sessionStorage.getItem('bit-intro-seen'); } catch { return 'ERR'; } })(),
        bodyText: (document.body.innerText || '').length,
        overflow: document.documentElement.style.overflow,
      };
    });
    console.log(JSON.stringify(s));
  }
  await browser.close();
})();