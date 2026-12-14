# Multiparty PoC: data model (CFTD-110)

A case is a container for any number of claims and any number of parties. The new rows sit beside the case blob in a
`multiparty` schema (migration `V2026_12_14_1100__CFTD-110_multiparty_poc_tables.sql`). The blob stays, and the case
view projects the tables into it.

## Entity-relationship diagram

```mermaid
erDiagram
    CASE_RECORD ||--o{ PARTY : "case_reference"
    CASE_RECORD ||--o{ CLAIM : "case_reference"
    CLAIM ||--o{ CLAIM : "arises_from_claim_id (Part 20)"
    CLAIM ||--o{ CLAIM_PARTY : "claim_id"
    PARTY ||--o{ CLAIM_PARTY : "party_id"
    PARTY_GROUP ||--o{ PARTY_GROUP_MEMBER : ""
    PARTY ||--o{ PARTY_GROUP_MEMBER : ""
    AGENT ||--o{ APPOINTMENT : "agent_id"
    PARTY |o--o{ APPOINTMENT : "party_id (or)"
    PARTY_GROUP |o--o{ APPOINTMENT : "party_group_id (or)"
    APPOINTMENT ||--o{ APPOINTMENT_CLAIM : ""
    CLAIM ||--o{ APPOINTMENT_CLAIM : ""
    CLAIM ||--o{ JUDGMENT : "claim_id"
    PARTY ||--o{ JUDGMENT : "against_party_id"
    JUDGMENT ||--o{ JUDGMENT_IN_FAVOUR : ""
    PARTY ||--o{ JUDGMENT_IN_FAVOUR : ""

    CASE_RECORD {
        bigint case_reference PK
        varchar online "ONLINE | OFFLINE (cross-cutting)"
        varchar offline_reason
    }
    PARTY {
        uuid id PK
        varchar party_type "INDIVIDUAL | COMPANY | ORGANISATION | SOLE_TRADER"
        varchar names_and_contact "title, first/last name, organisation, address..."
        varchar idam_user_id "a litigant in person's own account"
        varchar legacy_party_id "Party.partyID in the blob"
        varchar legacy_slot "applicant1..respondent2, when projected"
        varchar breathing_space "NONE | IN_BREATHING_SPACE (cross-cutting)"
    }
    CLAIM {
        uuid id PK
        int claim_number
        varchar kind "CLAIM | COUNTERCLAIM | ADDITIONAL_CLAIM"
        uuid arises_from_claim_id FK
        varchar category "SPECIFIED | UNSPECIFIED"
        varchar state "claim machine"
        varchar stay "NONE | STAYED (cross-cutting)"
        varchar outcome "data"
    }
    CLAIM_PARTY {
        uuid id PK
        varchar capacity "CLAIMANT | DEFENDANT"
        varchar state "defendant or claimant machine"
        timestamp deadline "whichever deadline the state runs"
        varchar response_type "data"
        varchar claimant_decision "data"
        varchar outcome "data"
    }
    PARTY_GROUP {
        uuid id PK
        varchar name
    }
    AGENT {
        uuid id PK
        varchar kind "REPRESENTATIVE | WITNESS | EXPERT"
        varchar organisation_id "PRD id; representatives only"
    }
    APPOINTMENT {
        uuid id PK
        timestamp starts
        timestamp ends
    }
    JUDGMENT {
        uuid id PK
        varchar kind "DEFAULT | ADMISSION | ..."
        numeric amount
    }
```

Every table carries `case_reference`, so a case loads with one query per table (`CaseParticipationStore`) and the
access policy, the state machines and the case view all read the same in-memory `CaseParticipation`.

## How the architect's model maps

| Architect's point | In the tables |
|---|---|
| A case is a container for claims and parties, each with its own state | `claim.state`, and `claim_party.state` for each party on each claim |
| Parties, claims and a link recording capacity | `party`, `claim`, `claim_party.capacity` |
| Parties are only the litigants | Solicitors, witnesses and experts are `agent` rows, never `party` rows |
| Representatives act for a party or a group, always in relation to a set of claims | `appointment` (party *or* group) with `appointment_claim` |
| Witnesses and experts linked the same way, without access | Same `appointment` rows; the access policy ignores any agent that is not a representative |
| Groupings matter | `party_group` and `party_group_member` |
| Both sides can diverge | Claimants and defendants each have their own `claim_party.state` |
| Access control is the service's own | Read from `party.idam_user_id`, `agent.organisation_id` and `appointment` only |

