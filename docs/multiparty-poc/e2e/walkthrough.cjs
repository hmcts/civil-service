/*
 * CFTD-109 multiparty PoC: an end-to-end walkthrough against the local stack, as real users, through ExUI and the
 * service's own screens. Each step asserts what it shows and saves a screenshot.
 *
 * Start the stack first (see ../README.md, "Running it locally"), then:
 *   PLAYWRIGHT_CORE=/path/to/node_modules/playwright-core [CHROME_EXE=/path/to/chrome] node walkthrough.cjs <out-dir>
 */
const fs = require('fs');
const path = require('path');
const pw = require(process.env.PLAYWRIGHT_CORE || 'playwright-core');

const EXUI = 'http://localhost:3000';
const SERVICE = 'http://localhost:4000';
const IDAM = 'http://localhost:5062';
const PILE_UP = '1800000000000026';
const ARCHITECT_CHAIN = '1800000000000034';
const out = process.argv[2] || 'walkthrough';
fs.mkdirSync(out, { recursive: true });

let step = 0;
const results = [];

function check(condition, message) {
  if (!condition) {
    throw new Error('FAILED: ' + message);
  }
  results.push('ok - ' + message);
  console.log('ok - ' + message);
}

async function shot(page, name) {
  step += 1;
  const file = path.join(out, String(step).padStart(2, '0') + '-' + name + '.png');
  await page.screenshot({ path: file, fullPage: true });
}

async function signIn(browser, email) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 } });
  // a local stack can be slow to answer, especially the IDAM simulator's first page
  context.setDefaultTimeout(120000);
  context.setDefaultNavigationTimeout(120000);
  const page = await context.newPage();
  await page.goto(EXUI);
  await page.waitForSelector('#username', { timeout: 120000 });
  await page.fill('#username', email);
  await page.fill('#password', 'password');
  await Promise.all([
    page.waitForURL(url => url.toString().startsWith(EXUI), { timeout: 120000 }),
    page.click('[type=submit]'),
  ]);
  await page.waitForLoadState('networkidle');
  return { context, page };
}

async function openCase(page, reference) {
  await page.goto(EXUI + '/cases/case-details/' + reference);
  await page.waitForSelector('text=Parties and claims', { timeout: 120000 });
}

async function openTab(page, label) {
  await page.getByRole('tab', { name: label }).click();
  await page.waitForTimeout(1500);
}

async function startEvent(page, eventName) {
  await page.selectOption('#next-step', { label: eventName });
  await Promise.all([
    page.waitForURL(url => url.toString().startsWith(SERVICE), { timeout: 120000 }),
    page.click('button:has-text("Go")'),
  ]);
  await page.waitForLoadState('networkidle');
}

/** A user's IDAM token, from the IDAM simulator's password grant (cftlib's /loginUser is not there in process mode). */
async function token(email) {
  const response = await fetch(IDAM + '/o/token', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ grant_type: 'password', username: email, password: 'password',
      client_id: 'xuiwebapp', client_secret: 'secret', scope: 'openid profile roles' }),
  });
  return (await response.json()).access_token;
}

