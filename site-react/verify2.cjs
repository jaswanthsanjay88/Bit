const puppeteer = require('puppeteer-core');

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function boot({ reduced, disableJs }) {
  const browser = await puppeteer.launch({
    executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe',
    headless: 'new',
    args: ['--no-sandbox', '--disable-extensions'],
  });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 900 });
  if (reduced) await page.emulateMediaFeatures([{ name: 'prefers-reduced-motion', value: 'reduce' }]);
  if (disableJs) await page.setJavaScriptEnabled(false);
  const errors = [];
  page.on('pageerror', (e) => errors.push('[pageerror] ' + e.message));
  page.on('console', (m) => { if (m.type() === 'error') errors.push('[console] ' + m.text()); });
  if (disableJs) await page.goto('http://localhost:3000/', { waitUntil: 'domcontentloaded' }).catch(() => {});
  else await page.goto('http://localhost:3000/', { waitUntil: 'networkidle0' });
  return { browser, page, errors };
}

const snap = (page) => page.evaluate(() => {
  const root = document.querySelector('.bit-intro-container');
  if (!root) return { intro: false, bodyText: (document.body.innerText || '').length, overflow: document.documentElement.style.overflow };
  const curtain = root.children[0];
  const bot = root.children[1];
  const story = root.children[2];
  const skip = root.querySelector('button');
  return {
    intro: true,
    rootOpacity: getComputedStyle(root).opacity,
    rootVisibility: getComputedStyle(root).visibility,
    rootPointer: getComputedStyle(root).pointerEvents,
    curtainClip: curtain ? curtain.style.clipPath : null,
    curtainBg: curtain ? getComputedStyle(curtain).backgroundColor : null,
    botTransform: bot ? bot.style.transform : null,
    botOpacity: bot ? getComputedStyle(bot).opacity : null,
    story: story ? Array.from(story.querySelectorAll('span')).map((s) => getComputedStyle(s).transform) : [],
    skipOpacity: skip ? getComputedStyle(skip).opacity : null,
    overflow: document.documentElement.style.overflow,
  };
});

(async () => {
  console.log('===== 1. NORMAL MOTION: full timeline over time =====');
  {
    const { browser, page, errors } = await boot({ reduced: false });
    await page.evaluate(() => sessionStorage.clear());
    const marks = [300, 1200, 2600, 4000, 5500, 7000];
    let last = 0;
    for (const m of marks) { await sleep(m - last); last = m; console.log(m + 'ms', JSON.stringify(await snap(page))); }
    // click Skip and verify clean unlock
    await page.evaluate(() => document.querySelector('.bit-intro-container button')?.click());
    await sleep(400);
    console.log('after Skip', JSON.stringify(await snap(page)));
    console.log('console errors:', errors.length ? errors : 'none');
    await browser.close();
  }

  console.log('\n===== 2. REDUCED MOTION =====');
  {
    const { browser, page, errors } = await boot({ reduced: true });
    await page.evaluate(() => sessionStorage.clear());
    await sleep(1500);
    console.log('1500ms', JSON.stringify(await snap(page)));
    await sleep(1500);
    console.log('3000ms', JSON.stringify(await snap(page)));
    console.log('console errors:', errors.length ? errors : 'none');
    await browser.close();
  }

  console.log('\n===== 3. JS DISABLED: failsafe must remove curtain after ~9s =====');
  {
    const { browser, page, errors } = await boot({ disableJs: true });
    await sleep(2500);
    console.log('2500ms', JSON.stringify(await snap(page)));
    await sleep(8000); // total ~10.5s
    console.log('10500ms', JSON.stringify(await snap(page)));
    console.log('console errors:', errors.length ? errors : 'none');
    await browser.close();
  }
})();