## Seeded cases

`SeedCases` builds these; `CaseParticipationStoreIT` saves them to Postgres through JPA and reads them back.

| Acceptance criterion | Seeded case |
|---|---|
| A claim with at least 50 claimants against one defendant | Coach trip: 52 passengers v Sunward Holidays (two firms, groups of 40 and 12) |
| A claim with one claimant against at least 20 defendants | Motorway pile-up: Morgan Hale v 22 drivers, at different steps |
| The architect chain, with the counterclaim | Homeowner v architect; architect v builder; builder v brick supplier; supplier counterclaims against builder |
| One representative acting for a group across more than one claim | Aldgate Legal acts for 14 drivers (one group) on the main claim and on a contribution claim between three of them |
| A party that is a claimant on one claim and a defendant on another | Kerr Build (defendant on claims 2 and 4, claimant on claim 3); Driver 03 in the pile-up |
| Projection of 1v1, 1v2 and 2v1 into the numbered fields | `oneVOne`, `oneVTwo(true/false)`, `twoVOne`, shown by `NumberedFieldProjectionTest`, which reads the result back through `CaseData` and `MultiPartyScenario` |

## Design questions 1 to 3

**1. Do nested claims need a tree?** No. Claims are a flat set. A Part 20 claim records the claim it was brought in
(`arises_from_claim_id`), because that is what the CPR rules about permission and case management refer to (CPR 20.4(2),
20.6(2), 20.7(3), 20.13) and what the screens show ("counterclaim brought in claim 3"). Nothing walks the chain to decide
what happens next: each claim's progress depends only on its own positions, and CPR 20.3(1) treats an additional claim
as a claim in its own right. The adjacency column is enough; no closure table or recursive query is needed.

**2. What is the smallest unit that carries a response and an outcome?** A party's position on a claim (`claim_party`).
A defendant's response is recorded on their position; the claimants' decision on that response is recorded on the same
position; an outcome ends a position, and a judgment is against one party on one claim in favour of a set of parties
(Caseman's `JUDGMENTS` and `INFAVOUR_PARTIES`, so robotics can still send one judgment per losing party).

Two consequences, both deliberate:

- **Claimants on one claim decide together.** A claimant who does not want to go on leaves the claim (their own
  position ends; discontinuing needs the other claimants' consent or the court's permission, CPR 38.2(2)(c)).
- **A defendant who must answer claimants differently is on separate claims.** Today's 2v1 code records a response to
  each claimant (`respondent1ClaimResponseTypeToApplicant2`). On this model that is two claims on one claim form, which
  CPR 7.3 allows. The backfill does exactly this for a 2v1 case whose defendant gave two answers, and otherwise keeps a
  2v1 case as one claim with two claimants.

The alternative, a state per claimant-defendant pair, was rejected: 52 passengers against one company with a
contribution claim would be fine, but 1 claimant against 22 defendants plus their contribution claims multiplies rows
without changing any rule, and no CPR rule found needs a pair-level state (every multi-party rule found acts on one
party or one claim; see `state-model.md`).

**3. How are groups represented, and do they have state?** A group is a named set of parties on a case
(`party_group`, `party_group_member`); a party can be in several groups. Groups have no state: a group's progress is
derived from its members' positions (the screens show "17 response due, 3 claimant to decide..."). An appointment to a
group covers its current members, so adding a party to the group gives the firm access to them with no other change.

## Open points (for the architect)

- **Witnesses and experts** are in the data model (`agent.kind`), linked through the same `appointment` rows, so the
  diagram and the tables agree. They are not used by any rule yet.
- **Groups of groups** are not modelled. If they turn out to be real, a nullable `parent_group_id` on `party_group`
  and a recursive expansion in `CaseParticipation.partiesCoveredBy` would add them without touching anything else.
- **Representatives are firms.** Which user in a firm is assigned to a case stays with CCD's case-user assignment
  (Manage Organisation / case sharing); the model records which firm acts for whom.
