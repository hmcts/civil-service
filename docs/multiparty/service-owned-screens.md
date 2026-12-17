# Service-owned screens opened from Manage Cases (CFTD-112)

How PCS judges make orders, and how the same hand-off carries the multiparty screens. One event, `ext:actOnClaim`,
is built and was run on the local stack on 15 December 2026; see [What is built](#what-is-built). Claim creation and
adding parties are not built.

## What PCS does

Read from `pcs-api`, `pcs-frontend`, the SDK (`libs/ccd-config-generator`, origin/master) and `rpx-xui-webapp`.

1. `pcs-api` declares the event with the SDK: `configBuilder.externalEvent(MAKE_ORDER, this::submit)` with an
   optional `.onStart(...)`. The event has no CCD pages or fields. Its id is `ext:makeOrder`.
2. Manage Cases lists the event like any other. Because the id starts `ext:` and the case type is in ExUI's
   `DECENTRALISED_CASE_TYPE_CONFIG`, choosing it sends the browser to
   `{service web url}/cases/{caseId}/event/{eventId}?expected_sub={idamId}`. No token is passed.
3. `pcs-frontend` signs the user in with its own IDAM session, checks `expected_sub` against it, and shows its own
   page.
4. The page starts and submits the event through CCD's ordinary API (`GET .../event-triggers/{id}`,
   `POST .../events`) with the user's token. The service's payloads travel as JSON in one case field,
   `sdkEventPayload`. The submit handler runs inside the CCD event: same lock, same transaction, same audit entry.
5. The frontend sends the user back to the case in Manage Cases.

Docweave is separate from the hand-off. It is the editor PCS uses on that page (`@hmcts-cft/docweave`): rules
build an order from clauses and facts, and the judge edits the result. Multiparty claim creation does not need it;
order making for a multiparty case later would.

Three things the hand-off does not do:

- **It does not replace the case details page.** ExUI redirects events and case creation only. PCS keeps CCD tabs
  fed by its `CaseView`, and puts links to `ext:` events in them.
- **The handler cannot change the case data blob.** What it saves goes in service tables and reaches CCD through
  the `CaseView`. That fits this PoC, whose tables and projection already work that way.
- **Hiding an event in Manage Cases is not access control.** CCD will start the event for anyone who can see the
  case. The handler must check who the user is, which `AccessPolicy` already does per line.

## What it gives the multiparty screens

| Today in this PoC | With the hand-off |
|---|---|
| One page served by civil-service, opened by its own address | The same page opened from the event list in Manage Cases |
| `POST /multiparty/cases/{ref}/lines/{id}/actions` saves outside any CCD event | The submit handler saves inside a CCD event, so each action has an audit entry and holds the case lock |
| No way to create a case from the page | Case creation is one of the two things ExUI redirects |

Three events would cover the solicitor journey:

| Event | Screen | Payload in | Payload out |
|---|---|---|---|
| `ext:createMultipartyClaim` (case creation) | Add claimants and defendants as rows, or paste or upload a list; say which claimants claim against which defendants; one statement of truth | none | parties, claim, who claims against whom |
| `ext:actOnClaim` | The existing page: every line the firm acts on, with its open actions | `MultipartyView` for this user | line id, action, claimants it is for |
| `ext:addParties` | Add defendants or claimants to an issued claim (CPR 19.2, 19.4) | current parties | new parties and their lines |

Claim creation is where this helps most. The CCD wizard has one page per party slot, which is why civil stops at
two a side. A service page can take any number of rows, validate them together, and call `CaseLedger.addClaim`,
which already takes a list of claimants and a list of defendants and makes a line for each defendant.

The same route would serve a judge making one order across several lines, which is where docweave would come in.

## What is built

`ext:actOnClaim` opens the existing page from Manage Cases and saves each line action inside a CCD event.

| Part | Where |
|---|---|
| Handlers: start returns the case as the user may see it, submit applies one action and moves the CCD state to the derived one | `multiparty/external/ActOnClaim.java` |
| The event's row, the `sdkEventPayload` field and who may use them | four `*MultipartyExternalEvents-nonprod.json` files under `ccd-definition/civil` |
| The page Manage Cases redirects to, its IDAM sign-in, and the calls to CCD with the user's token | `multiparty/controller/MultipartyWebController.java`, demo only |

What the run on the local stack showed, as a claimant solicitor on a one-against-two case:

1. Manage Cases listed "Act on your claims" under Next step and sent the browser to the service page.
2. The page signed the user in from their existing IDAM session and showed both lines.
3. Recording a settlement against one defendant saved through CCD. That line ended as settled, the other stayed
   open, and the case history showed the event with its author.
4. A step only the defendant may take, submitted as the claimant firm through CCD's API, came back as a 422 with
   the handler's message and changed nothing.
5. The payload was not stored in the case data.

What it took, beyond PCS's pattern:

