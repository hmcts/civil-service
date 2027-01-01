# Running civil locally on rse-cft-lib

`./gradlew bootWithCCD` runs this service with a local CCD stack ([rse-cft-lib](https://github.com/hmcts/rse-cft-lib)), with cftlib's `wa` (work allocation) and `hmc` (hearings) features:

| Service | Where |
|---|---|
| civil-service | http://localhost:4000 |
| ExUI | http://localhost:3000 |
| CCD data store, definition store, user profile | :4452, :4451, :4453 |
| Manage case assignment (AAC) | :4454 |
| Case document AM (CDAM) | :4455 |
| Role assignment (AM) | :4096 |
| IDAM simulator | :5062 |
| cftlib runtime: S2S simulator, dm-store, IDAM `/loginUser`, HMI | :8489 |
| Camunda | http://localhost:8999 (cockpit login `admin` / `admin`) |
| Work allocation: task management, case event handler, workflow API, task monitor | :8087, :8088, :8099, :8077 |
| Hearings: hmc-cft-hearing-service, HMI inbound and outbound adapters | :4561, :4559, :4558 |
| Service Bus emulator | :5672 (AMQP) |
| Wiremock | http://localhost:8765 |
| Postgres | :6432 (`postgres` / `postgres`; civil's database is `cmc`) |

Nothing reaches AAT, so no VPN is needed.

## What it sets up

- **CCD definitions:** the CIVIL and GENERALAPPLICATION JSON in this repo's `ccd-definition/`, with callbacks to this service, or the checkout named by `CIVIL_CCD_DEFINITIONS_DIR`. Without `ccd-definition/SOURCE_OF_TRUTH` it downloads them from civil-ccd-definition instead, at `CCD_DEFINITION_BRANCH` (default `master`). Like preview, it leaves out `*-prod.json` and the shuttered authorisations.
- **Business processes:** the BPMN files in `src/main/resources/camunda`, deployed to Camunda once it is up.
- **Work allocation:** civil-wa-task-configuration's DMNs, deployed with the tenant `civil`. It uses `WA_TASK_CONFIGURATION_BRANCH` (default `master`), or the folder of DMNs named by `CIVIL_WA_DMNS_DIR`. cftlib delivers each case event whose definition publishes it to wa-case-event-handler, so tasks appear in Camunda and task management as they would in an environment. As in AAT, WA's system user has `caseworker-civil` and `caseworker-civil-systemupdate` (`RSE_LIB_WA_SYSTEM_USER_ROLES`), which let task management read the case to configure its tasks.
- **Hearings:** cftlib runs HMC on the Service Bus emulator. This service calls it at `HMC_API_URL` and receives hearing updates on the `hmc-to-cft` topic, through the subscription in `src/cftlib/servicebus.json`. HMI is a stand-in in cftlib's runtime that accepts each request; tests list a hearing, or have HMI reject a request, through the cftlib API. The system update user holds the `hearing-manager` and `hearing-viewer` roles HMC checks.
- **Users:** the professional users civil's Playwright tests sign in as (`hmcts.civil+organisation.*`), the system update user, the PRD admin and the cross-access user. All have the password `password`. See `src/cftlib/java/.../CivilCftlibConfig.java`.
- **Stand-ins for services outside CCD:**
  - Wiremock serves [civil-wiremock-mappings](https://github.com/hmcts/civil-wiremock-mappings) (fees, Docmosis, PRD, location ref data, send-letter, SendGrid and more), plus the stubs in `src/cftlib/wiremock` for GOV.UK Notify and the payments service request.
  - cftlib's runtime stands in for dm-store, keeping documents as files under `build/cftlib/dm-store`, and answers IDAM's `/loginUser`, which civil's Playwright tests sign in with and the IDAM simulator lacks.

Everything under `src/cftlib` runs only under cftlib. It holds configuration, and stand-ins only for what is particular to civil, such as its GOV.UK Notify client.

## Elasticsearch: empty on the version we pin

**On the version we pin, Elasticsearch runs but nothing fills it. Upgrading fixes it.** Two details
matter, because the upstream README describes a newer setup than ours.

We pin rse-cft-lib `0.19.2639` in `build.gradle`, which runs the docker mode: a real
`docker.elastic.co/elasticsearch/elasticsearch:9.2.4` container. rse-cft-lib creates the indices by
calling CCD definition-store's global search endpoint (PR 2484), which is why they exist with the
right names, but populating them is CCD's logstash and the generated compose has no logstash in it.
So every search returns nothing.

Newer rse-cft-lib replaces that container with a **stub that answers CCD's searches from Postgres
directly** (PR 2767, "Run cftlib without docker", October 2026). With no index to fill there is no
indexing lag and search simply works. Our pinned version does not have it: the plugin exposes no
no-docker flag. **If local Elasticsearch search matters to you, upgrade the plugin rather than
looking for a logstash to switch on.** There is not one.

Read the upstream README with that split in mind. Its "elasticsearch stub" section describes the
newer mode, not what you get here, and an earlier Elasticsearch 9 attempt (PR 2325) was closed as
superseded, so neither is evidence that search works on our pin.

Until the upgrade, the indices exist and stay empty:

```bash
curl -s 'http://localhost:9200/_cat/indices?v&h=index,docs.count'
# civil_cases-000001                0
# generalapplication_cases-000001   0
# global_search-000001              0
```

So anything that **finds** cases by searching finds nothing:

- `CaseReadyBusinessProcessSearchService`, the business process poller
- the scheduled jobs: hearing fee, evidence upload, judgment buffer, defendant response and the rest
- the migration framework's case selection
- anything else extending `ElasticSearchService`, which is around 25 services

**This fails silently.** A scheduled job runs, searches, finds nothing and reports success. It looks
like a pass. If you are testing anything sweep-shaped, use a preview, not cftlib.

Everything driven by an event, a callback or a direct read by case id works normally, because none
of it searches: CCD callbacks, Camunda external tasks, `/serviceHearingValues`, the hearing notice
path. That is why business processes still complete here. The poller is a backstop; the primary
dispatch emits the Camunda message directly.

In short, **cftlib runs journeys, not sweeps**.

## Checking the stack

`./gradlew cftlibTest` starts the same stack and runs `src/cftlibTest` against it, in about five minutes:
- the claimant solicitor starts `CREATE_CLAIM_SPEC`, which runs this service's about-to-start callback against the imported definition;
- the CIVIL and GENERALAPPLICATION case types are in CCD;
- civil's business processes are deployed to Camunda;
- this service stores a document through CDAM and cftlib's dm-store and reads it back;
- tests can sign in through cftlib's `/loginUser`;
- `MOVE_TO_DECISION_OUTCOME` runs its business process in Camunda to the end;
- a hearing HMI cannot list makes this service trigger `REVIEW_HEARING_EXCEPTION`, whose work allocation task is created and configured;
- `CASE_PROCEEDS_IN_CASEMAN` cancels that task, and wa-task-monitor's termination job terminates it;
- a listed hearing makes this service trigger `UPDATE_NEXT_HEARING_DETAILS`, whose callback reads the hearing back from HMC, and work allocation reconfigures the case's tasks.

`CivilIntegrationsCftlibTest` holds these journeys. Its cases are written straight into the data store with only the fields the events read, so they start part way through a claim.

It is not part of `check`, since it needs Docker and access to `hmctsprod.azurecr.io` (`az acr login --name hmctsprod`).

## Running civil's Playwright tests against it

In civil-ccd-definition, create `.env.tests.local` (it is gitignored) pointing the tests at the local services:

```properties
ENVIRONMENT=preview
URL=http://localhost:3000
CIVIL_SERVICE_URL=http://localhost:4000
CCD_DATA_STORE_URL=http://localhost:4452
# The Playwright tests sign in with IDAM's /loginUser, which cftlib's runtime answers from the
# IDAM simulator on 8489. The API tests use OAuth2 /o/token instead, which 8489 does not serve:
# for those set IDAM_API_URL=http://localhost:5062. See the note below.
IDAM_API_URL=http://localhost:8489
IDAM_WEB_URL=http://localhost:5062
IDAM_TEST_SUPPORT_API_URL=http://localhost:5062
SERVICE_AUTH_PROVIDER_API_BASE_URL=http://localhost:8489
AAC_API_URL=http://localhost:4454
PAYMENT_API_URL=http://localhost:8765
DM_STORE_URL=http://localhost:8489/dm-store
WIREMOCK_URL=http://localhost:8765
DEFAULT_PASSWORD=password
SYSTEM_USER_PASSWORD=password
# Required, or the harness exits immediately with
# "CCD_API_GATEWAY_IDAM_CLIENT_SECRET is not configured". The IDAM simulator does not
# validate it, so any value works.
CCD_API_GATEWAY_IDAM_CLIENT_SECRET=ccd_gateway_secret
PLAYWRIGHT_TEST_SPEED=fast
PLAYWRIGHT_WORKERS=1
PLAYWRIGHT_RETRIES=0
PLAYWRIGHT_EXUI_RETRIES=0
PLAYWRIGHT_IDAM_RETRIES=0
PLAYWRIGHT_RUN_DATA_SETUP=false
PLAYWRIGHT_RUN_EXUI_USER_DATA_SETUP=false
PLAYWRIGHT_RUN_CUI_USER_SETUP=false
PLAYWRIGHT_RUN_CUI_USER_DATA_SETUP=false
```

### Running the API tests against it

The `e2e/tests/api_tests` suites authenticate with OAuth2 rather than `/loginUser`, so they need one
change to the block above:

```properties
IDAM_API_URL=http://localhost:5062
```

Port 8489 serves `/loginUser` and `/details` but returns 404 for `/o/token`, which is what the API
steps call. With 8489 the run retries five times and then fails with
`Expected status: 200, actual status: 404 ... /o/token`. Port 5062 answers it.

Then, from civil-ccd-definition:

```bash
set -a; source .env.tests.local; set +a
npx codeceptjs run e2e/tests/api_tests/<suite>_test.js \
  --override '{"plugins":{"allure":{"enabled":false}}}' --verbose
```

The `--override` is needed because the `yarn test:api-*` scripts pass `--plugins allure`, and
`allure-codeceptjs` is not installed.

Then run the civil-service smoke tests, which take about 35 seconds:

```bash
yarn playwright test --project civil-service-master-pr-smoke --no-deps
```

## Decentralised CCD

`CIVIL_DECENTRALISED_ENABLED=true ./gradlew bootWithCCD` keeps CIVIL and GENERALAPPLICATION cases in this service's database, as preview does on the decentralised branch.

## Troubleshooting

- **An event is refused with "This action cannot currently be performed because it has either
  already been completed or another action must be completed first":** that is `EventAllowedAspect`,
  a flow state check, not the business process guard. Usually the claim never issued. Check
  `claimIssuedPaymentDetails`: on a working run it has `"status": "SUCCESS"`, and if it only has a
  customer reference the payment never completed. See the LaunchDarkly note below, because the API
  test harness only sends the payment update when `pba-version-3-ways-to-pay` is on.

- **A step fails with a 401 on `/o/token`:** the user is not provisioned in the IDAM simulator.
  `CivilCftlibConfig` creates the professional users, the system update user, the PRD admin, the
  cross access user and the judge. Anyone else has to be added there.

- **A 422 from CCD saying `Field is not recognised` is usually a feature flag, not the schema.**
  Two code paths often exist for the same thing, one behind a flag, and the CCD definition follows
  only one of them. `CREATE_SDO` fails this way with the flag off: civil-service fills
  `fastTrackHousingDisrepair.input1` to `input4`, which the definition dropped when Other Remedy
  shipped. Grep `FeatureToggleService` for a flag covering the area before looking at the
  definition, the fixture or the model, and check it with
  `curl -s http://localhost:4000/testing-support/feature-toggle/<key>`.

- **Feature flags are not neutral here.** `bootWithCCD` used to run LaunchDarkly offline, which makes
  every flag fall back to `false`. That is a behavioural choice, not an absence of one, and it
  diverges from every deployed environment. Flags now come from `src/cftlib/launchdarkly-flags.json`
  via `launchdarkly.file`, with offline mode off, because the SDK disables every data source in
  offline mode including the file one. Add a flag to that file when a local journey diverges from a
  preview because of it.

- **`DB not yet available...` repeats forever:** the shared `cftlib` Postgres volume was created by a different major version. civil uses Postgres 15, as dtsse-ccd-config-generator's e2e does. `RSE_LIB_CLEAN_BOOT=1` recreates the containers and their data.
- **`/health` returns 405:** one health indicator fails against a library version on cftlib's classpath. `/health/liveness` and `/health/readiness` work.
- **Startup hangs in a Flyway migration:** a `CREATE INDEX CONCURRENTLY` migration waits on a transactional Flyway lock. bootWithCCD sets `SPRING_FLYWAY_POSTGRESQL_TRANSACTIONAL_LOCK=false`, as preview does.
