# Multiparty proof of concept (CFTD-109)

A working model, inside civil-service, of a case with any number of parties and claims, where each defendant's
position moves separately. It sits on the decentralisation branch (`civil-decentralised-submission-handler`).

The code is in `src/main/java/uk/gov/hmcts/reform/civil/multiparty`.

| Sub-task | What there is | Where to read |
|---|---|---|
| CFTD-110 Data model | Nine tables, entities, seed cases, numbered fields rebuilt on read | [data-model.md](data-model.md) |
| CFTD-111 State model | Three small machines, replayed journeys | [state-model.md](state-model.md), [cpr-rules.md](cpr-rules.md) |
| CFTD-115 Access control | One policy used by every read and write | [access-control.md](access-control.md) |
| CFTD-114 Migration | Conversion of 1v1, 1v2 and 2v1 cases, and what it cannot recover | [migration.md](migration.md) |
| CFTD-112 Solicitor screen | One page per case showing every party the firm acts for | [screens.md](screens.md) |
| CFTD-113 Citizen slice | The same page for an unrepresented defendant among twenty | [screens.md](screens.md) |
| CFTD-116 Divergent 1v2 response | Two defendants answer differently and the case stays online; the existing defendant response event moves the lines | [screens.md](screens.md), below |

[claimant-divergence.md](claimant-divergence.md) compares this PoC with the other CFTD-109 branch on the one
point where they differ, what happens when claimants on a claim diverge, and sets out what the rules say.

## Running it

Unit tests need nothing: `./gradlew test --tests '*multiparty*'`.

Integration tests start their own database: `./gradlew integration --tests '*Multiparty*'`.

The PoC's own events (`ext:actOnClaim`, `ext:reviewClaims`) and its JSON endpoints under `/multiparty` exist only
with `multiparty.enabled=true`. `POST /multiparty/cases/{ref}/lines/{id}/actions` writes the tables directly, outside
a CCD event (no case lock, no history entry, no CCD state change); it is there for the demo page and the tests.
Anything a user does from Manage Cases goes through an `ext:` event.

The screens are served at `/testing-support/multiparty` when the service runs with `testing.support.enabled=true`
and `multiparty.demo.enabled=true`. Press "Reset the seed cases" first. The page lets you choose who to be, so it
is off unless both properties are set.

## Existing events

With `multiparty.record-events.enabled=true` (off by default) and `civil.decentralised.enabled=true`,
`MultipartyCaseEventHook` runs inside every saved CIVIL event. The existing handlers run unchanged and still write
the numbered fields.

- A case gets its rows the first time `DEFENDANT_RESPONSE` or `DEFENDANT_RESPONSE_SPEC` is saved on it. It is
  converted as it stood before anyone responded, and each response is then taken on that defendant's own line.
- Every later event copies the numbered fields it may have changed into the tables and logs any that would read
  differently from the tables. See [migration.md](migration.md).

`MultipartyDefendantResponseIntegrationTest` runs the real `RespondToClaimCallbackHandler` for two defendants with a
firm each, stores what it returns and calls the hook as the runtime would. When only the first responds, the
existing journey returns no new state and no date for the claimant; the first defendant's line is awaiting the
claimant with its own deadline, and the second is still awaiting a response. A later event that renames the first
defendant reaches the tables.

The test calls the hook itself; the hook has not been run by the runtime in a real event submission. The claimant's
reply to a single line has no existing event to come from, so it is reachable only through the PoC's own endpoint.

### What the hand-coded model costs today

Counted by another session on civil-service `8571b76829` and civil-ccd-definition `4a7b8a64a`, as the baseline for
a before and after:

| Measure | Count |
|---|---|
| References to the multiparty scenario constants | 476 in 98 files |
| Scenario-check calls | 252 in 135 files |
| Switches on the scenario | 34 |
| `respondent2SameLegalRepresentative` checks | 86 |
| Main files that mention `respondent2` | 313 of 3,784 |
| Classes duplicated for the second slot | 37 |
| CCD fields that are second-slot fields | 138 of 2,006 |

## What is not done

- One screen is launched from Manage Cases: the `ext:actOnClaim` event opens the page and saves each line action
  as a CCD event ([service-owned-screens.md](service-owned-screens.md)). Its page is served by civil-service as a
  demo stand-in for a frontend. Claim creation and adding parties have no screen.
- The real endpoints (`/multiparty/cases/...`) take the user from the token, but have only been driven in tests
  with the user resolver replaced.
- Only `ext:actOnClaim` writes the derived CCD state back to the case, and no existing event handler reads the new
  tables. The
  numbered fields are rebuilt on read only. Only the defendant response events move a line; every other existing
  event syncs party details and two dates but not the line's step, so a case that goes on through the existing
  journey drifts from its lines' states.
- Claim-level actions (listing, hearing, decision, stay) exist in the model and its tests but have no endpoint.
- The state model now runs from creation to the final order ([state-model.md](state-model.md)) and every CIVIL
  event is set against it ([event-coverage.md](event-coverage.md)). Sixteen user events bear on the journey and
  are not modelled; each needs a stored fact, not a step.
- Search and document access are not covered: see [access-control.md](access-control.md).
