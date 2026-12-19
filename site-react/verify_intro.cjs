const puppeteer = require('puppeteer-core');

async function scenario(name, { reduced, disableJs, delaySample = 2500 }) {
  const browser = await puppeteer.launch({
    executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe',
    headless: 'new',
    args: ['--no-sandbox', '--disable-extensions'],
  });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 900 });
  if (reduced) await page.emulateMediaFeatures([{ name: 'prefers-reduced-motion', value: 'reduce' }]);
  if (disableJs) await page.setJavaScriptEnabled(false);

  const logs = [];
  page.on('pageerror', (e) => logs.push('[pageerror] ' + e.message));
  page.on('console', (m) => { if (m.type() === 'error') logs.push('[console] ' + m.text()); });

  if (disableJs) {
    await page.goto('http://localhost:3000/', { waitUntil: 'networkidle2' }).catch(() => {});
  } else {
    await page.goto('http://localhost:3000/', { waitUntil: 'networkidle0' });
  }
  await new Promise((r) => setTimeout(r, delaySample));

  const state = await page.evaluate(() => {
    const root = document.querySelector('.bit-intro-container');
    if (!root) return { intro: false, bodyText: (document.body.innerText || '').length };
    const curtain = root.children[0];
    const bot = root.children[1];
    const skip = root.querySelector('button');
    return {
      intro: true,
      curtainOpacity: getComputedStyle(root).opacity,
      curtainVisibility: getComputedStyle(root).visibility,
      curtainClip: curtain ? curtain.style.clipPath : null,
      curtainBg: curtain ? getComputedStyle(curtain).backgroundColor : null,
      botOpacity: bot ? getComputedStyle(bot).opacity : null,
      overflow: document.documentElement.style.overflow,
      skipExists: !!skip,
    };
  });
  console.log(`\n##### ${name} #####`);
  console.log(JSON.stringify(state));
  if (!disableJs && state.intro && state.skipExists) {
    await page.evaluate(() => document.querySelector('.bit-intro-container button')?.click());
    await new Promise((r) => setTimeout(r, 500));
    const after = await page.evaluate(() => ({
      intro: !!document.querySelector('.bit-intro-container'),
      overflow: document.documentElement.style.overflow,
      bodyText: (document.body.innerText || '').length,
    }));
    console.log('after Skip:', JSON.stringify(after));
  }
  if (logs.length) console.log('ERRORS:', logs.join('\n'));
  else console.log('no console errors');
  await browser.close();
}

(async () => {
  await scenario('NORMAL (no reduced motion, JS on)', { reduced: false, delaySample: 3000 });
  await scenario('REDUCED MOTION', { reduced: true, delaySample: 2500 });
  await scenario('REDUCED MOTION + later check', { reduced: true, delaySample: 4000 });
  await scenario('JS DISABLED (failsafe, sample 3s)', { disableJs: true, delaySample: 3000 });
  await scenario('JS DISABLED (failsafe, sample 10s)', { disableJs: true, delaySample: 10000 });
})();