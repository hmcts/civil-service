/*
 * CFTD-109 multiparty PoC: the same journeys as walkthrough.cjs, over HTTP, for a machine without the memory to run a
 * browser beside the local stack. It sends what the browser would: the user's IDAM token in ExUI's __auth__ cookie to
 * the service's screens, and ExUI's own data-store calls (the case view, with its tabs, events and history) to check
 * what ExUI would show. ExUI's client-side redirect for ext: events is the one step only the browser run covers.
 *
 * Start the stack first (see ../README.md, "Running it locally"), then: node walkthrough-http.cjs
 */
const SERVICE = 'http://localhost:4000';
const DATA_STORE = 'http://localhost:4452';
const IDAM = 'http://localhost:5062';
const S2S = 'http://localhost:8489';
const PILE_UP = '1800000000000026';
const ARCHITECT_CHAIN = '1800000000000034';

const results = [];

function check(condition, message, detail) {
  if (!condition) {
    throw new Error('FAILED: ' + message + (detail ? '\n' + detail : ''));
  }
  results.push(message);
  console.log('ok - ' + message);
}

async function signIn(email) {
  const response = await fetch(IDAM + '/o/token', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ grant_type: 'password', username: email, password: 'password',
      client_id: 'xuiwebapp', client_secret: 'secret', scope: 'openid profile roles' }),
  });
  const token = (await response.json()).access_token;
  const userInfo = await (await fetch(IDAM + '/o/userinfo', { headers: { Authorization: 'Bearer ' + token } })).json();
  return { email, token, uid: userInfo.uid };
}

/** A page of the service's screens, as the browser ExUI sent there would ask for it. */
async function screen(user, path, form) {
  const response = await fetch(SERVICE + path, {
    method: form ? 'POST' : 'GET',
    redirect: 'manual',
    headers: Object.assign({ Cookie: '__auth__=' + user.token },
      form ? { 'Content-Type': 'application/x-www-form-urlencoded' } : {}),
    body: form ? new URLSearchParams(form) : undefined,
  });
  return { status: response.status, location: response.headers.get('location'), text: await response.text() };
}

/** What ExUI's backend gets from data-store for the case page: tabs, events and history. */
async function caseView(user, reference) {
  const s2s = await (await fetch(S2S + '/lease', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ microservice: 'xui_webapp' }),
  })).text();
  const response = await fetch(DATA_STORE + '/internal/cases/' + reference, {
    headers: {
      Authorization: 'Bearer ' + user.token, ServiceAuthorization: 'Bearer ' + s2s, experimental: 'true',
      Accept: 'application/vnd.uk.gov.hmcts.ccd-data-store-api.ui-case-view.v2+json',
    },
  });
  return response.json();
}

function tabField(view, tab, field) {
  const found = (view.tabs || []).find(t => t.label === tab);
  const item = found && found.fields.find(f => f.id === field);
  return item ? String(item.value) : '';
}

function history(view) {
  return (view.events || []).map(e => e.event_name || e.event_id);
}

/** The option values the respond form offers, keyed by the client's name. */
function clients(html) {
  const ids = {};
  for (const match of html.matchAll(/<legend[^>]*>([^<]+?) <span[\s\S]*?name="defendant" value="([^"]+)"/g)) {
    ids[match[1].trim()] = match[2];
  }
  return ids;
}

