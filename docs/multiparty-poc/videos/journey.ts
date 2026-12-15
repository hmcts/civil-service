// The multiparty PoC's demo video (CFTD-109): Manage Case and the service's own screens on the local cftlib stack,
// as six users. Record it from the workspace root with the stack running (see ../README.md, "Running it locally"):
//
//   scripts/journey-video/record --check <this file>
//   scripts/journey-video/record <this file> --out <dir>
//
// The first set-up step puts the seeded cases back as the stack seeded them, from the snapshot that
// ../e2e/seeded-cases-snapshot.sh saves (run `save` once, after a fresh start of the stack).
import {
  type Action,
  type Chapter,
  type SignIn,
  all,
  click,
  defineJourney,
  expectText,
  goto,
  hook,
  idamSimulatorSignIn,
  pause,
  scrollTo,
  select,
  sh,
  choose,
  fill,
  xuiNextStep,
  xuiOpenCase,
  xuiWhoAmI,
} from 'journey-video';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const XUI = 'http://localhost:3000';
const SERVICE = 'http://localhost:4000';
/** The IDAM simulator XUI redirects to for sign-in. It ignores passwords. */
const IDAM = 'http://localhost:5062';
const PILE_UP = '1800000000000026';
const CHAIN = '1800000000000034';
const ONE_V_TWO = '1800000000000125';
const SNAPSHOT = join(dirname(fileURLToPath(import.meta.url)), '..', 'e2e', 'seeded-cases-snapshot.sh');

const firm = (email: string) => ({
  email,
  password: 'password',
  signIn: idamSimulatorSignIn(XUI, IDAM),
  whoAmI: xuiWhoAmI(),
});

/**
 * The citizen does not use Manage Case. On the local stack their IDAM session is set up directly: a token from the
 * IDAM simulator's password grant, in the cookie the screens read (ExuiSessionTokenFilter).
 */
const citizenSignIn: SignIn = Object.assign(
  async (run: Parameters<SignIn>[0], user: { email: string; password: string }) => {
    const response = await run.context.request.post(`${IDAM}/o/token`, {
      form: {
        grant_type: 'password',
        username: user.email,
        password: user.password,
        client_id: 'xuiwebapp',
        client_secret: 'secret',
        scope: 'openid profile roles',
      },
    });
    const token = ((await response.json()) as { access_token?: string }).access_token;
    if (!token) {
      throw new Error(`the IDAM simulator gave no token (${response.status()})`);
    }
    await run.context.addCookies([{ name: '__auth__', value: token, url: SERVICE }]);
  },
  { hosts: [IDAM] }
);

/** Dismisses Manage Case's cookie banner and Civil's payment notice, which push the case below the fold. */
const tidy: Action = async run => {
  const controls = [
    run.page.getByRole('button', { name: 'Reject analytics cookies', exact: true }),
    run.page.getByText('Hide message', { exact: true }),
  ];
  for (const control of controls) {
    if (await control.first().isVisible().catch(() => false)) {
      await control.first().click();
    }
  }
};

/** Long enough to read the caption: about 200 words a minute, and never under six seconds. */
const readingTime = (say: string): number => Math.max(6000, say.split(/\s+/).length * 280 + 1500);

/** Gives every beat without its own hold the time it takes to read its caption. */
const paced = (chapters: Chapter[]): Chapter[] =>
  chapters.map(chapter => ({
    ...chapter,
    beats: chapter.beats.map(beat => ({ hold: readingTime(beat.say), ...beat })),
  }));

const openCase = (reference: string, tab = 'Parties and claims'): Action =>
  all(xuiOpenCase(reference, { tab }), tidy, pause(600));

const openTab = (name: string): Action =>
  all(async run => {
    await run.page.getByRole('tab', { name }).click();
  }, pause(1200));

/** One client's block on the respond screen: a fieldset whose legend starts with their name. */
const client = (run: Parameters<Action>[0], name: string) =>
  run.page.locator('fieldset').filter({ has: run.page.locator('legend', { hasText: name }) });

const respondFor =
  (name: string, response: string, amount?: string): Action =>
  async run => {
    const block = client(run, name);
    await block.scrollIntoViewIfNeeded();
    await block.getByLabel('Include in this submission').check();
    await block.getByLabel('Response', { exact: true }).selectOption({ label: response });
    if (amount) {
      await block.getByLabel(/Amount admitted/).fill(amount);
    }
    await run.value(`${name}: ${response.toLowerCase()}${amount ? `, £${amount}` : ''}`);
    await run.pause(500);
  };

