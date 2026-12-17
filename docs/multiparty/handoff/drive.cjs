// Drives the hand-off in a browser: Manage Cases -> the service's own page -> an action saved as a CCD event.
const { chromium } = require(process.env.PW || 'playwright');

const [ref, user = 'hmcts.civil+organisation.1.solicitor.1@gmail.com', out = '.'] = process.argv.slice(2);

(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 1400, height: 1000 } });
  const log = m => console.log(`[${new Date().toISOString().slice(11, 19)}] ${m}`);
  page.on('framenavigated', f => { if (f === page.mainFrame()) { log('-> ' + f.url().slice(0, 160)); } });

  await page.goto(`http://localhost:3000/cases/case-details/${ref}`);
  await page.waitForSelector('#username, input[name=username]', { timeout: 60000 });
  await page.fill('#username, input[name=username]', user);
  await page.fill('#password, input[name=password]', 'password');
  await Promise.all([page.waitForNavigation(), page.click('input[type=submit], button[type=submit]')]);

  await page.waitForSelector('#next-step', { timeout: 120000 });
  const options = await page.$$eval('#next-step option', os => os.map(o => o.textContent.trim()));
  log('Next step options: ' + JSON.stringify(options));
  await page.screenshot({ path: `${out}/1-manage-cases.png` });

  await page.selectOption('#next-step', { label: 'Act on your claims' });
  await page.click('button[type=submit]:has-text("Go")');
  await page.waitForURL(/localhost:4000\/testing-support\/multiparty\/web\/cases\//, { timeout: 60000 });
  await page.waitForSelector('[data-action], .panel', { timeout: 60000 });
  log('Service page: ' + page.url());
  log('Headings: ' + JSON.stringify(await page.$$eval('h2, h3', hs => hs.map(h => h.textContent.trim()).slice(0, 8))));
  await page.screenshot({ path: `${out}/2-service-page.png`, fullPage: true });

  const actions = await page.$$eval('[data-action]', bs => bs.map(b => b.dataset.action));
  log('Actions offered: ' + JSON.stringify(actions));
  if (actions.length) {
    await page.click('[data-action]');
    await page.click('#f-go');
    await page.waitForSelector('#message .panel, #message .error', { timeout: 60000 });
    log('Message: ' + (await page.textContent('#message')).replace(/\s+/g, ' ').trim());
    await page.screenshot({ path: `${out}/3-after-action.png`, fullPage: true });
    await page.click('#message a');
    await page.waitForSelector('#next-step', { timeout: 120000 });
    const history = page.locator('[role=tab]:has-text("History"), .mat-tab-label:has-text("History")').first();
    if (await history.count()) {
      await history.click();
      await page.waitForTimeout(3000);
    }
    await page.screenshot({ path: `${out}/4-history.png`, fullPage: true });
    log('History rows: ' + JSON.stringify(await page.$$eval('ccd-event-log-table tbody tr', rs => rs.map(r => r.textContent.replace(/\s+/g, ' ').trim()).slice(0, 5))));
  }
  await browser.close();
})().catch(e => { console.error('FAILED', e.message); process.exit(1); });