(async () => {
  // 1. Aldgate (14 of 22 drivers) sees its own view of the case in ExUI's "Parties and claims" tab.
  const aldgate = await signIn('mp.aldgate@example.com');
  const aldgateView = await caseView(aldgate, PILE_UP);
  check((aldgateView.triggers || []).some(t => t.id === 'ext:mpRespond'), 'ExUI offers Aldgate "Respond for parties"');
  const aldgateTab = tabField(aldgateView, 'Parties and claims', 'mpPartiesSummary');
  check(aldgateTab.includes('### Claim 2') && aldgateTab.includes('Driver 06 | Defendant | Response due'),
    'Aldgate\'s tab shows both claims, with each party\'s step', aldgateTab.slice(0, 400));

  // 2. ExUI sends ext:mpRespond to the service, which checks the user and opens the respond screen.
  const landing = await screen(aldgate, '/multiparty/cases/' + PILE_UP + '/event/ext:mpRespond?expected_sub=' + aldgate.uid);
  check(landing.status === 303 && landing.location.endsWith('/claims/1/respond'),
    'the ext:mpRespond landing goes to the respond screen', JSON.stringify(landing.location));
  const wrongUser = await screen(aldgate, '/multiparty/cases/' + PILE_UP + '/event/ext:mpRespond?expected_sub=someone-else');
  check(wrongUser.status === 403, 'a landing meant for another user is refused');

  // 3. Different responses for two clients in one submission, through data-store.
  const form = await screen(aldgate, '/multiparty/cases/' + PILE_UP + '/claims/1/respond');
  const ids = clients(form.text);
  check(Object.keys(ids).length === 9, 'the respond screen lists the 9 clients who can respond', Object.keys(ids).join(', '));
  const submitted = await screen(aldgate, '/multiparty/cases/' + PILE_UP + '/claims/1/respond', [
    ['defendant', ids['Driver 06']], ['response-' + ids['Driver 06'], 'FULL_DEFENCE'],
    ['defendant', ids['Driver 07']], ['response-' + ids['Driver 07'], 'PART_ADMISSION'],
    ['amount-' + ids['Driver 07'], '750.00'],
  ]);
  check(submitted.status === 303 && submitted.location.includes('done='), 'CCD accepts the submission',
    submitted.status + ' ' + submitted.text.replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').slice(0, 300));

  // 4. CCD recorded the event and ExUI shows the new steps.
  const afterRespond = await caseView(aldgate, PILE_UP);
  check(history(afterRespond).some(name => /Respond for parties|ext:mpRespond/.test(name)),
    'the case history shows "Respond for parties"', history(afterRespond).join(', '));
  const tabAfter = tabField(afterRespond, 'Parties and claims', 'mpPartiesSummary');
  check(tabAfter.includes('Driver 06 | Defendant | Claimant to decide')
    && tabAfter.includes('Driver 07 | Defendant | Claimant to decide')
    && tabAfter.includes('Driver 08 | Defendant | Response due'), 'only the two clients moved');
  check(afterRespond.state && afterRespond.state.id === 'AWAITING_RESPONDENT_ACKNOWLEDGEMENT',
    'the derived CCD state stays at the least advanced step, as others still owe a response',
    JSON.stringify(afterRespond.state));

  // 5. Bramley (5 other drivers) sees different content, and cannot respond for Aldgate's client.
  const bramley = await signIn('mp.bramley@example.com');
  const bramleyTab = tabField(await caseView(bramley, PILE_UP), 'Parties and claims', 'mpPartiesSummary');
  check(bramleyTab !== tabAfter && bramleyTab.includes('Driver 04 | Defendant |  |'),
    'Bramley sees only the outline of claim 2, which it is not on', bramleyTab.slice(-400));
  const refused = await screen(bramley, '/multiparty/cases/' + PILE_UP + '/claims/1/respond', [
    ['defendant', ids['Driver 09']], ['response-' + ids['Driver 09'], 'FULL_DEFENCE'],
  ]);
  check(refused.status === 400 && refused.text.includes('You do not act for Driver 09 on claim 1'),
    'a submission for another firm\'s client comes back from CCD refused, with the policy\'s reason',
    refused.status + ' ' + refused.text.replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').slice(0, 300));

  // 6. The claimant's firm decides on each defendant separately.
  const cartwright = await signIn('mp.cartwright@example.com');
  const decideLanding = await screen(cartwright, '/multiparty/cases/' + PILE_UP + '/event/ext:mpDecide?expected_sub=' + cartwright.uid);
  check(decideLanding.location && decideLanding.location.endsWith('/claims/1/decide'), 'ext:mpDecide lands on the decide screen');
  const decideForm = await screen(cartwright, '/multiparty/cases/' + PILE_UP + '/claims/1/decide');
  const decision = name => decideForm.text.match(new RegExp('for="x-([^"]+)">' + name + ':'))[1];
  const claimant = decideForm.text.match(/name="claimant" value="([^"]+)"/)[1];
  const decided = await screen(cartwright, '/multiparty/cases/' + PILE_UP + '/claims/1/decide', [
    ['claimant', claimant],
    ['decision-' + decision('Driver 01'), 'PROCEED'],
    ['decision-' + decision('Driver 02'), 'NOT_PROCEED'],
    ['decision-' + decision('Driver 07'), 'REJECT_ADMISSION'],
  ]);
  check(decided.status === 303, 'CCD accepts the decisions', decided.status + ' ' + decided.text.slice(0, 300));
  const afterDecide = tabField(await caseView(cartwright, PILE_UP), 'Parties and claims', 'mpPartiesSummary');
  check(afterDecide.includes('Driver 01 | Defendant | Proceeding') && afterDecide.includes('Driver 02 | Defendant | Ended')
    && afterDecide.includes('Driver 07 | Defendant | Proceeding')
    && afterDecide.includes('Driver 03 | Defendant | Claimant to decide'), 'each decision moved only its defendant');

  // 7. The unrepresented defendant sees only where they stand, and responds.
  const citizen = await signIn('mp.driver22@example.com');
  const home = await fetch(SERVICE + '/multiparty/citizen/cases/' + PILE_UP,
    { headers: { Authorization: 'Bearer ' + citizen.token } }).then(r => r.text());
  check(home.includes('Morgan Hale v you') && home.includes('Respond to the claim') && !home.includes('Driver 01'),
    'the citizen sees only their own position');
  const citizenResponse = await fetch(SERVICE + '/multiparty/citizen/cases/' + PILE_UP + '/claims/1/respond', {
    method: 'POST', redirect: 'manual',
    headers: { Authorization: 'Bearer ' + citizen.token, 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ response: 'PART_ADMISSION', amount: '300' }),
  });
  check(citizenResponse.status === 303, 'CCD accepts the citizen\'s response', String(citizenResponse.status));
  const citizenAfter = await fetch(SERVICE + '/multiparty/citizen/cases/' + PILE_UP,
    { headers: { Authorization: 'Bearer ' + citizen.token } }).then(r => r.text());
  check(citizenAfter.includes('You responded on') && citizenAfter.includes('part admission'),
    'the citizen\'s page now shows their response');

  // 8. The architect chain: the builder's firm sees all four claims and how they relate.
  const brennan = await signIn('mp.brennan@example.com');
  const chainTab = tabField(await caseView(brennan, ARCHITECT_CHAIN), 'Parties and claims', 'mpPartiesSummary');
  check(chainTab.includes('### Claim 4 (counterclaim)'), 'the builder\'s firm sees the counterclaim in ExUI');
  const overview = await screen(brennan, '/multiparty/cases/' + ARCHITECT_CHAIN);
  check(overview.text.includes('Counterclaim brought in claim 3'), 'the overview shows where each claim came from');

  console.log('\n' + results.length + ' checks passed');
})().catch(error => {
  console.error(error.message);
  process.exit(1);
});
