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
screens for the representative and the citizen.

**Run end to end on cftlib with ExUI**, on the decentralised runtime ([screens.md](screens.md#on-the-local-stack)): ExUI
shows each firm its own "Parties and claims" tab, sends "Respond for parties" and "Decide on responses" to the service's
screens, and the screens submit through data-store, so CCD records each event in the case history and the handler moves
the CCD state to the derived one. [e2e/walkthrough.cjs](e2e/walkthrough.cjs) drives it in a browser as six users and
passed its 13 checks; [e2e/walkthrough-http.cjs](e2e/walkthrough-http.cjs) checks the same journeys without a browser
and passed its 19. Screenshots from the browser run are in [screenshots/local-stack](screenshots/local-stack).

Not met, or only partly:

- **Directions questionnaires, notifications and documents** are not rebuilt for the divergent journey; they are listed
  as still relying on the projection.
- **Search, CDAM, work allocation and notifications** are not covered by the policy; see the route table in
  [access-control.md](access-control.md#every-route-by-which-case-data-leaves-the-service).

## Running it locally

The PoC runs on cftlib with ExUI, on the decentralised runtime:

```bash
az acr login --name hmctsprod     # ExUI's image; the decentralised redirect needs a recent one (late 2026)
CIVIL_DECENTRALISED_ENABLED=true CIVIL_MULTIPARTY_POC=true CIVIL_CFTLIB_FEATURES=none \
  RSE_LIB_XUI_MO=off ./gradlew bootWithCCD
```

On a machine with about 4 GB free for the stack (the workspace devcontainer, with VS Code taking the rest of 8 GB),
cftlib's process mode leaves Elasticsearch out (its stub answers search from Postgres), and the JVM needs capping. Start
the stack once as above so cftlib creates its Postgres and ExUI containers, stop it, stop the
`cftlib-ccd-elasticsearch-1` container, compile first (`./gradlew compileJava compileCftlibJava`), then:

```bash
JDK_JAVA_OPTIONS="-Xmx2300m -XX:MaxMetaspaceSize=800m -XX:ReservedCodeCacheSize=128m -Xss512k -XX:+UseSerialGC \
  -XX:TieredStopAtLevel=1" \
CIVIL_DECENTRALISED_ENABLED=true CIVIL_MULTIPARTY_POC=true CIVIL_CFTLIB_FEATURES=none \
RSE_LIB_DEPENDENCY_MODE=process RSE_LIB_ES=stub RSE_LIB_XUI=off RSE_LIB_XUI_MO=off \
RSE_LIB_DB=external RSE_LIB_DB_HOST=localhost RSE_LIB_DB_PORT=6432 RSE_LIB_DB_USERNAME=postgres \
RSE_LIB_DB_PASSWORD=postgres \
  ./gradlew bootWithCCD -Dorg.gradle.jvmargs="-Xmx768m -XX:MaxMetaspaceSize=768m"
```

The ExUI container from the first start keeps running and keeps its `DECENTRALISED_CASE_TYPE_CONFIG`. Don't run other
Gradle builds while the stack is up on such a machine: the kernel kills the cftlib JVM. If GitHub is unreachable,
`CIVIL_WIREMOCK_MAPPINGS_DIR` points wiremock at a local civil-wiremock-mappings checkout instead of downloading it.

- `CIVIL_MULTIPARTY_POC=true` switches on the `ext:mpRespond` and `ext:mpDecide` events, sends them from ExUI to
  `http://localhost:4000/multiparty` (`DECENTRALISED_CASE_TYPE_CONFIG`), lets the screens sign in with ExUI's session
  (`ExuiSessionTokenFilter`), and seeds the cases and users (`src/cftlib/.../MultipartyPocSeeder`).
- `CIVIL_CFTLIB_FEATURES=none` leaves out work allocation (with Camunda) and hearings (with the Service Bus emulator
  and SQL Server), which the PoC does not need, so the stack fits in about 4 GB. Leave it unset for both.
- The definition rows are the `*-MultipartyPoC-nonprod.json` files in `ccd-definition/civil`, so AAT, staging and
  production never load them.

Sign in to ExUI at http://localhost:3000 with any of the "Multiparty PoC" accounts on the login page (password
`password`):

| Account | Acts for |
|---|---|
| `mp.cartwright@example.com` | Morgan Hale, the claimant in the pile-up (case 1800-0000-0000-0026) |
| `mp.aldgate@example.com` | 14 of the 22 drivers in the pile-up, on the main claim and the contribution claim |
| `mp.bramley@example.com` | 5 other drivers in the pile-up |
| `mp.hollis@`, `mp.ashdown@`, `mp.brennan@`, `mp.stowe@example.com` | the homeowner, architect, builder and brick supplier (case 1800-0000-0000-0034) |
| `mp.pennine@`, `mp.harbour@`, `mp.meridian@example.com` | the coach passengers (two firms) and the holiday company (case 1800-0000-0000-0018) |
| `mp.claimant@`, `mp.defendant@example.com` | the 1v2 case on the numbered fields (case 1800-0000-0000-0125) |
| `mp.driver22@example.com` | the unrepresented defendant in the pile-up, for the citizen screens |

Open a case at `http://localhost:3000/cases/case-details/<reference>`: the "Parties and claims" tab is built for the
signed-in user, and "Respond for parties" and "Decide on responses" go to the service's own screens and back through
CCD.

The walkthroughs start from the seeded state; [e2e/reset-seeded-cases.sh](e2e/reset-seeded-cases.sh) removes the seeded
cases (with the stack stopped) so the next start seeds them again.

```bash
# in a browser, with playwright-core from any npm install (and its Chromium, or CHROME_EXE)
PLAYWRIGHT_CORE=/path/to/node_modules/playwright-core node docs/multiparty-poc/e2e/walkthrough.cjs build/walkthrough
# without a browser
node docs/multiparty-poc/e2e/walkthrough-http.cjs
```

### Demo video

[videos/journey.ts](videos/journey.ts) records a captioned video of the journeys with the workspace's journey-video
recorder (`/cft-journey-video`), from stories written from the sub-tasks' acceptance criteria
([videos/stories](videos/stories)). With the stack up, save the seeded cases once, then record from the cft-workspace
root; each recording restores the cases first, so it can be run again without restarting the stack:

```bash
docs/multiparty-poc/e2e/seeded-cases-snapshot.sh save   # in this repo, once after a fresh start
scripts/journey-video/record <path to this repo>/docs/multiparty-poc/videos/journey.ts --out <dir>
```

The recording moves the response deadlines still running to 14 days from the day it is recorded, as the seeded ones are
fixed dates.

### What running it on the stack found

Each of these passed the unit tests and failed against the real stack, and is fixed on this branch:

| Found | Fix |
|---|---|
| CCD's import rejects an event description over 100 characters | Shorter descriptions |
| data-store maps case roles to access profiles only when the case data has `CaseAccessCategory` (capital C), so a case without it gets no case-role profiles, and the PoC's events and tab were hidden | The seeded cases carry `CaseAccessCategory` |
| data-store validates every field in the case data against the definition when an event is submitted, so the case view's undefined `mpClaims` field made every submission fail | The case view returns only defined fields; `mpBeyondNumberedModel` gained a definition row |
| civil's `RequestFilter` opens every request's input stream, after which the servlet container no longer parses a form body into parameters, so the screens saw empty forms | The screens read the form from the body themselves |
| data-store's `/case-users` needs its own IDAM system user, which the local stack does not set up | The seeder writes the CCD case roles to AM directly |
| cftlib's `/loginUser` is not served in process mode | The walkthroughs use the IDAM simulator's password grant |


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

The full-context integration tests that load a decentralised case (for example `CcdPersistenceCaseViewTest`) need the
CCD definition snapshots the runtime derives `SearchCriteria` from. CI writes them with `./gradlew dumpCCDDefinitions`
before the integration tests; locally, run that first, or start the local stack once, which writes the same files to
`build/cftlib/definition-snapshots`. Without them `SearchCriteria` comes back empty and that test fails.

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
