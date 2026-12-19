const puppeteer = require('puppeteer-core');
(async () => {
  const browser = await puppeteer.launch({ executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe', headless: 'new', args: ['--no-sandbox','--disable-extensions'] });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 900 });
  // Simulate BROKEN client JS (but allow the page to load statically): block the main bundle after load is hard.
  // Instead: emulate "gsap missing" by intercepting the gsap module URL to return empty.
  await page.setRequestInterception(true);
  page.on('request', (req) => {
    if (req.url().includes('gsap')) { req.abort(); return; }
    req.continue();
  });
  const logs = [];
  page.on('pageerror', (e) => logs.push('[pageerror] ' + e.message));
  page.on('console', (m) => { if (m.type()==='error') logs.push('[console] ' + m.text()); });
  await page.goto('http://localhost:3000/', { waitUntil: 'networkidle0' }).catch(e=>logs.push('goto '+e.message));
  await new Promise(r => setTimeout(r, 2500));
  const state = await page.evaluate(() => {
    const root = document.querySelector('.bit-intro-container');
    const cur = root && root.children[0];
    return {
      introRoot: !!root,
      curtainBg: cur ? getComputedStyle(cur).backgroundColor : null,
      overflow: document.documentElement.style.overflow,
      bodyTextVisible: (document.body.innerText||'').length,
    };
  });
  console.log('JS-broken state:', JSON.stringify(state));
  console.log('LOGS:', logs.slice(0,10).join('\n'));
  await browser.close();
})();