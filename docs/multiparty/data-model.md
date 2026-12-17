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
    PARTY ||--o{ ENGAGEMENT : "acted for by"
    CLAIM ||--o{ ENGAGEMENT : "limited to"

    PARTY { uuid id  bigint case_reference  string kind  string name  string idam_id  string legacy_slot  jsonb details }
    CLAIM { uuid id  int sequence  string kind  uuid origin_claim_id  string category  string state  string hold  boolean jointly_held  int version }
    CLAIM_PARTY { uuid id  uuid claim_id  uuid party_id  string capacity  int rank }
    CLAIM_LINE { uuid id  uuid claim_id  uuid defendant_claim_party_id  string state  string hold  string response_type  timestamp response_deadline  string outcome  int version }
    CLAIM_LINE_CLAIMANT { uuid claim_line_id  uuid claimant_claim_party_id }
    ENGAGEMENT { uuid id  uuid party_id  uuid claim_id  string kind  string organisation_id  string idam_id  string name  date starts_on  date ends_on }
```

## The ideas

- **A case is a container.** It holds parties and claims. Nothing about a party or a claim is in a numbered field.
- **A party is a litigant.** A party is a claimant or a defendant only *on a claim* (`claim_party.capacity`), so
  the same party can be a defendant on one claim and a claimant on another.
- **Someone engaged for a party is not a party.** Representatives and litigation friends act for parties and get
  access. Witnesses and experts are recorded but get none.
- **An engagement is one row: who, for which party, on what, and when.** It names a firm by its organisation id
  (the id an `OrganisationPolicy` holds, and the one reference data gives for the signed-in user) or a person by
  their IDAM id. It is for one party, on one claim or all of them, between two dates. A change of representative
  ends one engagement and starts another.
- **A claim line is the unit that moves.** It is one defendant on a claim, against the claimants who are being
  treated alike. A claim starts with one line per defendant. When something is done for only some of a line's
  claimants, they move to a new line and the rest stay.
- **Claimants either hold a claim jointly or each have their own** (`claim.jointly_held`, true unless set
  otherwise). A line can be split only where they each have their own; see
  [claimant-divergence.md](claimant-divergence.md).

### Why there is no agent or group table

An earlier version had `agent` (one row per firm or person on the case), `agent_engagement`, `party_group` and
`party_group_member`. They are gone.

- **Agent.** Its row held a kind, a name, an organisation id and an IDAM id. The organisation id and the IDAM id
  are already the platform's identifiers for a firm and a user, so the row added an id of our own that nothing
  else used. The cost of dropping it is that a firm's name is repeated on each of its engagements. The name is a
  display copy, which reference data owns, so nothing depends on the copies agreeing.
- **Group.** It let one engagement cover many parties. A firm acting for fifty claimants now has fifty rows, where
  it had one group, fifty members and one engagement, so there are fewer rows and one fewer thing to keep in step.
  What is lost is a name for the set ("Harbour Point leaseholders") and changing firm for the set in one row: a
  change of firm for fifty parties is fifty rows ended and fifty started, in one transaction.

A table of agents would earn its place if something had to be held once per firm per case, such as the firm's
reference for the case or its service address. Nothing in the PoC needs that; `OrganisationPolicy` carries
`OrgPolicyReference` per slot today, which would be a column on the engagement.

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
| `engagement` (representative) | Three things together: the `OrganisationPolicy` on the slot (firm plus case role), the CCD case-user role given to the firm's users (`[APPLICANTSOLICITORONE]`, `[RESPONDENTSOLICITORONE]`, `[RESPONDENTSOLICITORTWO]`), and Notice of Change, which swaps them. `respondent2SameLegalRepresentative` is the only place two parties share one | One row per party, naming the same organisation id, with a start and an end, on one claim or all. Any number of parties can share a firm |
| `engagement` (litigation friend) | `respondent1LitigationFriend` and the applicant equivalents, a `LitigationFriend` object added by the solicitor (`ADD_DEFENDANT_LITIGATION_FRIEND`) | See the note below |
| `engagement` (witness, expert) | The lists inside each party's directions questionnaire, copied to `respondent1Experts` and `respondent1Witnesses` | Linked to a party the same way as a representative, with no access |
| `party.idam_id` | The citizen case roles `[CLAIMANT]` and `[DEFENDANT]`, and Pin in Post (`respondent1PinToPostLRspec`) to link the account | One per party, where today there is one citizen defendant role per case |
| Claim and line state | `CaseState` (the CCD state) and `FlowState.Main` | See [state-model.md](state-model.md) |
| Hold | The CCD states `CASE_STAYED` and `PROCEEDS_IN_HERITAGE_SYSTEM`, and the breathing space fields set by `ENTER_BREATHING_SPACE_SPEC` | A value on a claim or a line, where today each is a state of the whole case |

**Litigation friends.** Under CPR Part 21 a litigation friend conducts the proceedings for a child or protected
party, so in the rules they do act for the party. In civil-service today they are only a record: the solicitor adds
their details, and there is no case role or login for them. The PoC lists them as an engagement kind that gets access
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
claimants' decision). Parties hold none. See [state-model.md](state-model.md).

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
| 50 claimants v 1 | One line, one firm with an engagement for each claimant | Many parties without many rows of state |
| 1 v 20 | Twenty lines; half the defendants unrepresented | Each defendant at their own step |
| Four linked claims | Claim, counterclaim, two additional claims in a chain | A party on both sides; a firm engaged on two claims but not a third |

## Concurrency

Each line has a version column. Two people acting on different lines of one case do not contend; two acting on the
same line cannot both succeed, and the second is told to reload. The claim row has a version column too: its state
is recomputed from its lines after each change, so of two simultaneous changes that both move the claim, the second
fails and is retried against the new state. Inside a CCD event the case lock already serialises them; the version
column covers writes made any other way.
