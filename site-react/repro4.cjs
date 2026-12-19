const puppeteer = require('puppeteer-core');
(async () => {
  const browser = await puppeteer.launch({ executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe', headless: 'new', args: ['--no-sandbox','--disable-extensions'] });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 900 });
  await page.emulateMediaFeatures([{ name: 'prefers-reduced-motion', value: 'no-preference' }]);
  const logs = [];
  page.on('console', (m) => { if (m.type() === 'error') logs.push(m.text()); });
  // Pre-set seen so BitIntro never mounts
  await page.goto('http://localhost:3000/', { waitUntil: 'networkidle0' });
  await page.evaluate(() => { sessionStorage.setItem('bit-intro-seen','1'); window.location.reload(); });
  await page.waitForNavigation({ waitUntil: 'networkidle0' }).catch(()=>{});
  await new Promise(r => setTimeout(r, 1500));
  console.log('Errors with BitIntro NOT mounted:', logs.length);
  logs.slice(0,6).forEach(l=>console.log(' -', l));
  await browser.close();
})();