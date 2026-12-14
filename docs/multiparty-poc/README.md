# Multiparty PoC (CFTD-109)

A case model for Civil in which a case is a container for any number of parties and any number of claims, each with
its own state, built on the decentralised runtime branch (`civil-decentralised-submission-handler`). The case blob
stays; new tables sit beside it and the case view projects them.

Code: `src/main/java/uk/gov/hmcts/reform/civil/multiparty/` (`model`, `store`, `state`, `access`, `view`, `backfill`,
`journey`, `web`). Migration: `V2026_12_14_1100__CFTD-110_multiparty_poc_tables.sql`.

| Sub-task | Write-up | Main code | Tests |
|---|---|---|---|
| CFTD-110 Data model | [data-model.md](data-model.md) | `model/`, `store/` | `CaseParticipationStoreIT`, `NumberedFieldProjectionTest` |
| CFTD-111 State model | [state-model.md](state-model.md) | `state/` | `JourneyReplayTest`, `StateModelDocTest` |
| CFTD-112 Solicitor UI | [screens.md](screens.md) | `web/SolicitorPages`, `web/MultipartyScreensController` | `MultipartyScreensTest` |
| CFTD-113 Citizen slice | [screens.md](screens.md#citizen-slice) | `web/CitizenPages` | `MultipartyScreensTest` |
| CFTD-114 Migration | [migration.md](migration.md) | `backfill/`, `view/NumberedFieldProjection` | `NumberedPartyBackfillTest` |
| CFTD-115 Access control | [access-control.md](access-control.md) | `access/` | `CaseAccessPolicyTest` |
| CFTD-116 Divergent journey | [divergent-journey.md](divergent-journey.md) | `journey/` | `DivergentDefendantResponseTest` |

## The design questions

1. **Tree or flat?** Flat, with each Part 20 claim recording the claim it was brought in. See
   [data-model.md](data-model.md#design-questions-1-to-3).
2. **Smallest unit carrying a response and an outcome?** A party's position on a claim. Claimants on one claim decide
   together; a defendant who must answer claimants differently is on separate claims (CPR 7.3).
3. **Groups?** Named sets of parties with no state of their own; an appointment to a group covers its current members.
4. **The single CCD state?** Derived from the claim and position states by a stated rule: the least advanced step on
   the original claims, with offline, stayed and terminal cases first, and case progression states left alone. See
   [state-model.md](state-model.md#deriving-the-ccd-case-state).
5. **Service-side access?** One policy reads the tables and answers who the user is on the case, what they see and
   what they may do; CCD case roles only admit the user. See [access-control.md](access-control.md).

The model: 19 states and 29 transitions across six small machines, against `FlowState.Main`'s 70 states and 182
transitions.

## Status against the acceptance criteria

Met, with tests: the data model and seeded shapes; the projection of 1v1, 1v2 and 2v1; the state model with diagrams,
rules table, state test, counts, derivation rule and replays; the policy with every listed test; the backfill on seeded
1v1, 1v2 and 2v1 cases; the divergent journey on a backfilled 1v2 case and on a case with more than two defendants;
screens for the representative and the citizen, with screenshots.

Not met, or only partly:

- **cftlib.** Nothing was run on cftlib with ExUI: the development machine has 7 GB of memory. The screens are tested
  through MockMvc and screenshotted from the rendered HTML. The full application context does start with the PoC's beans
  and the decentralised runtime (`CcdPersistenceCaseViewTest`).
- **`CcdPersistenceCaseViewTest` fails on this branch**, on `SearchCriteria.OtherCaseReferences` (empty instead of
  `000MC001`). It fails in the same way with the PoC's external events switched off and with the base branch's
  `CivilCaseView` put back, so the PoC's view and events are not the cause. It is probably already failing on the base
  branch, but that was not confirmed on a clean checkout.
- **Events through data-store.** `ext:mpRespond` and `ext:mpDecide` have handlers (`MultipartyEvents`), switched off
  with `civil.multiparty-poc.external-events`, because they have no `CaseEvent` or `AuthorisationCaseEvent` rows yet
  and ExUI has no `CIVIL` entry in `DECENTRALISED_CASE_TYPE_CONFIG`. The screens call the same actions directly.
- **Directions questionnaires, notifications and documents** are not rebuilt for the divergent journey; they are listed
  as still relying on the projection.
- **Search, CDAM, work allocation and notifications** are not covered by the policy; see the route table in
  [access-control.md](access-control.md#every-route-by-which-case-data-leaves-the-service).

## Running the tests

```bash
./gradlew test --tests 'uk.gov.hmcts.reform.civil.multiparty.*'
./gradlew integration --tests 'uk.gov.hmcts.reform.civil.multiparty.*'   # Testcontainers Postgres
```

In the workspace devcontainer, Java only reaches `127.0.0.1` with the IPv4 stack, and Testcontainers needs the Docker
Desktop host:

```bash
export JAVA_TOOL_OPTIONS=-Djava.net.preferIPv4Stack=true
export TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal TESTCONTAINERS_RYUK_DISABLED=true
```

## Open points

- For the architect: whether witnesses and experts belong in the data model (they are in it, unused by any rule) and
  whether groups of groups are real (not modelled; a `parent_group_id` would add them).
- Joint claimants deciding differently: the PoC makes claimants on one claim decide together, and two firms acting for
  claimants on one claim must agree. Whether that matches practice for group claims needs a product decision.
- Splitting a joint claim when a defendant needs to answer claimants differently (CPR 3.1(2)(f)) is not modelled.
- Caseman: cases that do not fit four party slots cannot be handed over as things stand ([migration.md](migration.md)).
- The case history snapshot (`case_event.data`) is written from a case view load during the submission; the PoC avoids
  putting one user's view in it by building per-user fields on reads only. The runtime could make this explicit.
- Pilot practice directions (PD 51R, 51ZB, 51ZE) were not checked; some time limits in the rules table may differ there.
