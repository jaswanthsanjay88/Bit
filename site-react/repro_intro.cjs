const puppeteer = require('puppeteer-core');

(async () => {
  const browser = await puppeteer.launch({
    executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe',
    headless: 'new',
    args: ['--no-sandbox', '--disable-extensions'],
  });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 900 });

  const logs = [];
  page.on('console', (m) => logs.push(`[console.${m.type()}] ${m.text()}`));
  page.on('pageerror', (e) => logs.push(`[pageerror] ${e.message}\n${e.stack}`));
  page.on('requestfailed', (r) => logs.push(`[reqfail] ${r.url()} :: ${r.failure()?.errorText}`));

  await page.goto('http://localhost:3000/', { waitUntil: 'networkidle0' });

  const sample = async (label) => {
    const s = await page.evaluate(() => {
      const cur = document.querySelector('[aria-hidden="true"]');
      const curtain = document.querySelector('div[aria-hidden]');
      const bot = Array.from(document.querySelectorAll('div')).find((d) => d.style?.position === 'fixed' && d.style?.left === '50%');
      const rows = Array.from(document.querySelectorAll('span')).filter((sp) => sp.textContent?.includes('This website was made'));
      const tl = window.__bitTL;
      return {
        url: location.pathname,
        htmlOverflow: document.documentElement.style.overflow,
        curtainClip: curtain ? curtain.style.clipPath : null,
        curtainBg: curtain ? getComputedStyle(curtain).backgroundColor : null,
        botTransform: bot ? bot.style.transform : null,
        botOpacity: bot ? getComputedStyle(bot).opacity : null,
        lineTransforms: rows.map((r) => getComputedStyle(r).transform),
        bodyClass: document.body.className.slice(0, 120),
      };
    });
    console.log(`\n=== ${label} ===\n${JSON.stringify(s, null, 2)}`);
  };

  await new Promise((r) => setTimeout(r, 300));
  await sample('300ms');
  await new Promise((r) => setTimeout(r, 1500));
  await sample('1800ms');
  await new Promise((r) => setTimeout(r, 1500));
  await sample('3300ms');

  console.log('\n\n===== LOGS =====');
  logs.forEach((l) => console.log(l));
  await browser.close();
})();