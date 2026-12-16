// Video of the CFTD-109 multiparty proof of concept on a local cftlib stack: Manage Cases hands over to the page
// civil-service serves, and each action on a defendant's line is saved as a CCD event.
//
// Needs the stack started as docs/multiparty/service-owned-screens.md says ("Running it"): XUI on :3000,
// civil-service on :4000 with the testing-support and multiparty demo flags, the IDAM simulator on :5062.
//   scripts/journey-video/record apps/civil/civil-service-multiparty-poc/docs/multiparty/handoff/video/journey.ts --out <dir>
import { execFileSync } from 'node:child_process';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  type Action,
  all,
  click,
  css,
  defineJourney,
  expectVisible,
  hook,
  idamSimulatorSignIn,
  xuiNextStep,
  xuiOpenCase,
  xuiWhoAmI,
} from 'journey-video';

const XUI = 'http://localhost:3000';
const SERVICE = 'http://localhost:4000';
const IDAM = 'http://localhost:5062';
const SEED = join(dirname(fileURLToPath(import.meta.url)), '..', 'seed-ccd-case.sh');
const EVENT = 'Act on your claims';

const A = 'A solicitor opens the service\'s own page from Manage Cases';
const B = 'A solicitor sees and acts only for the parties their firm represents';
const C = 'Each defendant\'s line moves on its own';

/** Makes a one-against-two case; the local organisation stub's single organisation stands for `firm`. */
const seed = (label: string, name: string, firm: string) =>
  hook(label, async run => {
    run.vars[name] = execFileSync('bash', [SEED, 'AWAITING_RESPONDENT_ACKNOWLEDGEMENT', firm], { encoding: 'utf8' }).trim();
    run.note(name, run.vars[name]);
  });

const openCase = (name: string): Action =>
  all(xuiOpenCase(run => run.vars[name]), expectVisible(css('#next-step')), async run => {
    // The cookie banner and the service message push the case below the fold.
    for (const link of ['Reject analytics cookies', 'Hide message']) {
      const control = run.page.getByText(link, { exact: true }).first();
      if (await control.isVisible().catch(() => false)) {
        await control.click();
      }
    }
    await run.page.evaluate(() => window.scrollTo(0, 0));
  });

const showStep: Action = async run => {
  await run.page.locator('#next-step').selectOption({ label: EVENT });
  await run.pause(1200);
};
const openStep: Action = all(xuiNextStep(EVENT, /^Case \d+/), expectVisible(css('#content table')));
const act = (action: string): Action =>
  click(page => page.locator('tr', { hasText: 'Dale Joinery Ltd' }).locator(`[data-action=${action}]`));
const confirm: Action = all(click(css('#f-go')), expectVisible(css('#message .panel')));
const backToHistory: Action = all(
  click(css('#message a')),
  expectVisible(css('#next-step')),
  click(page => page.locator('[role=tab], .mat-tab-label').filter({ hasText: 'History' }).first()),
  expectVisible(page => page.getByText('End state').first())
);

const solicitor = (email: string) => ({
  email,
  password: 'password',
  signIn: idamSimulatorSignIn(XUI, IDAM),
  whoAmI: xuiWhoAmI(),
});

