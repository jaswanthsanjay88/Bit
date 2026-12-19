const puppeteer = require('puppeteer-core');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function newPage({ reduced, disableJs, stubGsap }) {
  const browser = await puppeteer.launch({ executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe', headless: 'new', args: ['--no-sandbox','--disable-extensions'] });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 900 });
  if (reduced) await page.emulateMediaFeatures([{ name: 'prefers-reduced-motion', value: 'reduce' }]);
  if (stubGsap) {
    await page.setRequestInterception(true);
    page.on('request', (req) => {
      if (req.url().includes('gsap')) req.respond({ status: 200, contentType: 'application/javascript', body: `export default { context: (fn)=>{fn(); return {revert(){}};}, set(){}, timeline(){ return { to(){return this}, from(){return this}, add(){return this}, addLabel(){return this}, timeScale(){}, kill(){} }; } };` });
      else req.continue();
    });
  }
  const errors = [];
  page.on('pageerror', (e) => errors.push('[pageerror] ' + e.message));
  page.on('console', (m) => { if (m.type() === 'error') errors.push('[console] ' + m.text()); });
  if (disableJs) await page.setJavaScriptEnabled(false);
  await page.goto('http://localhost:3000/', { waitUntil: 'domcontentloaded' });
  await page.evaluate(() => sessionStorage.clear());
  return { browser, page, errors };
}
const snap = (page) => page.evaluate(() => {
  const root = document.querySelector('.bit-intro-container');
  if (!root) return { intro: false, bodyText: (document.body.innerText||'').length, overflow: document.documentElement.style.overflow };
  const c = root.children[0], b = root.children[1], s = root.children[2];
  return { intro: true, rootOpacity: getComputedStyle(root).opacity, rootVis: getComputedStyle(root).visibility, rootPE: getComputedStyle(root).pointerEvents, curtainClip: c?c.style.clipPath:null, botTransform: b?b.style.transform:null, story: s?Array.from(s.querySelectorAll('span')).map(sp=>getComputedStyle(sp).transform):[], overflow: document.documentElement.style.overflow };
});

(async () => {
  console.log('== NORMAL (gsap works) ==');
  {
    const { browser, page, errors } = await newPage({});
    const marks = [400, 1600, 2800, 4200, 6000, 8000];
    let last = 0;
    for (const m of marks) { await sleep(m-last); last=m; const s = await snap(page); console.log(m, JSON.stringify({intro:s.intro, story:s.story, clip:s.curtainClip, bot:s.botTransform, overflow:s.overflow, rootPE:s.rootPE})); }
    await page.evaluate(() => document.querySelector('.bit-intro-container button')?.click());
    await sleep(400);
    console.log('afterSkip', JSON.stringify(await snap(page)));
    console.log('errors', errors.length ? errors : 'none');
    await browser.close();
  }
  console.log('\n== REDUCED MOTION ==');
  {
    const { browser, page, errors } = await newPage({ reduced: true });
    await sleep(1200); console.log('1200', JSON.stringify(await snap(page)));
    await sleep(1500); console.log('2700', JSON.stringify(await snap(page)));
    console.log('errors', errors.length ? errors : 'none');
    await browser.close();
  }
  console.log('\n== GSAP BROKEN (failsafe + safety net) ==');
  {
    const { browser, page, errors } = await newPage({ stubGsap: true });
    await sleep(12000);
    console.log('12000', JSON.stringify(await snap(page)));
    console.log('errors', errors.length ? errors : 'none');
    await browser.close();
  }
})();