/** Remembers a client's party id from the respond screen, for the refused request later. */
const rememberPartyId =
  (name: string, variable: string): Action =>
  async run => {
    const id = await client(run, name).locator('input[name=defendant]').getAttribute('value');
    if (!id) {
      throw new Error(`No party id for ${name} on the respond screen`);
    }
    run.vars[variable] = id;
  };

const decide = (defendant: string, decision: string): Action =>
  select(new RegExp(`^${defendant}:`), decision, { valueLabel: defendant });

/**
 * A request the screens never offer: Bramley & Co's browser posts a response for Driver 09, Aldgate Legal's client,
 * to the respond screen, which submits it through data-store like any other.
 */
const respondForAnotherFirmsClient: Action = async run => {
  const id = run.vars.driver09;
  await run.value('A request naming Driver 09, Aldgate Legal’s client');
  await run.pause(800);
  await run.page.evaluate(partyId => {
    const form = document.createElement('form');
    form.method = 'post';
    form.action = location.pathname;
    for (const [name, value] of [
      ['defendant', partyId],
      [`response-${partyId}`, 'FULL_DEFENCE'],
    ]) {
      const input = document.createElement('input');
      input.type = 'hidden';
      input.name = name;
      input.value = value;
      form.append(input);
    }
    document.body.append(form);
    form.submit();
  }, id);
  await run.page.getByText('You do not act for Driver 09 on claim 1').first().waitFor({ timeout: 60_000 });
};

