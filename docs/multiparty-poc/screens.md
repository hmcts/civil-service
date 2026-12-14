# Multiparty PoC: service-owned screens (CFTD-112, CFTD-113)

The screens are served by civil-service under `/multiparty` and rendered with GOV.UK Design System markup
(`MultipartyScreensController`, `SolicitorPages`, `CitizenPages`). ExUI reaches them the way it reaches PCS's: an
`ext:` event redirects to `{webUrl}/cases/{id}/event/{eventId}?expected_sub=...` (from `DECENTRALISED_CASE_TYPE_CONFIG`),
and the landing route checks the signed-in user and forwards to the right screen.

The first set of screenshots below is from the local stack (cftlib, ExUI, the decentralised runtime); the rest are
rendered from the seeded cases by `MultipartyScreensTest`, which writes each page to `build/multiparty-screens/`.

## On the local stack

The screens run on cftlib with ExUI and the decentralised runtime (see the README, "Running it locally"):

1. ExUI shows the case, with a "Parties and claims" tab the case view builds for the signed-in user, and the events
   "Respond for parties" (`ext:mpRespond`) and "Decide on responses" (`ext:mpDecide`).
2. Choosing one, ExUI sends the browser to `{webUrl}/cases/{id}/event/{eventId}?expected_sub=...`. The landing route
   checks the signed-in user is the one ExUI sent and forwards to the right screen.
3. The screen submits through data-store as that `ext:` event, with the payload in `sdkEventPayload`
   (`ScreenSubmissions`). data-store calls this service's `/ccd-persistence`, where `MultipartyEvents` checks the
   policy and the state machines, writes the tables and moves the CCD state to the derived one. A refusal comes back as
   data-store's 422 and the screen shows the handler's reason.
4. CCD records the event in the case history with the handler's summary.

Two things are local-only:

- **Signing in to the screens.** civil-service authenticates every request by its bearer token, which a browser following
  ExUI's redirect does not send. Locally, `ExuiSessionTokenFilter` copies ExUI's `__auth__` cookie into the header
  (cookies are not scoped by port, so `localhost:3000`'s cookie reaches `localhost:4000`). In a deployment the screens
  belong in a frontend with its own IDAM session, as pcs-frontend is for PCS, submitting the same payload the same way.
- **Organisations.** cftlib's PRD stub gives every user the same organisation, so the seeder answers for the PoC's firms
  (`UserOrganisations`). In an environment PRD answers.

The citizen screens are reached directly (with the citizen's IDAM token), as a citizen does not use ExUI.

![ExUI: Aldgate's "Parties and claims" tab](screenshots/local-stack/01-exui-aldgate-parties-tab.png)

![The respond screen, reached from ExUI's "Respond for parties"](screenshots/local-stack/02-respond-form.png)

![After filing two clients' responses through CCD](screenshots/local-stack/03-after-responding.png)

![ExUI's case history: the events CCD recorded](screenshots/local-stack/04-exui-history.png)

![ExUI: the same case for Bramley, who acts for five other drivers](screenshots/local-stack/05-exui-bramley-parties-tab.png)

![The claimant's firm deciding on each defendant](screenshots/local-stack/06-decide-form.png)

![The citizen's page, driven by their own position](screenshots/local-stack/08-citizen-home.png)

The rest of this page's screenshots are rendered by `MultipartyScreensTest` (MockMvc, `build/multiparty-screens/`).

## Legal representative

| Acceptance criterion | Shown by |
|---|---|
| A case with many claimants and defendants stays usable | Step counts per claim, a "Your client" marker, a filter to your own clients (`?mine=true`), 15 rows a page (`01`, `02`) |
| Multiple claims and how they relate | "Claims on this case", with "Additional claim brought in claim 1" (`01`, `07`) |
| Parties on the same claim in different states | Coloured steps per party; counts per step (`01`, `05`) |
| Acting for several parties at once | Respond form with a response per client (`04`, then `05`); decide form per defendant (`06`) |
| Seeing and acting only for their own parties | Another firm sees only the outline of claim 2 (`03`); a submission for someone else's client is refused (`MultipartyScreensTest.representativeCannotRespondForSomeoneElsesClient`) |

![Case overview for the firm acting for 14 defendants](screenshots/01-solicitor-overview-pile-up.png)

![The same case for a firm acting for 5 defendants](screenshots/03-solicitor-overview-other-firm.png)

![Responding for a selection of clients](screenshots/04-solicitor-respond-form.png)

![Deciding on each defendant's response](screenshots/06-solicitor-decide-form.png)

![The architect chain from the builder's firm](screenshots/07-solicitor-architect-chain.png)

## Citizen slice

A known reason earlier multiparty work failed was turning the CPR's complexity into something a citizen can use. The
premise tested here: if every party has its own state on each claim, a citizen page only has to show that party where
they stand and what they can do next.

| Acceptance criterion | Shown by |
|---|---|
| An unrepresented defendant among several sees only their own position and responds | `08`, `09`, `10`; the page names no other defendant |
| The same page code serves not responded, responded, and a co-defendant who responded differently | `CitizenPages.home` switches only on the citizen's own position state (`08`, `10`, `11`) |
| Submitting moves only that party's state | `MultipartyScreensTest.citizenSeesOnlyWhereTheyStandAndTheSamePageServesEveryStep` compares every other position before and after |
| GOV.UK Design System patterns | Radios with hints, confirmation panel, inset text, warning text |

![A defendant who has not responded](screenshots/08-citizen-not-responded.png)

![The response question](screenshots/09-citizen-respond-form.png)

![After responding](screenshots/10-citizen-responded.png)

### What the slice showed

- **The premise holds for the response step.** The page is one `switch` on the citizen's own state; the other 21
  defendants are one sentence ("What they do does not change what you need to do"). Nothing on the page depends on how
  many parties there are or what they did.
- **Still hard to present:**
  - *Claimant decision after a part admission.* "The claimant has until..." is accurate, but a citizen will want to
    know what the claimant can do with their admission, which depends on the response type.
  - *`PROCEEDING` after an unspecified admission of liability.* "The claim against you is going ahead" sounds wrong to
    someone who admitted it; the reason (the court decides the amount, CPR 14.2(7)) needs saying, and it is data on
    the position, not a different state.
  - *Default judgment possible but not yet requested.* The page warns after the deadline; whether the claimant has
    asked for judgment is not visible to the citizen until it is entered.
  - *Several claims.* A citizen who is a defendant on one claim and a claimant on a Part 20 claim gets one section per
    claim; the PoC has not tested whether that is clear.
