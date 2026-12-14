# Multiparty PoC: service-owned screens (CFTD-112, CFTD-113)

The screens are served by civil-service under `/multiparty` and rendered with GOV.UK Design System markup
(`MultipartyScreensController`, `SolicitorPages`, `CitizenPages`). ExUI reaches them the way it reaches PCS's: an
`ext:` event redirects to `{webUrl}/cases/{id}/event/{eventId}?expected_sub=...` (from `DECENTRALISED_CASE_TYPE_CONFIG`),
and the landing route checks the signed-in user and forwards to the right screen.

The screenshots below are rendered from the seeded cases by `MultipartyScreensTest`, which writes each page to
`build/multiparty-screens/`; they were captured with a headless browser.

## How far this goes, honestly

- **Not run on cftlib.** The acceptance criterion asks for a local cftlib run with the decentralised runtime enabled.
  The development machine used for this PoC has 7 GB of memory, which is not enough for cftlib with ExUI. The screens
  are tested through MockMvc instead, and the full application context was booted with the decentralised runtime by
  `CcdPersistenceCaseViewTest` (see the README for that test's result).
- **Where the screens would live.** In a deployment they belong in a frontend with an IDAM session (as pcs-frontend
  does for PCS), submitting through data-store as `ext:mpRespond` and `ext:mpDecide`. Here a submission calls the same
  `MultipartyActions` directly, so CCD does not record an event or move the case state for a screen submission. The
  event handlers exist (`MultipartyEvents`) but are switched off until the events have definition rows.
- **Signing in.** civil-service authenticates every request with a bearer token, so a browser cannot open these pages
  directly; that is the point above about a frontend.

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
