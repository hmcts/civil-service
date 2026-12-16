# Data model (CFTD-110)

Migration: `src/main/resources/db/migration/V2026_12_11_1000__CFTD-110_multiparty_tables.sql`, schema `multiparty`.

```mermaid
erDiagram
    PARTY ||--o{ CLAIM_PARTY : "is on"
    CLAIM ||--o{ CLAIM_PARTY : has
    CLAIM ||--o{ CLAIM : "gives rise to"
    CLAIM ||--o{ CLAIM_LINE : has
    CLAIM_PARTY ||--o{ CLAIM_LINE : "defendant of"
    CLAIM_LINE ||--o{ CLAIM_LINE_CLAIMANT : "is for"
    CLAIM_PARTY ||--o{ CLAIM_LINE_CLAIMANT : "claimant on"
    PARTY_GROUP ||--o{ PARTY_GROUP_MEMBER : has
    PARTY ||--o{ PARTY_GROUP_MEMBER : "belongs to"
    PARTY_GROUP ||--o{ PARTY_GROUP : contains
    AGENT ||--o{ AGENT_ENGAGEMENT : has
    PARTY ||--o{ AGENT_ENGAGEMENT : "acted for by"
    PARTY_GROUP ||--o{ AGENT_ENGAGEMENT : "acted for by"
    CLAIM ||--o{ AGENT_ENGAGEMENT : "limited to"

    PARTY { uuid id  bigint case_reference  string kind  string name  string idam_id  string legacy_slot  jsonb details }
    CLAIM { uuid id  int sequence  string kind  uuid origin_claim_id  string category  string state  string hold }
    CLAIM_PARTY { uuid id  uuid claim_id  uuid party_id  string capacity  int rank }
    CLAIM_LINE { uuid id  uuid claim_id  uuid defendant_claim_party_id  string state  string hold  string response_type  timestamp response_deadline  string outcome  int version }
    CLAIM_LINE_CLAIMANT { uuid claim_line_id  uuid claimant_claim_party_id }
    PARTY_GROUP { uuid id  string label  uuid parent_group_id }
    AGENT { uuid id  string kind  string organisation_id  string idam_id }
    AGENT_ENGAGEMENT { uuid agent_id  uuid party_id  uuid party_group_id  uuid claim_id  date starts_on  date ends_on }
```

## The ideas

- **A case is a container.** It holds parties and claims. Nothing about a party or a claim is in a numbered field.
- **A party is a litigant.** A party is a claimant or a defendant only *on a claim* (`claim_party.capacity`), so
  the same party can be a defendant on one claim and a claimant on another.
- **An agent is not a party.** Representatives and litigation friends act for parties and get access. Witnesses
  and experts are recorded but get none.
- **An engagement says who an agent acts for, on what, and when.** It is for one party or a group, on one claim or
  all of them, between two dates. A change of representative ends one engagement and starts another.
- **A claim line is the unit that moves.** It is one defendant on a claim, against the claimants who are being
  treated alike. A claim starts with one line per defendant. When something is done for only some of a line's
  claimants, they move to a new line and the rest stay.
- **A group is only a convenience.** It lets one engagement cover many parties. A group has no state.

## Where each entity is today

The closest thing civil-service has now. "Slot" means the numbered fields `applicant1`, `applicant2`, `respondent1`
and `respondent2` on `CaseData`.

