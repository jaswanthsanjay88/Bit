const puppeteer = require('puppeteer-core');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

(async () => {
  const browser = await puppeteer.launch({ executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe', headless: 'new', args: ['--no-sandbox','--disable-extensions'] });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 900 });
  await page.emulateMediaFeatures([{ name: 'prefers-reduced-motion', value: 'no-preference' }]);
  // Stub gsap so the timeline is created but NEVER advances/finishes (simulates broken animation JS after mount).
  await page.evaluateOnNewDocument(() => {
    window.__gsapStubbed = false;
  });
  // Intercept the gsap module and replace timeline with a never-finishing no-op that still records the ref.
  await page.setRequestInterception(true);
  page.on('request', (req) => {
    if (req.url().includes('gsap')) {
      req.respond({
        status: 200,
        contentType: 'application/javascript',
        body: `export default { context: (fn) => { fn(); return { revert(){} }; }, set(){}, timeline() { return { to(){return this}, from(){return this}, add(){return this}, addLabel(){return this}, timeScale(){}, kill(){} }; } };`
      });
    } else req.continue();
  });
  const errors = [];
  page.on('pageerror', (e) => errors.push('[pageerror] ' + e.message));
  page.on('console', (m) => { if (m.type() === 'error') errors.push('[console] ' + m.text()); });
  await page.goto('http://localhost:3000/', { waitUntil: 'domcontentloaded' });
  await page.evaluate(() => sessionStorage.clear());

  const snap = () => page.evaluate(() => {
    const root = document.querySelector('.bit-intro-container');
    if (!root) return { intro: false, bodyText: (document.body.innerText||'').length };
    const cs = getComputedStyle(root);
    return { intro: true, opacity: cs.opacity, visibility: cs.visibility, pointerEvents: cs.pointerEvents, overflow: document.documentElement.style.overflow };
  });

  console.log('1500ms', JSON.stringify(await snap()));
  await sleep(14000); // ~15.5s total, well past 9s
  console.log('16000ms', JSON.stringify(await snap()));
  console.log('errors:', errors.length ? errors : 'none');
  await browser.close();
})();