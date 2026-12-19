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
  page.on('console', (m) => {
    if (m.type() === 'error' || m.type() === 'warning' || m.text().includes('BitIntro') || m.text().includes('circle') || m.text().includes('rect')) logs.push(`[${m.type()}] ${m.text()}`);
  });
  page.on('pageerror', (e) => logs.push(`[pageerror] ${e.message}`));

  await page.goto('http://localhost:3000/', { waitUntil: 'networkidle0' });
  await new Promise((r) => setTimeout(r, 500));

  const info = await page.evaluate(() => {
    const rm = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    // find the black curtain: fixed inset 0 black
    const all = Array.from(document.querySelectorAll('div')).filter((d) => {
      const s = getComputedStyle(d);
      return s.position === 'fixed' && d.style.zIndex === '9998';
    });
    const introRoot = Array.from(document.querySelectorAll('*')).filter((e) => e.className && String(e.className).includes('bit-intro-container'))[0];
    return {
      reducedMotion: rm,
      curtain9998: all.length,
      bitIntroContainer: !!introRoot,
      bitIntroChildren: introRoot ? introRoot.childElementCount : 0,
      sessionSeen: (() => { try { return sessionStorage.getItem('bit-intro-seen'); } catch { return 'ERR'; } })(),
      hasBlackCurtain: Array.from(document.querySelectorAll('div')).some((d) => getComputedStyle(d).backgroundColor === 'rgb(0, 0, 0)' && getComputedStyle(d).position === 'fixed'),
    };
  });
  console.log('INFO', JSON.stringify(info, null, 2));
  console.log('\nLOGS:\n' + logs.join('\n'));
  await browser.close();
})();