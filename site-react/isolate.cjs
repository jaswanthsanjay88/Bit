const puppeteer = require('puppeteer-core');
(async () => {
  const browser = await puppeteer.launch({ executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe', headless: 'new', args: ['--no-sandbox','--disable-extensions'] });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 900 });
  await page.emulateMediaFeatures([{ name: 'prefers-reduced-motion', value: 'no-preference' }]);
  // capture stack trace via puppeteer's console location not available; instead, hide BitIntro to isolate
  await page.goto('http://localhost:3000/', { waitUntil: 'domcontentloaded' });
  await page.evaluate(() => sessionStorage.setItem('bit-intro-seen','1'));
  await new Promise(r => setTimeout(r, 500));
  // force remount to see if errors tied to livebitbot
  const count = await page.evaluate(() => document.querySelectorAll('circle').length);
  console.log('circles in DOM:', count);
  // Check if any livebitbot is present
  const hasLive = await page.evaluate(() => !!document.querySelector('[aria-label^="BIT Bot"]'));
  console.log('LiveBitBot present:', hasLive);
  await browser.close();
})();