export default defineJourney({
  name: 'Civil multiparty proof of concept: acting on claims from Manage Cases',
  output: 'civil-multiparty-poc-act-on-claims',
  stories: 'stories',
  baseUrls: { xui: XUI, service: SERVICE },
  viewport: { width: 1440, height: 810 },
  roles: {
    claimantSolicitor: solicitor('hmcts.civil+organisation.1.solicitor.1@gmail.com'),
    defendantSolicitor: solicitor('hmcts.civil+organisation.2.solicitor.1@gmail.com'),
  },
  setUpCard: { caption: 'Local stack: Manage Cases, CCD and civil-service on one machine. All parties are made up.' },
  opening: {
    eyebrow: 'CFTD-109 · Proof of concept: decentralised multiparty',
    paragraphs: [
      'A claim against two defendants, held by civil-service as one row per claimant and defendant pair.',
      'Manage Cases lists a single step that opens a page served by the service. Each action is saved as a CCD event.',
    ],
  },
  closing: {
    title: 'Two defendants at different steps on one case, each action a CCD event',
    paragraphs: [
      'Not built yet: claim creation for many parties, adding parties, and a real frontend for the page.',
      'The local organisation stub gives every user the same firm, so each firm is shown on its own case.',
    ],
  },
  coverage: {
    environment:
      'Recorded on a local cftlib stack from the CFTD-109-multiparty-poc worktree of civil-service (uncommitted work).',
  },
  chapters: [
    {
      story: A,
      setUp: [seed('A case with one claimant and two defendants, seen as the claimant\'s firm', 'caseA', 'ORG-CLAIMANT')],
      beats: [
        {
          name: 'stepOffered',
          as: 'claimantSolicitor',
          acs: ['AC01'],
          expectHeading: /#\d{4}-/,
          say: 'The claimant’s solicitor opens the case in Manage Cases. The Next step list has one multiparty step, “Act on your claims”.',
          before: openCase('caseA'),
          do: showStep,
        },
        {
          name: 'handOver',
          acs: ['AC02'],
          expectHeading: 'Civil multiparty proof of concept',
          say: 'Go leaves Manage Cases for a page served by civil-service. The solicitor is already signed in, and each defendant has their own row.',
          before: openStep,
          hold: 4000,
          do: act('SETTLE'),
        },
        {
          name: 'settleForm',
          acs: [{ id: 'AC03', label: 'confirming the settlement', highlight: false }],
          say: 'The solicitor records a settlement with Dale Joinery only. Nothing is asked about the other defendant.',
          do: confirm,
        },
        {
          name: 'settled',
          acs: ['AC03'],
          say: 'The page sent the action to CCD as an event. Dale Joinery’s row has ended as settled; Fell Roofing’s is still waiting for a response.',
          hold: 4000,
          do: backToHistory,
        },
        {
          name: 'history',
          acs: ['AC04'],
          expectHeading: /#\d{4}-/,
          say: 'Back in Manage Cases, the case history shows the event, who did it and when, like any other CCD event.',
          hold: 4000,
        },
      ],
    },
    {
      story: B,
      setUp: [seed('A second case with the same parties, seen as Dale Joinery\'s firm', 'caseB', 'ORG-DEFENDANT-A')],
      beats: [
        {
          name: 'defendantOpens',
          as: 'defendantSolicitor',
          acs: [{ id: 'AC01', label: 'the same step in Manage Cases', highlight: false }],
          expectHeading: /#\d{4}-/,
          say: 'Now the solicitor for one defendant, Dale Joinery, on a second case. Manage Cases offers them the same step.',
          before: openCase('caseB'),
          do: showStep,
        },
        {
          name: 'ownClient',
          acs: ['AC01'],
          expectHeading: 'Civil multiparty proof of concept',
          say: 'The page lists what this firm can do, and only for its own client: acknowledge service, record an extension or respond.',
          before: openStep,
          hold: 4000,
        },
        {
          name: 'otherDefendant',
          acs: ['AC02'],
          say: 'The other defendant’s row is a summary. This solicitor can see the step it is at, but not the response, and has no buttons to act on it.',
          hold: 3500,
          do: act('RESPOND'),
        },
      ],
    },
    {
      story: C,
      beats: [
        {
          name: 'respondForm',
          acs: ['AC01'],
          say: 'The solicitor responds for Dale Joinery alone, defending all of the claim. Fell Roofing has not responded yet.',
          do: confirm,
        },
        {
          name: 'diverged',
          acs: ['AC02'],
          say: 'The two defendants are now at different steps on one case, each with its own deadline. Today, differing responses take the case offline.',
          hold: 4500,
          do: backToHistory,
        },
        {
          name: 'responseHistory',
          acs: ['AC03'],
          expectHeading: /#\d{4}-/,
          say: 'The response is a CCD event in the case history, so it is audited like any other event.',
          hold: 4000,
        },
      ],
    },
  ],
});
