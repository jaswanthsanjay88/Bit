const puppeteer = require('puppeteer-core');
(async () => {
  const browser = await puppeteer.launch({ executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe', headless: 'new', args: ['--no-sandbox','--disable-extensions'] });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 900 });
  await page.emulateMediaFeatures([{ name: 'prefers-reduced-motion', value: 'no-preference' }]);
  page.on('pageerror', (e) => console.log('[pageerror]', e.message));
  await page.goto('http://localhost:3000/', { waitUntil: 'domcontentloaded' });
  await page.evaluate(() => sessionStorage.clear());
  const marks = [200, 600, 1200, 2000, 3000, 4500, 6500, 8000];
  let last = 0;
  for (const m of marks) {
    await new Promise(r => setTimeout(r, m - last));
    last = m;
    const s = await page.evaluate(() => {
      const root = document.querySelector('.bit-intro-container');
      if (!root) return { intro: false, seen: (() => { try { return sessionStorage.getItem('bit-intro-seen'); } catch { return null; } })(), bodyText: (document.body.innerText||'').length };
      const curtain = root.children[0];
      return { intro: true, seen: (() => { try { return sessionStorage.getItem('bit-intro-seen'); } catch { return null; } })(), clip: curtain ? curtain.style.clipPath : null, overflow: document.documentElement.style.overflow };
    });
    console.log(m + 'ms', JSON.stringify(s));
  }
  await browser.close();
})();