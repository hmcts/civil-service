# Multiparty PoC: migration story for existing cases (CFTD-114)

## Approach

1. **Finish the decentralisation cutover on the blob.** Nothing here depends on changing the blob.
2. **Backfill parties and claims beside the blob** (`NumberedPartyBackfill`):
   - parties from `applicant1/2` and `respondent1/2`, keyed by their existing `partyID`, with the slot recorded
     (`legacy_slot`), and litigants in person linked from `claimantUserDetails` and `defendantUserDetails`;
   - one claim (category from `caseAccessCategory`). A 2v1 case whose defendant answered the claimants differently
     becomes two claims, because a response belongs to a position;
   - each position's state from the CCD state and that party's own response, acknowledgment, extension and deadline
     fields (a 1v2 case in case management where the claimant did not go on against one defendant gets that position
     `ENDED`);
   - representatives from the organisation policies. One firm for both defendants (or both claimants) becomes a group
     with one appointment;
   - offline and stayed cases keep those as the cross-cutting machines' states.
3. **Project back into the numbered fields** (`NumberedFieldProjection`) for every case that fits the four shapes, so
   existing handlers, the definition and Elasticsearch keep working. A case beyond them is left untouched and marked
   `mpBeyondNumberedModel`.
4. **Move journeys onto the new model one at a time** (CFTD-116 shows the first), each one writing the tables and
   relying on the projection for everything not yet converted.
5. **Lift the cap** once every consumer below reads the new model.

How to run the backfill: a case is backfilled once (`CaseParticipationStore.exists`), either lazily when a converted
journey first touches it or by a batch job over live cases (about 673k CIVIL cases). The PoC has the backfill and its
tests, not the job; the SDK's data migration support (`ccd-data-migration-support`) is the obvious place for the batch.

### Demonstrated

`NumberedPartyBackfillTest` backfills cases built by the existing `CaseDataBuilder` and projects them back:

| Case | Shown |
|---|---|
| 1v1 awaiting a response | slots, deadline, two firms, derived CCD state, round trip |
| 1v2 with one firm | the firm becomes a group of both defendants, round trip as `ONE_V_TWO_ONE_LEGAL_REP` |
| 1v2 with a firm each and different responses | each defendant awaits the claimant's decision; the case stays online (today `DIVERGENT_RESPOND_GO_OFFLINE`) |
| 2v1 with one answer | one claim with two claimants, round trip as `TWO_V_ONE` |
| 2v1 with two answers | two claims; beyond the numbered model, so the projection marks it and leaves the blob alone |
| A case in case management | positions `PROCEEDING`; the derived state keeps a later case progression state |

## How long the projection must live

Until no consumer reads the numbered fields. In order of how much they depend on them:

| Consumer | Today | Before the cap can lift |
|---|---|---|
| State flow engine | 91 of 252 predicates mention a second party | Replaced by the position and claim machines, journey by journey |
| CCD definition | about 1,380 rows mention `respondent2`; per-slot case roles, access profiles, challenge questions, search-party rows | Event pages move to service-owned screens or collections; generic case roles and access groups |
| Notifications | one generator hierarchy per recipient slot | Recipients from the policy (`actingFor`), templates per party |
| Docmosis | 25 of 114 templates are scenario-specific (`N2_1V2_SAME_SOL`, `DQ_RESPONSE_2V1`...) | Templates over lists of parties |
| Search | ES mappings and `SearchParty` built from numbered fields | Party list in the indexed document; see the search gap in `access-control.md` |
| Work allocation | tasks keyed by case and CCD state | Tasks per position; derived CCD state keeps existing task rules meaningful meanwhile |
| General applications | parent party names copied as strings, per-slot GA lists | GA parties reference party ids |
| Robotics | fixed party ids 001-004 | Open decision below |

## Caseman and robotics (open decision)

The Caseman mapper and the robotics feed are unchanged in this PoC. They send at most four parties with fixed ids. So
a case that fits the four slots can keep going offline as it does today, through the projection, but **a case that does
not fit cannot be handed to Caseman as it stands**. That is an explicit decision for the business and the Caseman team:
either such cases must never need to go offline (every offline route served online), or robotics must learn N parties
and Caseman must accept them (its `CASE_PARTY_ROLES` table already can), or such cases are split into linked cases at
the Caseman boundary.

## Effects on common components

| Component | Effect | Status |
|---|---|---|
| ExUI | `ext:` events redirect to the service's screens through `DECENTRALISED_CASE_TYPE_CONFIG` (as PCS does), and a tab can show the per-user markdown the case view builds. Civil needs a `CIVIL` entry and the events' definition rows (the PoC's are `*-MultipartyPoC-nonprod.json`), and an ExUI release from late 2026 or later. Existing tabs keep reading the numbered fields. | Verified on the local stack |
| Work allocation | Reads the CCD state, which is now derived with a stated rule (`state-model.md`). Per-position tasks are new work. | Assumed for existing rules; unknown for per-position tasks |
| Hearings (HMC) | Hearing parties are already a list, but Civil builds it from the numbered fields. | Assumed (needs a mapping from the tables) |
| Notice of change | Challenge questions are per slot; NoC for N parties needs the SDK's native NoC with service-side answers, and an appointment change instead of an organisation policy change. | Unknown |
| Case flags | Per-party flags live inside the `Party` JSON in each slot. N parties need flags keyed by party. | Assumed |
| Global search | `SearchCriteria` is computed from the definition after the case view loads. The full-context integration test (`CcdPersistenceCaseViewTest`) checks it still works with the PoC's beans. Parties beyond the numbered model are not searchable yet. | Verified for existing cases; not covered for new ones |