| New entity | Closest thing today | What differs |
|---|---|---|
| `party` | The `Party` object in each slot, with its `partyID` | Any number, not four. No slot name in the identity |
| `claim` | The case itself: `CaseAccessCategory`, the claim amount and details on `CaseData` | Today a case is exactly one claim. A counterclaim has no data online and sends the case offline |
| `claim_party` | Which slot a party sits in (applicant or respondent), `addApplicant2`, `addRespondent2`, and `MultiPartyScenario` | A row, so the scenario is counted from rows and not chosen from four |
| `claim_line` | Nothing as one thing. Its facts are the per-slot fields `respondent1ResponseDeadline`, `respondent1ClaimResponseType`, `respondent1AcknowledgeNotificationDate`; its step is spread over the `FlowState` states for awaiting, received and divergent responses | One row per defendant with its own step |
| `claim_line_claimant` | The fields that pair a defendant with a claimant: `respondent1ClaimResponseTypeToApplicant2`, `applicant1ProceedWithClaimAgainstRespondent2MultiParty1v2` and the other `...MultiParty1v2` and `...MultiParty2v1` fields | A row for each pairing, where today each pairing is a named field |
| `party_group` | `respondent2SameLegalRepresentative`, the only place two parties are treated as one for representation | Any number of parties; can nest |
| `agent` (representative) | The firm in `respondent1OrganisationPolicy.Organisation` (a PRD organisation), with `applicantSolicitor1UserDetails` and `respondentSolicitor1EmailAddress` | One row per firm on the case, however many parties it acts for |
| `agent` (litigation friend) | `respondent1LitigationFriend` and the applicant equivalents, a `LitigationFriend` object added by the solicitor (`ADD_DEFENDANT_LITIGATION_FRIEND`) | See the note below |
| `agent` (witness, expert) | The lists inside each party's directions questionnaire, copied to `respondent1Experts` and `respondent1Witnesses` | Linked to a party the same way as a representative, with no access |
| `agent_engagement` | Three things together: the `OrganisationPolicy` on the slot (firm plus case role), the CCD case-user role given to the firm's users (`[APPLICANTSOLICITORONE]`, `[RESPONDENTSOLICITORONE]`, `[RESPONDENTSOLICITORTWO]`), and Notice of Change (`NOC_REQUEST`, `APPLY_NOC_DECISION`, `changeOfRepresentation`) which swaps them | One row with a start and an end date. A Notice of Change ends one engagement and starts another; `respondent1Represented = No` is having none |
| `party.idam_id` | The citizen case roles `[CLAIMANT]` and `[DEFENDANT]`, and Pin in Post (`respondent1PinToPostLRspec`) to link the account | One per party, where today there is one citizen defendant role per case |
| Claim and line state | `CaseState` (the CCD state) and `FlowState.Main` | See [state-model.md](state-model.md) |
| Hold | The CCD states `CASE_STAYED` and `PROCEEDS_IN_HERITAGE_SYSTEM`, and the breathing space fields set by `ENTER_BREATHING_SPACE_SPEC` | A value on a claim or a line, where today each is a state of the whole case |

**Litigation friends.** Under CPR Part 21 a litigation friend conducts the proceedings for a child or protected
party, so in the rules they do act for the party. In civil-service today they are only a record: the solicitor adds
their details, and there is no case role or login for them. The PoC lists them as an agent kind that gets access
through an engagement, like a representative. That is an assumption of mine, not something today's service does,
and no seed case or test exercises it. If litigation friends are never to sign in, they belong with witnesses and
experts: recorded, no access.

## Design questions

**1. Is the claim structure a tree or a flat set?** A flat set with `origin_claim_id`. A counterclaim and an
additional claim each point at the claim they arose from, which is enough to draw the chain (homeowner →
architect → builder → supplier) without making one claim own another. Each claim keeps its own state, so a
counterclaim can end while the claim it answers carries on.

**2. Where does state live?** On the claim and on the line. The claim holds the steps everyone takes together
(issue, directions, hearing). The line holds the steps each defendant takes alone (service, response, the
claimants' decision). Parties and groups hold none. See [state-model.md](state-model.md).

**3. How are the numbered fields kept working?** `party.legacy_slot` records which numbered field a party came
from, and `party.details` keeps it exactly as the CCD `Party` type holds it. `LegacyProjection` rebuilds
`applicant1`, `applicant2`, `respondent1`, `respondent2`, the add-party flags and the per-defendant response
fields from the tables, and `CivilCaseView` lays them over the stored case when CCD reads it. A case that does not
fit two-by-two is not projected.

## Seed cases

`SeedCases` builds them; the integration tests store and load them.

| Case | Shape | What it shows |
|---|---|---|
| 1 v 1, 1 v 2, 2 v 1 | Today's shapes, with numbered slots | Projection back to numbered fields |
| 50 claimants v 1 | One line, one group, one firm | Many parties without many rows of state |
| 1 v 20 | Twenty lines; half the defendants unrepresented | Each defendant at their own step |
| Four linked claims | Claim, counterclaim, two additional claims in a chain | A party on both sides; a firm engaged on two claims but not a third |

## Concurrency

Each line has a version column. Two people acting on different lines of one case do not contend; two acting on the
same line cannot both succeed, and the second is told to reload. The claim row has no version: its state is
recomputed from its lines after each change, so two simultaneous changes could each compute it from a stale read.
That needs closing before real use, by locking the claim row for the recompute.