- **A Java external event works beside the JSON definition.** The definition has no generator in civil, so the
  event's row, its about-to-start URL (`/callbacks/about-to-start`, the SDK's controller, not civil's
  `/cases/callbacks`), the payload field and both authorisations were written by hand. The runtime replaced the
  JSON event with the Java one without complaint.
- **The case needs `CaseAccessCategory`.** Civil's solicitor access profiles depend on it. Without it CCD started
  the event but dropped the payload field and left the event off the list, with no error.
- **Locally, every user has the same organisation.** Wiremock's PRD stub answers the same for everyone, so one seed
  firm per case is mapped to it. Two firms on one case cannot be shown locally without a stub per user.

Not done: the definition's own tests (`ccd-definition/test`) were not run against the new rows; the page's submit
has no CSRF protection; there is no unit test for the handlers.

### The court's view

`ext:reviewClaims` ("Claims and parties") opens a second page, for a judge or court staff, that shows every claim
and party on the case and how they relate. It reads only: there is nothing to submit yet, and a submission is
refused. Steps for the court to take would be added to this event.

![The judge's view of four linked claims](screens/judge-claims-and-parties.png)

| Part | Where |
|---|---|
| The whole case for the court: each claim and line in full, each party with their place on each claim and who acts for them there | `multiparty/view/CourtOverview.java`, `CourtOverviewBuilder.java` |
| Only a court user gets it; a solicitor on the case and a party are refused | `MultipartyCaseService.overview` |
| The event | `multiparty/external/ReviewClaims.java`, with rows beside `ext:actOnClaim`'s in the definition files |
| The page | `multiparty-demo/court.html` |

The page has three parts. A diagram draws each party as a box and each claim as an arrow from the party bringing it
to the party it is against. A table has a row per party and a column per claim, with the party's side, step and
solicitor on that claim. Below, each claim is listed in full, with a claim that arises from another indented under
it. Selecting a party or a claim anywhere dims everything it is not connected to.

![One party picked out](screens/judge-one-party-picked.png)

Run on the local stack as a judge (`caseworker-civil-judge`, which the definition maps to `judge-profile`) on the
construction case with four linked claims: Manage Cases listed "Claims and parties" and opened the page with all
four claims. A solicitor is not offered the step, because the event is authorised for `judge-profile` and
`caseworker-civil-admin` only; the service's own refusal is covered by `MultipartyCaseServiceOverviewTest`.

Limits: the diagram is not drawn when one column would hold more than eight parties, and the table is used alone.
The local judge is made by the seed script in the IDAM simulator, which keeps users in memory.

### Running it

```bash
CIVIL_DECENTRALISED_ENABLED=true MULTIPARTY_ENABLED=true TESTING_SUPPORT_ENABLED=true MULTIPARTY_DEMO_ENABLED=true \
RSE_LIB_XUI_ENV_DECENTRALISED_CASE_TYPE_CONFIG='{"CIVIL":{"webUrl":"http://localhost:4000/testing-support/multiparty/web"}}' \
  ./gradlew bootWithCCD

# Once the definitions are imported: a CIVIL case with the seed parties and two solicitors on it.
REF=$(bash docs/multiparty/handoff/seed-ccd-case.sh)
# Sign in to http://localhost:3000/cases/case-details/$REF as hmcts.civil+organisation.1.solicitor.1@gmail.com,
# or drive it headless (needs Playwright on NODE_PATH):
node docs/multiparty/handoff/drive.cjs "$REF"

# The court's view: the four linked claims, opened as judge.multiparty@example.com (any password).
REF=$(bash docs/multiparty/handoff/seed-ccd-case.sh AWAITING_RESPONDENT_ACKNOWLEDGEMENT ORG-CLAIMANT chain)
```

The seed script writes the case straight into the local databases, as `CivilIntegrationsCftlibTest` does.

## What would have to be true

- **Civil's case types are defined in JSON**, registered through `JsonBackedCCDConfig`. An `externalEvent` declared
  in Java beside it works, with its definition rows written by hand (above).
- **ExUI needs a config entry per environment** mapping the CIVIL case type to a web address. Its default config
  names only PCS. Locally cftlib takes it as `RSE_LIB_XUI_ENV_DECENTRALISED_CASE_TYPE_CONFIG`.
- **Something has to serve the page and hold an IDAM session.** PCS uses its Node frontend. For civil that is
  either the citizen frontend, a new small frontend, or civil-service itself for the PoC.
- **The legal scope is narrower than the model.** PD 51R para 2.1(3) and PD 51ZB para 1.6(3) allow only one
  claimant against one or two defendants, or two claimants against one. A claim-creation screen for more is ahead
  of the rules, and litigants in person are one against one only.

## Order of work

1. Done: one `ext:` event in the PoC, in the definition, with Manage Cases redirecting to it.
2. Done: the existing page served from that route, with the line action in the submit handler.
3. Build the claim-creation screen for many parties on case creation.