export default defineJourney({
  name: 'Civil multiparty PoC: parties and claims with their own states',
  output: 'cftd-109-multiparty-poc',
  stories: 'stories',
  baseUrls: { xui: XUI, service: SERVICE },
  sharedHosts: [IDAM],
  roles: {
    aldgate: firm('mp.aldgate@example.com'),
    brennan: firm('mp.brennan@example.com'),
    bramley: firm('mp.bramley@example.com'),
    defendantFirm: firm('mp.defendant@example.com'),
    claimantFirm: firm('mp.claimant@example.com'),
    cartwright: firm('mp.cartwright@example.com'),
    citizen: { email: 'mp.driver22@example.com', password: 'password', signIn: citizenSignIn, landing: 'about:blank' },
  },
  setUp: [
    hook('Putting the seeded cases back as the stack seeded them', async () => {
      await sh('bash', [SNAPSHOT, 'restore']);
    }),
    hook('Moving the response deadlines still running to 14 days from today', async () => {
      await sh('bash', [SNAPSHOT, 'move-deadlines', '14']);
    }),
  ],
  setUpCard: {
    title: 'The local stack',
    paragraphs: [
      'cftlib runs CCD, ExUI (Manage Case) and IDAM locally; civil-service runs on the decentralised runtime, with the PoC’s tables beside the case data.',
      'The cases and users are the PoC’s seeded ones. Firms sign in to Manage Case; the citizen’s screens are the service’s own.',
    ],
    caption: 'Restoring the seeded cases. Nothing is open in the browser yet.',
  },
  opening: {
    eyebrow: 'Civil multiparty PoC · CFTD-109',
    title: 'A case as a container of parties and claims, each with its own state',
    paragraphs: [
      'Today a Civil case has numbered parties (applicant 1 and 2, respondent 1 and 2), tops out at one claimant v two defendants, and goes to Caseman when two defendants respond differently.',
      'In the PoC, parties, claims and each party’s position on a claim are rows in civil-service’s own tables. Each position has its own step, the service decides who sees and does what, and Manage Case opens the service’s own screens.',
    ],
  },
  closing: {
    title: 'Each party moves on its own; the case stays online',
    paragraphs: [
      'Code, tests and write-ups: civil-service branch CFTD-109-multiparty-poc-jp, docs/multiparty-poc.',
      'Not shown: the data model, state model and migration notes (CFTD-110, 111, 114), caseworker and judicial access, and granting or ending representation, which the tests cover.',
    ],
  },
  notShown: 'which the PoC’s tests cover',
  coverage: {
    environment: 'Recorded on the local cftlib stack (ExUI, CCD data-store, IDAM simulator) with civil-service on the decentralised runtime.',
  },
  chapters: paced([
    {
      story: 'CFTD-112',
      beats: [
        {
          name: 'aldgateOpensCase',
          as: 'aldgate',
          card: 'A firm acting for 14 of 22 defendants',
          acs: ['AC01'],
          expectHeading: '1800-0000-0000-0026',
          say: 'Aldgate Legal opens the motorway pile-up in Manage Case. The “Parties and claims” tab is built by civil-service for whoever is signed in.',
          before: openCase(PILE_UP),
        },
        {
          name: 'manyParties',
          acs: ['AC02'],
          say: 'One table per claim, one row per party: 23 parties on claim 1, 3 on the contribution claim. Aldgate’s own clients are listed at the end.',
          do: scrollTo('text=You act for'),
        },
        {
          name: 'divergence',
          acs: ['AC03'],
          say: 'Every defendant has their own step on the claim: some are waiting for the claimant to decide, one is proceeding, the rest still have a response due.',
          before: scrollTo('text=Claim 1 (claim)'),
        },
        {
          name: 'respondScreen',
          card: 'Responding for several clients at once',
          acs: ['AC05'],
          expectHeading: 'Respond for your clients',
          say: '“Respond for parties” is an ext: event: Manage Case sends the browser to civil-service’s own screen. It lists only Aldgate’s clients whose response is due.',
          before: xuiNextStep('Respond for parties', 'Respond for your clients'),
          do: rememberPartyId('Driver 09', 'driver09'),
        },
        {
          name: 'chooseSubset',
          acs: ['AC06'],
          say: 'Aldgate files for two of its nine clients in one go, with a different response for each: a full defence for Driver 06, a part admission of £750 for Driver 07.',
          do: [
            respondFor('Driver 06', 'Full defence'),
            respondFor('Driver 07', 'Part admission', '750.00'),
            click('File responses'),
          ],
        },
        {
          name: 'afterFiling',
          acs: ['AC07'],
          expectHeading: 'Morgan Hale v Driver 01 and 21 others',
          say: 'The screen submitted the event through CCD data-store, whose handler in civil-service checked the policy and moved the two positions. Driver 08 and the rest have not moved.',
          before: expectText('body', 'Responses filed'),
        },
        {
          name: 'history',
          acs: ['AC08'],
          say: 'Back in Manage Case, CCD has recorded “Respond for parties” in the case history, like any other event.',
          before: [click('Back to the case in Manage Case'), openTab('History')],
        },
        {
          name: 'claimChain',
          as: 'brennan',
          card: 'Claims that bring in more claims',
          acs: ['AC04'],
          say: 'A second case: a homeowner sues an architect, who brings in the builder, who brings in the brick supplier, who counterclaims. The service’s overview shows how the four claims relate.',
          before: [openCase(CHAIN), goto(`${SERVICE}/multiparty/cases/${CHAIN}`)],
          expectHeading: 'Priya Shah v Ashby Design Partnership',
        },
      ],
    },
    {
      story: 'CFTD-115',
      beats: [
        {
          name: 'notAPartyToClaim1',
          acs: ['AC01'],
          say: 'Brennan LLP acts for the builder on claims 2, 3 and 4. On claim 1 it is not a party, so the policy shows who is on that claim but not their responses.',
          before: scrollTo('text=You are not a party to this claim'),
        },
        {
          name: 'bramleySeesDifferently',
          as: 'bramley',
          card: 'Another firm on the same case',
          acs: ['AC02'],
          expectHeading: '1800-0000-0000-0026',
          say: 'Bramley & Co opens the same pile-up. CCD only lets it in; the service builds a different tab, naming Bramley’s five clients.',
          before: [openCase(PILE_UP), scrollTo('text=You act for')],
        },
        {
          name: 'bramleyRespondScreen',
          acs: ['AC03'],
          expectHeading: 'Respond for your clients',
          say: 'Bramley’s respond screen lists only its own clients, Drivers 15 to 19.',
          before: xuiNextStep('Respond for parties', 'Respond for your clients'),
          do: respondForAnotherFirmsClient,
        },
        {
          name: 'refused',
          acs: ['AC04'],
          say: 'A request naming Aldgate’s client Driver 09 goes through data-store to the service’s handler, which refuses it with the policy’s reason. Nothing changes.',
        },
      ],
    },
    {
      story: 'CFTD-116',
      beats: [
        {
          name: 'oneVTwoCase',
          as: 'defendantFirm',
          card: 'Today’s 1v2 case, on the new model',
          acs: ['AC01'],
          expectHeading: '1800-0000-0000-0125',
          say: 'A one claimant v two defendants case in today’s shape, with one firm for both defendants. Today, different responses would send it to Caseman.',
          before: openCase(ONE_V_TWO),
        },
        {
          name: 'differentResponses',
          acs: ['AC02'],
          expectHeading: 'Respond for your clients',
          say: 'One screen, no “is the response the same for both?” question: Dana First gives a full defence, Eli Second admits £2,000.',
          before: xuiNextStep('Respond for parties', 'Respond for your clients'),
          do: [
            respondFor('Dana First', 'Full defence'),
            respondFor('Eli Second', 'Part admission', '2000.00'),
            click('File responses'),
          ],
        },
        {
          name: 'staysOnline',
          acs: ['AC03'],
          say: 'Each defendant is now at their own step with their own response. The case stays online: divergence is just positions at different steps.',
          before: expectText('body', 'Responses filed'),
        },
        {
          name: 'claimantDecides',
          as: 'claimantFirm',
          card: 'The claimant decides on each defendant',
          acs: ['AC04'],
          expectHeading: 'Decide on the defendants',
          say: 'The claimant’s firm decides on each defendant separately.',
          before: [openCase(ONE_V_TWO), xuiNextStep('Decide on responses', /Decide on the defendants/)],
          do: [decide('Dana First', 'Proceed'), decide('Eli Second', 'Accept admission'), click('Save decisions')],
        },
        {
          name: 'mixedDecisions',
          acs: ['AC05'],
          say: 'The claim proceeds against Dana First, and Eli Second’s part of it ends on the admission: a mix today’s journey can only handle offline.',
          before: expectText('body', 'Decisions saved'),
        },
        {
          name: 'sameScreensPileUp',
          as: 'cartwright',
          card: 'The same screens with 22 defendants',
          acs: ['AC06'],
          expectHeading: 'Decide on the defendants',
          say: 'The same screen and handler on the pile-up: Cartwright Solicitors proceeds against Driver 01, drops Driver 02 and rejects Driver 07’s part admission.',
          before: [openCase(PILE_UP), xuiNextStep('Decide on responses', /Decide on the defendants/)],
          do: [
            decide('Driver 01', 'Proceed'),
            decide('Driver 02', 'Not proceed'),
            decide('Driver 07', 'Reject admission'),
            click('Save decisions'),
          ],
        },
        {
          name: 'pileUpDecided',
          acs: ['AC07'],
          say: 'Each decision moved only its own defendant.',
          before: expectText('body', 'Decisions saved'),
        },
      ],
    },
    {
      story: 'CFTD-113',
      beats: [
        {
          name: 'citizenHome',
          as: 'citizen',
          card: 'An unrepresented defendant',
          acs: ['AC01'],
          expectHeading: 'Morgan Hale v you',
          say: 'Driver 22 has no representative. Their page is driven by their own position on the claim: where they stand and what to do next, not the whole case.',
          before: goto(`${SERVICE}/multiparty/citizen/cases/${PILE_UP}`),
        },
        {
          name: 'citizenRespond',
          acs: ['AC02'],
          expectHeading: 'How do you respond to the claim?',
          say: 'The response is one GOV.UK question.',
          before: click('Respond to the claim'),
          do: [choose('I owe some of it'), fill(/how much/, '300'), click('Submit response')],
        },
        {
          name: 'citizenResponded',
          acs: ['AC03'],
          expectHeading: 'You have responded to the claim',
          say: 'The same page code now shows Driver 22’s new step, and when the claimant has to decide.',
          before: expectText('body', 'You have responded to the claim'),
        },
        {
          name: 'onlyDriver22Moved',
          as: 'cartwright',
          acs: ['AC04'],
          expectHeading: '1800-0000-0000-0026',
          say: 'In Manage Case, the claimant’s firm sees Driver 22 waiting for its decision; Drivers 20 and 21 still have a response due.',
          before: openCase(PILE_UP),
        },
      ],
    },
  ]),
});
