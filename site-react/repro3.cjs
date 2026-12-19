const puppeteer = require('puppeteer-core');

(async () => {
  const browser = await puppeteer.launch({
    executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe',
    headless: 'new',
    args: ['--no-sandbox', '--disable-extensions'],
  });
  const page = await browser.newPage();
  await page.setViewport({ width: 1440, height: 900 });
  await page.emulateMediaFeatures([{ name: 'prefers-reduced-motion', value: 'no-preference' }]);

  const logs = [];
  page.on('console', (m) => { if (m.type() === 'error' || m.type() === 'warning') logs.push(`[${m.type()}] ${m.text()}`); });
  page.on('pageerror', (e) => logs.push(`[pageerror] ${e.message}`));

  await page.goto('http://localhost:3000/', { waitUntil: 'networkidle0' });

  const sample = async (label) => {
    const s = await page.evaluate(() => {
      const root = document.querySelector('.bit-intro-container');
      if (!root) return { intro: false };
      const curtain = root.children[0];
      const bot = root.children[1];
      const story = root.children[2];
      const skip = root.querySelector('button');
      return {
        intro: true,
        htmlOverflow: document.documentElement.style.overflow,
        curtainClip: curtain ? curtain.style.clipPath : null,
        botTransform: bot ? bot.style.transform : null,
        botOpacity: bot ? getComputedStyle(bot).opacity : null,
        storySpans: story ? Array.from(story.querySelectorAll('span')).map((sp) => getComputedStyle(sp).transform) : [],
        skipOpacity: skip ? getComputedStyle(skip).opacity : null,
        skipText: skip ? skip.textContent : null,
      };
    });
    console.log(`\n=== ${label} ===\n${JSON.stringify(s, null, 2)}`);
  };

  await new Promise((r) => setTimeout(r, 400));
  await sample('400ms');
  await new Promise((r) => setTimeout(r, 2000));
  await sample('2400ms');
  await new Promise((r) => setTimeout(r, 3000));
  await sample('5400ms');

  // Test skip
  await page.evaluate(() => {
    const btn = document.querySelector('.bit-intro-container button');
    if (btn) btn.click();
  });
  await new Promise((r) => setTimeout(r, 400));
  await sample('after-skip');

  console.log('\nLOGS:\n' + logs.join('\n'));
  await browser.close();
})();