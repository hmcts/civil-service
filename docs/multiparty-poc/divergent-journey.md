# Multiparty PoC: a divergent defendant response (CFTD-116)

The journey rebuilt is the suggested one: the defendant response on a one claimant v two defendants case, unspecified.
It makes the point best because it is where today's code gives up: two different responses send the case to Caseman.

## Before and after

| | Today (`DEFENDANT_RESPONSE`, `defendant_response.bpmn`) | PoC (`MultipartyActions.respond`, `ext:mpRespond`) |
|---|---|---|
| Defendants respond differently | Flow state `DIVERGENT_RESPOND_GO_OFFLINE` (or `..._GENERATE_DQ_GO_OFFLINE`), then `PROCEEDS_IN_HERITAGE_SYSTEM`: the case goes to Caseman (`DivergencePredicate`) | Each defendant sits at their own step; the case stays online |
| One firm for both defendants | A "Do both defendants give the same response?" page (`SingleResponse`, `respondentResponseIsSame`), then parallel numbered fields for each | Tick the clients this submission covers and choose a response for each, on one page |
| One firm per defendant | The second response arrives through the same event; the flow waits in `AWAITING_RESPONSES_*` and decides by which response came last | Each firm responds for its own client; the other firm sees the response type, not the detail |
| Claimant's decision | Per defendant in unspecified 1v2 (`applicant1ProceedWithClaimAgainstRespondent1MultiParty1v2`...), but the case stays online only if every answer is "yes" | Per defendant, any mix: proceed against one, accept another's admission |
| More than two defendants | Not possible | The same screens and handler, unchanged |
| Screens and questions | Today's unspecified event has 21 pages and 126 field rows; 43 of the rows exist only for a second party or for the "same response" question, and 15 pages are the directions questionnaire | One page listing the firm's clients who can respond: per client, include or not, the response, and the admitted amount. The directions questionnaire is not rebuilt in the PoC |
| Points where the journey goes offline | Divergent responses (both unspecified 1v2 shapes); counterclaim; unspecified admissions; partial "proceed" decisions | None of these. The cross-cutting offline machine is still there for staff and the Caseman routes that remain |

Counted from `ccd-definition/civil/CaseEventToFields/DefendantResponse.json` (`CaseEventID = DEFENDANT_RESPONSE`).

## Tests

`DivergentDefendantResponseTest`:

- **A case created in the existing 1v2 shape, backfilled:** `CaseDataBuilder...multiPartyClaimOneDefendantSolicitor()`
  is backfilled, the defendants' firm files a full defence for one and a part admission for the other in one
  submission, and the claimant's firm proceeds against the first and accepts the second's admission. One defendant
  proceeds, one has judgment by admission, the claim reaches case management, and the case never goes offline.
- **A firm for one defendant:** cannot include the other defendant (the whole submission is refused and nothing
  changes); sees the other's response type but not the amount.
- **More than two defendants:** the same handler responds for three of Aldgate's clients in the pile-up, with three
  different responses.

`MultipartyScreensTest` drives the same journey through the screens.

## What the PoC version replaced, and what it still relies on

| Replaced | By |
|---|---|
| `respondentResponseIsSame`, `respondent2ClaimResponseType`, `respondent1ClaimResponseTypeToApplicant2` and the labels and show conditions around them | One response per position (`claim_party.response_type`) |
| `DivergencePredicate`, the `AWAITING_RESPONSES_*` and `DIVERGENT_*` states, the divergence branch of `defendant_response.bpmn` | Nothing: divergence is positions at different steps |
| `MultiPartyScenario` checks in the response path | The access policy (who may respond for whom) |
| `applicant1ProceedWithClaimAgainstRespondent{1,2}MultiParty1v2` | `claim_party.claimant_decision`, per defendant |
| Per-slot case roles for who may respond | `appointment` rows read by the policy |

| Still relied on, through the projection to numbered fields | Why |
|---|---|
| `respondent1/2` party details, organisation policies, `respondent2SameLegalRepresentative` | Tabs, existing events and search read them |
| `respondent1/2ClaimResponseType`, `respondent1/2ResponseDate`, `respondent1/2ResponseDeadline` | Projected from the positions so that later events, notifications and Docmosis see the responses |
| Notifications and documents for the response | Not rebuilt: the existing handlers would fire on the numbered fields; per-party notifications need recipients from the policy |
| The directions questionnaire | Not rebuilt: it would become a per-position record |
| The CCD state | Derived (`CaseStateDeriver`) and set by the event (`movingTo`) |
