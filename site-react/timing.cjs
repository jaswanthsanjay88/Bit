const puppeteer = require('puppeteer-core');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
(async () => {
  const browser = await puppeteer.launch({ executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe', headless: 'new', args: ['--no-sandbox','--disable-extensions'] });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 900 });
  await page.emulateMediaFeatures([{ name: 'prefers-reduced-motion', value: 'no-preference' }]);
  await page.goto('http://localhost:3000/', { waitUntil: 'domcontentloaded' });
  await page.evaluate(() => sessionStorage.clear());
  const marks = [300, 1000, 2000, 3000, 4000, 5000, 6000, 8000, 10000];
  let last = 0;
  for (const m of marks) { await sleep(m-last); last=m;
    const s = await page.evaluate(() => {
      const root = document.querySelector('.bit-intro-container');
      if (!root) return { intro:false, seen: (()=>{try{return sessionStorage.getItem('bit-intro-seen')}catch{return null}})() };
      const c = root.children[0];
      return { intro:true, clip: c?c.style.clipPath:null, overflow: document.documentElement.style.overflow, seen: (()=>{try{return sessionStorage.getItem('bit-intro-seen')}catch{return null}})() };
    });
    console.log(m, JSON.stringify(s));
  }
  await browser.close();
})();