(async () => {
  const browser = await pw.chromium.launch(process.env.CHROME_EXE ? { executablePath: process.env.CHROME_EXE } : {});
  try {
    // 1. A firm acting for 14 defendants opens the case in ExUI and sees its own view of the parties.
    const aldgate = await signIn(browser, 'mp.aldgate@example.com');
    await openCase(aldgate.page, PILE_UP);
    await openTab(aldgate.page, 'Parties and claims');
    const aldgateTab = await aldgate.page.textContent('body');
    check(aldgateTab.includes('Claim 2') && aldgateTab.includes('Driver 04'), 'Aldgate sees both claims in ExUI');
    await shot(aldgate.page, 'exui-aldgate-parties-tab');

    // 2. ExUI sends "Respond for parties" to the service's own screen.
    await startEvent(aldgate.page, 'Respond for parties');
    check(aldgate.page.url().includes('/multiparty/cases/' + PILE_UP + '/claims/1/respond'),
      'ExUI redirects the ext:mpRespond event to the service screen');
    await shot(aldgate.page, 'respond-form');

    // 3. Different responses for two clients in one submission, through data-store.
    const ids = await aldgate.page.$$eval('input[name=defendant]', inputs => inputs.map(input => input.value));
    const names = await aldgate.page.$$eval('fieldset legend', legends => legends.map(l => l.textContent.trim()));
    const driver06 = ids[names.findIndex(name => name.startsWith('Driver 06'))];
    const driver07 = ids[names.findIndex(name => name.startsWith('Driver 07'))];
    await aldgate.page.check('#d-' + driver06);
    await aldgate.page.selectOption('#r-' + driver06, 'FULL_DEFENCE');
    await aldgate.page.check('#d-' + driver07);
    await aldgate.page.selectOption('#r-' + driver07, 'PART_ADMISSION');
    await aldgate.page.fill('#a-' + driver07, '750.00');
    await Promise.all([aldgate.page.waitForURL(/done=/), aldgate.page.click('button[type=submit]')]);
    const afterRespond = await aldgate.page.textContent('body');
    check(afterRespond.includes('Responses filed'), 'the submission is accepted');
    check(/Driver 06[\s\S]*?Claimant to decide/.test(afterRespond)
      && /Driver 07[\s\S]*?Claimant to decide/.test(afterRespond)
      && /Driver 08[\s\S]*?Response due/.test(afterRespond), 'only the two clients move');
    await shot(aldgate.page, 'after-responding');

    // 4. CCD recorded the event: it is in the case history in ExUI.
    await openCase(aldgate.page, PILE_UP);
    await openTab(aldgate.page, 'History');
    check((await aldgate.page.textContent('body')).includes('Respond for parties'),
      'the case history shows the ext:mpRespond event');
    await shot(aldgate.page, 'exui-history');

    // 5. Another firm on the same case sees different content and cannot act for Aldgate's client.
    const bramley = await signIn(browser, 'mp.bramley@example.com');
    await openCase(bramley.page, PILE_UP);
    await openTab(bramley.page, 'Parties and claims');
    const bramleyTab = await bramley.page.textContent('body');
    check(bramleyTab !== aldgateTab, 'Bramley sees different content from Aldgate');
    await shot(bramley.page, 'exui-bramley-parties-tab');
    await bramley.page.goto(SERVICE + '/multiparty/cases/' + PILE_UP + '/claims/1/respond');
    const refusal = await bramley.page.evaluate(async ([url, id]) => {
      const body = new URLSearchParams({ defendant: id, ['response-' + id]: 'FULL_DEFENCE' });
      const response = await fetch(url, { method: 'POST', body, credentials: 'include' });
      return { status: response.status, text: await response.text() };
    }, [SERVICE + '/multiparty/cases/' + PILE_UP + '/claims/1/respond', ids[names.findIndex(n => n.startsWith('Driver 09'))]]);
    check(refusal.status === 400 && refusal.text.includes('You do not act for Driver 09 on claim 1'),
      'a submission for another firm\'s client is refused with the policy\'s reason');

    // 6. The claimant's firm decides on each defendant separately.
    const cartwright = await signIn(browser, 'mp.cartwright@example.com');
    await openCase(cartwright.page, PILE_UP);
    await startEvent(cartwright.page, 'Decide on responses');
    check(cartwright.page.url().includes('/claims/1/decide'), 'ExUI redirects ext:mpDecide to the decide screen');
    await shot(cartwright.page, 'decide-form');
    const decideIds = await cartwright.page.$$eval('select[name^=decision-]',
      selects => selects.map(s => ({ name: s.name, label: s.labels[0].textContent.trim() })));
    const pick = prefix => decideIds.find(d => d.label.startsWith(prefix)).name;
    await cartwright.page.selectOption('select[name="' + pick('Driver 01') + '"]', 'PROCEED');
    await cartwright.page.selectOption('select[name="' + pick('Driver 02') + '"]', 'NOT_PROCEED');
    await cartwright.page.selectOption('select[name="' + pick('Driver 07') + '"]', 'REJECT_ADMISSION');
    await Promise.all([cartwright.page.waitForURL(/done=/), cartwright.page.click('button[type=submit]')]);
    const afterDecide = await cartwright.page.textContent('body');
    check(/Driver 01[\s\S]*?Proceeding/.test(afterDecide) && /Driver 02[\s\S]*?Ended/.test(afterDecide)
      && /Driver 07[\s\S]*?Proceeding/.test(afterDecide), 'each decision moves only its defendant');
    await shot(cartwright.page, 'after-deciding');

    // 7. The unrepresented defendant sees only where they stand, and responds.
    const citizen = await browser.newContext({
      viewport: { width: 1100, height: 900 },
      extraHTTPHeaders: { Authorization: 'Bearer ' + await token('mp.driver22@example.com') },
    });
    citizen.setDefaultTimeout(120000);
  citizen.setDefaultNavigationTimeout(120000);
  const citizenPage = await citizen.newPage();
    await citizenPage.goto(SERVICE + '/multiparty/citizen/cases/' + PILE_UP);
    const citizenHome = await citizenPage.textContent('body');
    check(citizenHome.includes('Morgan Hale v you') && citizenHome.includes('Respond to the claim')
      && !citizenHome.includes('Driver 01'), 'the citizen sees only their own position');
    await shot(citizenPage, 'citizen-home');
    await citizenPage.click('text=Respond to the claim');
    await citizenPage.check('#r-PART_ADMISSION');
    await citizenPage.fill('#amount', '300');
    await Promise.all([citizenPage.waitForURL(/done=/), citizenPage.click('button[type=submit]')]);
    const citizenAfter = await citizenPage.textContent('body');
    check(citizenAfter.includes('You have responded to the claim') && citizenAfter.includes('part admission'),
      'the citizen\'s response is recorded');
    await shot(citizenPage, 'citizen-responded');

    // 8. The architect chain: the builder's firm sees how the claims relate.
    const brennan = await signIn(browser, 'mp.brennan@example.com');
    await openCase(brennan.page, ARCHITECT_CHAIN);
    await openTab(brennan.page, 'Parties and claims');
    check((await brennan.page.textContent('body')).includes('Claim 4'), 'the builder\'s firm sees all four claims');
    await shot(brennan.page, 'exui-architect-chain');
    await startEvent(brennan.page, 'Respond for parties');
    await brennan.page.goto(SERVICE + '/multiparty/cases/' + ARCHITECT_CHAIN);
    check((await brennan.page.textContent('body')).includes('Counterclaim brought in claim 3'),
      'the overview shows the counterclaim in the chain');
    await shot(brennan.page, 'architect-chain-overview');
  } finally {
    fs.writeFileSync(path.join(out, 'results.txt'), results.join('\n') + '\n');
    await browser.close();
  }
})().catch(error => {
  console.error(error.message);
  process.exit(1);
});
