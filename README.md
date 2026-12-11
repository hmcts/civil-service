# civil-service

Civil CCD Callback Service.


### Contents:

- [StateFlow diagrams](#stateflow-diagrams)
- [Scheduled jobs](#scheduled-jobs)
- [Database schema diagram](#database-schema-diagram)
- [Building and deploying application](#building-and-deploying-the-application)
- [Performance profiling and GC configuration](#performance-profiling-and-gc-configuration)
- [Pact or contract testing](#pact-or-contract-testing)
- [Adding Git Conventions](#adding-git-conventions)
- [Scheduler Framework](docs/scheduler-framework.md)
- [Handler Decomposition](docs/handler-decomposition.md)

## StateFlow diagrams

Visual snapshots of the automated journey logic are generated from the live StateFlow configuration. The diagrams below update automatically via the `Refresh StateFlow diagrams` GitHub Action after any change to the transition builders.

#### Draft to Submission
![Draft to Submission](docs/draft_flow.svg)

#### Claim Issue & Notification
![Claim Issue & Notification](docs/issue_flow.svg)

#### Awaiting Defence & Divergence
![Defence Waiting & Divergence](docs/response_flow.svg)

#### Post-Response Outcomes & Settlement
![Post-Response Outcomes & Settlement](docs/post_response.svg)

Each image links to an SVG whose source (`docs/*.mmd`) is produced by `python3 scripts/export_stateflow_transitions.py`. If you need the narrative in text form, see `docs/stateflow_transition_catalogue.md` or the structured `docs/stateflow/transition_catalogue.json`.

- Per-state allowed CCD events: [flowstate_allowed_events.md](docs/flowstate_allowed_events.md)
- Spec-only allowed CCD events: [flowstate_allowed_spec_events.md](docs/flowstate_allowed_spec_events.md)

#### Predicate Business Rules

Generated business rules from flowstate predicates in
- Composed & Atomic predicate rules: [business-rules.md](docs/business-rules.md)

## Email notification catalogue

Every Camunda notifier, the parties it contacts, the Gov.Notify templates it uses, and the BPMN/CCD entry points are tracked in [`docs/email-notifications.md`](docs/email-notifications.md). The table is generated automatically by `scripts/generate_email_notifications_table.py`, which walks the notifier/aggregator/generator hierarchy, reads template IDs from `src/main/resources/application.yaml`, and links the referencing BPMN files from `src/main/resources/camunda`.

The same data is published via GitHub Pages at https://hmcts.github.io/civil-service/email-notifications.html.
Source changes on `master` cause the updater to create or refresh a documentation PR on
`automation/email-notification-docs`. Publication follows normal review and merge of that PR;
there is a freshness gap until it is merged. Civil maintainers should monitor these PRs alongside updater failures.

<details>
<summary>Regeneration, verification, and automation setup</summary>

Use Python 3.12. The generator and its tests use only the standard library. Place a local checkout of
`civil-ccd-definition` alongside this repository. It holds both the Civil and the General Application
definitions (`ccd-definition/generalapplication`). For reproducible results, use the exact revision
recorded in `.github/email-docs-sources.json` (which can be inspected with
`python3 -B scripts/email_docs.py refs`). Do not change a checkout containing unrelated work; a separate
local snapshot of the recorded definition revision can also be supplied.

Once `ccd-definition/SOURCE_OF_TRUTH` is in this repository, the definitions are read from the in-repo
`ccd-definition/civil` and `ccd-definition/generalapplication` instead: no checkout is needed, the
manifest is no longer read or recorded, and changes to those folders count as documentation inputs.

Regenerate both committed documents with explicit local roots:

```bash
python3 -B scripts/email_docs.py generate --mode write \
  --civil-root ../civil-ccd-definition/ccd-definition \
  --ga-root ../civil-ccd-definition/ccd-definition/generalapplication
```

Use `--mode sync` with the same arguments to check the files without modifying them. `--mode report`
reports drift without treating it as a failure and is used for source-only changes awaiting a follow-up
documentation PR. Both modes leave the repository documents unchanged. Invalid inputs and generation errors
still fail in every mode.
The helper always uses `src/main/resources/camunda`, explicit CCD roots, and the catalogue's Notify service ID.
It does not fetch inputs: ensure the supplied directories contain the recorded revisions and no local definition edits.

To intentionally refresh the CCD revisions, first prepare the desired local checkout, then run
`python3 -B scripts/email_docs.py record --civil-checkout ../civil-ccd-definition`
and regenerate. Include the manifest and both documents together in the PR. This command deliberately records
the selected revisions; the automated updater retains existing pins when unchanged documents still reproduce.

Need to focus on a single CCD event (or a handful)? Pass one or more `--ccd-event` filters to keep only rows whose
CCD event column contains the provided substring, e.g.

```bash
python3 -B scripts/generate_email_notifications_table.py \
  --bpmn-root src/main/resources/camunda \
  --ccd-definition-root ../civil-ccd-definition/ccd-definition \
  --ga-ccd-definition-root ../civil-ccd-definition/ccd-definition/generalapplication \
  --ccd-event DEFENDANT_RESPONSE_SPEC \
  --output /tmp/email-notifications-filtered.md \
  --html-output /tmp/email-notifications-filtered.html
```

By default, the standalone generator writes `docs/email-notifications.html`, which mirrors the Markdown
but adds a CCD event dropdown for interactive filtering in a browser. Use `--html-output /path/to/file.html`
to change the destination, as in the filtered example above, or `--html-output ""` to skip generating it.

An explicitly supplied CCD root must exist, be a directory, and contain usable CaseEvent ID/Name definitions.
IDs and names must be non-blank strings; surrounding whitespace is removed and unusable entries are ignored.
An explicit root with no usable definitions fails before either output is changed. When CCD arguments are
omitted, the standalone generator tries sibling checkouts and warns if optional labels are unavailable,
including when a sibling directory exists but contains no usable definitions. CI always supplies both roots.
BPMN inputs accept a repository root, resources directory, or a directory containing BPMN files. Each file
must contain BPMN 2.0 definitions. Collaboration-only diagrams, annotations and non-executable placeholders
without flow nodes are skipped with a warning. At least one usable process must remain across the input directory;
an empty executable process is an error. In files containing process flow, every process,
recognised flow node (including nested nodes) and message must have a non-blank ID, unique among those elements.
Message-start references must resolve to named messages in the same document; namespace-qualified local
references are supported. Invalid IDs or references, empty inputs, malformed XML and non-BPMN XML fail before
either output changes. Unused messages may omit their names, and timer starts do not need message references.
Data-row counts exclude Markdown's header and separator, and do not by themselves establish that event labels
or BPMN links are correct.

Run the local regression tests without downloads:

```bash
python3 -B -m unittest discover -s scripts/tests -p 'test_*email*.py'
node --test .github/scripts/*email-docs*.test.cjs
```

The PR-lifecycle and publication tests use simulated Git and GitHub clients; they do not create commits or contact GitHub.

Updating and verification share `.github/actions/email-docs`, including Python 3.12, the CCD checkout layout,
regression tests, and generation settings. Publication consumes the verified artefact. Their responsibilities are:

- **Update email notification docs:** runs after master pushes, daily at 06:23 UTC, and on manual dispatch
  against master. It checks current default-branch CCD revisions and maintains one documentation PR.
  Unrelated CCD commits do not change the manifest or refresh an unchanged pending PR. Master pins are retained
  only when generation proves they still reproduce the documents; a pending PR retains its pins when its
  source baseline and both generated files are unchanged. New pins are committed for changed output or when
  the previous pins no longer reproduce master, preserving reproducible verification.
  Only the two generated files and source manifest are committed to the automation branch. Repeated runs
  create no new commit when the generated files, recorded CCD revisions and civil-service source baseline
  are unchanged. If master advances while a documentation PR is pending, the updater refreshes that PR's
  source baseline even when the generated files are identical.
- **Verify email notification documentation:** runs on PRs and master pushes. Source-only changes validate
  generation and report pending drift. Changes to generated documents, the manifest, generator, tests,
  or email workflows require exact synchronisation of both outputs. Unrelated changes return a successful
  no-work result, so the check can be required without leaving unrelated PRs pending. An unavailable comparison
  base after a force push falls back to strict synchronisation. Manual runs are strict. Successful strict runs
  on master package the complete validated `docs` directory and retain it as an Actions artefact for up to
  90 days, subject to repository retention limits. PR and report-only runs cannot produce a publication artefact.
- **Publish email notification docs:** follows successful verification and publishes only its saved artefact
  matching the complete committed `docs` tree. This privileged workflow performs no repository checkout and
  executes no repository helpers or artefact code. It uses inline workflow code and GitHub's Git tree metadata
  to verify every archived file's path, size, mode and Git object identity before upload. It does not require
  CCD repositories or rerun generation.
  Manual publication on master can reuse an earlier successful verification artefact when the docs tree is
  identical, including after unrelated master commits. Missing, expired or mismatched artefacts are never
  replaced with an unchecked upload of `docs`. Links, unsafe paths, extra files and incomplete archives are rejected.

The updater uses the repository's existing `actions/github-script` action and
`.github/scripts/update-email-docs-pr.cjs`, with an explicit lease when updating its automation branch.
Before reusing, replacing or closing an existing update, it checks the branch's complete changed-file list
against its common ancestor with master. Unexpected files stop the run and leave the branch and PR intact
for investigation. It also refuses to replace or close a branch containing manual commits or amendments,
even when they touch only permitted files. Resolve those changes explicitly before retrying automation;
commit author metadata is an accidental-edit guard, not an authentication boundary.
If a push succeeds but PR creation or a description update fails, a retry reuses the
correct branch and repairs the PR without another commit or push. PR descriptions contain stable provenance;
run history remains available in Actions, and line-ending differences do not cause metadata updates.
It does not push directly to master. A human must review and merge the documentation PR under normal branch protection.

Before enabling the updater, a repository administrator must configure **`EMAIL_DOCS_APP_ID`** and
**`EMAIL_DOCS_APP_PRIVATE_KEY`** for a GitHub App installed on this repository with **Contents: read/write**
and **Pull requests: read/write**. Request one through PlatOps; DTSPO-34545 is the precedent and DTSPO-36344
raised this one. Access is granted per repository in the App settings, so the secrets being readable here does
not by itself grant it. An App installation token is used rather than `GITHUB_TOKEN`, whose events do not start
workflow runs, so a PR opened with it would never acquire its required checks. A fine-grained PAT is
deliberately not used: its effective permissions are the intersection of its scopes and the holder's own access,
which ties a scheduled job on master to one person. The credential is used only by the trusted
master updater. Verification and publication use read-only checkout credentials. The updater fails with an
actionable message if the secret is absent. Confirm that the bot can update the automation branch and that
both creation and subsequent updates of its PR start the required checks before relying on automation.

To recover a missed refresh, manually dispatch **Update email notification docs** on master, review the
resulting PR, and merge it. Publication then runs automatically. If necessary, manually dispatch
**Publish email notification docs** on master to reuse a retained verification artefact, without requiring CCD
availability. If that artefact has expired or the docs tree has changed, first run **Verify email notification
documentation** on master; creating a fresh verified artefact requires the recorded CCD inputs to be reachable.
Generation summaries and PR descriptions include source revisions, data-row counts, and the generated HTML
SHA-256; compare the published
HTML with the merged artefact during rollout. No deployment timestamp is inserted into generated documents.

</details>

## Scheduled jobs

The project defines a set of timer-driven Camunda and Spring schedulers that keep cases moving without manual input. The table below lists each job, its Spring scheduler name (if applicable), the external Camunda topic(s) it drives, the cadence (Quartz cron expression, UTC), and the high-level responsibility.

<!-- SCHEDULED_JOBS_TABLE_START -->
| Job | Purpose | Scheduler Name | Camunda topic(s) | Schedule (cron, UTC) | When it runs |
| --- | --- | --- | --- | --- | --- |
| Breathing space lift pending scheduler | Lifts breathing space when a saved end date has been reached. |  | `BREATHING_SPACE_LIFT_PENDING` | `0 5 0 * * ?` | Daily at 00:05 |
| Bundle creation scheduler | Builds bundles for eligible hearings each evening. | BundleCreation | `BUNDLE_CREATION_CHECK` | `0 0 21 * * ?` | Daily at 21:00 |
| Decision outcome scheduler | Moves cases awaiting judicial decisions into the decision outcome workflow. | DecisionOutcome | `MOVE_TO_DECISION_OUTCOME` | `0 40 0 * * ?` | Daily at 00:40 |
| Defendant response deadline check scheduler | Sweeps for defendants whose response deadline elapsed and triggers enforcement. | DefendantResponseDeadline | `DEFENDANT_RESPONSE_DEADLINE_CHECK` | `0 1 16 * * ?` | Daily at 16:01 |
| Evidence upload scheduler | Prompts parties to upload evidence when deadlines are approaching. | EvidenceUpload | `EVIDENCE_UPLOAD_CHECK` | `0 30 17 * * ?` | Daily at 17:30 |
| ExpiredDraftStoreScheduler | Deletes expired draft-store records in batches. | ExpiredDraftStore |  | `0 15 2 * * ?` | Daily at 02:15 |
| Full admit pay immediately no payment scheduler | Escalates full-admit cases where an immediate payment was promised but not received. | FullAdmitPayImmediatelyNoPaymentFromDefendant | `FULL_ADMIT_PAY_IMMEDIATELY_NO_PAYMENT_CHECK` | `0 0 0 * * ?` | Daily at 00:00 |
| GA doc upload notify scheduler | Sends notifications when GA supporting documents are uploaded. | GADocUploadNotifyScheduler | `GADocUploadNotifyScheduler` | `0 0 23 * * ?` | Daily at 23:00 |
| GA order made scheduler | Publishes GA order-made events to downstream services each afternoon. | GAOrderMadeScheduler | `GAOrderMadeScheduler` | `0 15 16 * * ?` | Daily at 16:15 |
| GA response deadline processor | Processes GA response deadlines, judge revisits and respondent checks. |  | `GAResponseDeadlineProcessor`<br>`GAJudgeRevisitProcessor`<br>`GARespondentResponseCheckScheduler` | `0 15 17 * * ?` | Daily at 17:15 |
| GA unless order scheduler | Enforces GA Unless Orders once the compliance deadline passes. | GAUnlessOrderScheduler | `GAUnlessOrderScheduler` | `0 0 16 * * ?` | Daily at 16:00 |
| Generate CSV and send to MMT scheduler | Produces nightly CSV/JSON exports for the mediation service (MMT). | GenerateCsvAndSendToMmt | `GenerateCsvAndSendToMmt`<br>`GenerateJsonAndSendToMmt` | `0 0 1 * * ?` | Daily at 01:00 |
| Hearing cvp link scheduler | Issues CVP/remote hearing links on a daily cadence. | HearingCvpLink | `HEARING_CVP_LINK` | `0 50 0 * * ?` | Daily at 00:50 |
| Hearing fee check scheduler | Checks for unpaid hearing fees and raises the necessary follow-up tasks. | HearingFee | `HEARING_FEE_CHECK` | `0 0 0 * * ?` | Daily at 00:00 |
| Incident retry scheduler | Retries failed external incident tasks each night. |  | `INCIDENT_RETRY_EVENT` | `0 1 23 * * ?` | Daily at 23:01 |
| Incident retry scheduler (hourly, guarded topics) | Retries incidents on retry guarded topics raised in the last 70 minutes, hourly 06:00–21:00 UTC (07:00–22:00 UK time during BST). |  | `INCIDENT_RETRY_EVENT` | `0 0 6-21 * * ?` | Hourly at the top of the hour from 06:00–21:00 |
| Judgement buffer scheduler | Processes default judgement requests once the judgement buffer period has expired. | JudgementBuffer | `JudgementBuffer` | `0 0 2 * * *` | Daily at 02:00 |
| Manage Stay WA Task Scheduler | Maintains WA tasks for stayed cases so that no follow-up is missed. | ManageStayWATask | `MANAGE_STAY_WA_TASK_SCHEDULER` | `0 20 1 * * ?` | Daily at 01:20 |
| Migrate cases scheduler | Reserved cycle to re-run large case migration batches. |  | `MIGRATE_CASES_EVENTS` | `R12/2080-01-01T00:00:00Z/P1M` | Monthly during 2080 at 00:00 UTC |
| Notify claim and claim dismissed deadline scheduler | Dismisses claims when the claim notification or claim dismissed deadline has passed. | CaseDismissed | `CLAIM_DISMISSED_DEADLINE` | `0 0 0 * * ?` | Daily at 00:00 |
| Notify claim details scheduler | Dismisses claims when the claim details notification deadline has passed. | ClaimDetailsNotificationDeadline | `CLAIM_DETAILS_NOTIFICATION_DEADLINE` | `0 1 16 * * ?` | Daily at 16:01 |
| Order Review Obligation check scheduler | Checks order review obligations and triggers outstanding actions. | OrderReviewObligationCheck | `ORDER_REVIEW_OBLIGATION_CHECK` | `0 10 1 * * ?` | Daily at 01:10 |
| Polling event emitter scheduler | Emits polling events across the day so downstream pollers stay in sync. | PollingEventEmitter | `POLLING_EVENT_EMITTER` | `0 0 8-20 * * ?` | Hourly at the top of the hour from 08:00–20:00 |
| Proof of debt scheduler | Generates proof-of-debt artefacts for COSC-linked general applications. | CoscApplicationProcessor | `CoscApplicationProcessor` | `0 0 16 * * ?` | Daily at 16:00 |
| Request for reconsideration notification check scheduler | Ensures reconsideration notifications are sent when conditions are met. | RequestForReconsiderationNotification | `REQUEST_FOR_RECONSIDERATION_NOTIFICATION_CHECK` | `0 10 0 * * ?` | Daily at 00:10 |
| Retrigger cases scheduler | Time-bounded cycle to retrigger case updates as part of the 2026 migration plan. |  | `RETRIGGER_CASES_EVENTS` | `R12/2026-01-01T00:00:00Z/P1M` | Monthly during 2026 at 00:00 UTC |
| Settlement no response from defendant scheduler | Moves settlement agreements forward when the defendant failed to respond. | SettlementNoResponseFromDefendantCheck | `SETTLEMENT_NO_RESPONSE_FROM_DEFENDANT_CHECK` | `0 0 1 * * ?` | Daily at 01:00 |
| Spec automated hearing notice scheduler | Builds automated hearing notices for Spec claims twice per day. | AutomatedHearingNotice | `AUTOMATED_HEARING_NOTICE` | `0 0 0,12 * * ?` | Twice daily at 00:00 and 12:00 |
| Take case offline scheduler | Transitions cases that must move off digital rails. | TakeCaseOffline | `TAKE_CASE_OFFLINE` | `0 1 16 * * ?` | Daily at 16:01 |
| Trial ready check scheduler | Verifies trial readiness status for outstanding cases. | TrialReadyCheck | `TRIAL_READY_CHECK` | `0 30 0 * * ?` | Daily at 00:30 |
| Trial ready notification scheduler | Sends notifications when trial readiness has been confirmed. | TrialReadyNotification | `TRIAL_READY_NOTIFICATION_CHECK` | `0 20 0 * * ?` | Daily at 00:20 |
| Unspec automated hearing notice scheduler | Builds automated hearing notices for Unspec claims twice per day. | AutomatedHearingNotice | `AUTOMATED_HEARING_NOTICE` | `0 0 0,12 * * ?` | Twice daily at 00:00 and 12:00 |
| Update General application Case management Location | Future-dated cycle to re-sync GA case management locations. |  | `RETRIGGER_GA_UPDATE_CMLOCATION_EVENTS` | `R12/2046-01-01T00:00:00Z/P1M` | Monthly during 2046 at 00:00 UTC |
| Update location | Future-dated cycle to re-sync the main case location. |  | `RETRIGGER_UPDATE_LOCATION_EVENTS` | `R12/2046-01-01T00:00:00Z/P1M` | Monthly during 2046 at 00:00 UTC |
<!-- SCHEDULED_JOBS_TABLE_END -->

Run `python3 bin/update-scheduled-jobs-table.py` whenever a BPMN or Spring scheduler is added or updated so the table stays in sync. The script reads every BPMN timer and migrated `CivilScheduler`, merges in the human-readable descriptions held in `config/scheduled-jobs.json`, and rewrites the table between the markers above. If you add a new scheduler (or change the purpose of an existing one), update the JSON file first so the generated table has meaningful text. The `Verify scheduled jobs table` GitHub Action reruns this script on `master` and fails if `README.md` would change.

## Database schema diagram

The dashboard database schema diagram is generated by statically analysing the Flyway migrations and is available in [`docs/database.md`](docs/database.md). It focuses on the Civil dashboard tables in the `dbs` schema, marking primary keys, foreign keys, and nullable columns.

## Building and deploying the application

### Dependencies

The project is dependent on other Civil repositories:

- [civil-ccd-definition](https://github.com/hmcts/civil-ccd-definition)

Camunda BPMN definitions are included in this repository under `src/main/resources/camunda/`.

The `Render BPMN diagrams` GitHub Action renders changed BPMNs and commits their PNGs
under `docs/bpmn-diagrams/` to the same repository's PR branch. Renderer or dependency
changes render all BPMNs. Fork PRs and protected branches receive the `bpmn-diagrams`
artifact only. To regenerate everything, run `workflow_dispatch` on an unprotected
working branch and include the resulting commit in a PR. If the branch advances while
rendering, the workflow leaves the output in the artifact and the newer PR run handles
it. Commit-back uses `GITHUB_TOKEN`; confirm the required Jenkins check runs on the
resulting diagram commit before merging.

To set up complete local environment for Civil check [civil-sdk](https://github.com/hmcts/civil-sdk)

### Building the application

The project uses [Gradle](https://gradle.org) as a build tool. It already contains
`./gradlew` wrapper script, so there's no need to install gradle.

To build the project execute the following command:

```bash
  ./gradlew build
```

### Performance profiling and GC configuration

The build and test pipeline is tuned for Java 25 to maximize compute efficiency, accelerate pipeline execution, and prevent resource contention across parallel tasks. Developers can switch on execution profiling and swap Garbage Collection algorithms to optimize throughput or memory consumption for specific environments.

#### Switching on build profiling

Profiling provides granular visibility into task durations, JVM configuration overhead, and resource consumption.

##### Local profiling
To profile task execution locally, enable profiling using either of the following methods:

- **Command-line flag:**
  ```bash
  ./gradlew test --profile
  ```
- **Environment variable:**
  ```bash
  GRADLE_PROFILE=true ./gradlew test
  ```
  *(Setting `GRADLE_PROFILE=true` automatically instructs `gradlew` to append `--profile` and activates test worker GC logging).*

HTML profile reports are generated in `build/reports/profile/` (e.g. `build/reports/profile/profile-YYYY-MM-DD-HH-mm-ss.html`). Open the report in any browser to inspect task-by-task execution time and configuration overhead.

##### CI profiling (Jenkins)
To collect profiling metrics during Jenkins pipeline runs:
1. In `Jenkinsfile_CNP`, set:
   ```groovy
   env.ENABLE_GRADLE_PROFILE = "true"
   ```
2. Trigger the pipeline build on your PR branch.
3. Once completed, navigate to **Build Artifacts** on the Jenkins build page to download the archived profiling reports (`build/reports/profile/**`) and GC logs (`build/reports/gc-*.log`).

##### Enabling GC logging
- **Test workers:** Enabled automatically when `GRADLE_PROFILE=true`, or explicitly via project property:
  ```bash
  ./gradlew test -PtestGcLog=true
  ```
  Logs are written to `build/reports/gc-tests-<pid>.log`.
- **Gradle runner daemon:** Add Unified GC logging to `org.gradle.jvmargs` in `gradle.properties`:
  ```properties
  org.gradle.jvmargs=... -Xlog:gc*,gc+phases=info:file=build/reports/gc-gradle.log:time,uptime,pid:filecount=3,filesize=20M
  ```

#### Swapping Garbage Collectors (GC)

Unit test worker JVMs default to **Tuned G1 GC** under Java 25. Benchmark results proved G1 to be the most efficient collector for the CI pipeline, achieving the fastest overall `Static checks / Container build` stage time (`440s` vs `483s` for ZGC) and saving over 2.5 GB of RAM across parallel test workers (<1 GB peak heap per worker) with active String Deduplication (`-XX:+UseStringDeduplication`).

Depending on system constraints or performance goals, you can swap to alternative collectors:

| Collector | Setting | Optimal Use Case / Trade-offs |
| :--- | :--- | :--- |
| **Tuned G1 GC** *(Default)* | `g1` | Minimizes peak memory consumption (<1 GB per worker) via incremental compaction and String Deduplication (`-XX:+UseStringDeduplication`); delivered the fastest overall CI pipeline stage time (`440s`). |
| **Generational ZGC** | `zgc` | Eliminates stop-the-world pauses (<1ms latency) via concurrent collection; optimal for interactive or latency-sensitive multi-core environments. |
| **Tuned Parallel GC** | `parallel` | Low GC overhead with constrained thread concurrency (`-XX:ParallelGCThreads=2`); ideal for quick, short-lived test suites. |

##### How to swap GC locally
Pass the `-PtestGc` project property on the command line:
```bash
# Run tests with Tuned G1 GC (default)
./gradlew test -PtestGc=g1

# Run tests with Generational ZGC
./gradlew test -PtestGc=zgc

# Run tests with Tuned Parallel GC
./gradlew test -PtestGc=parallel
```

##### How to change GC in `gradle.properties`
Set the `testGc` property directly:
```properties
testGc=zgc
```

##### How to change GC in CI (Jenkins)
Either commit the desired `testGc` setting in `gradle.properties` on your branch, or define the mapped environment variable in `Jenkinsfile_CNP`:
```groovy
env.ORG_GRADLE_PROJECT_testGc = "zgc"
```

#### Compact Object Headers (Java 25)
Compact Object Headers (`-XX:+UnlockExperimentalVMOptions -XX:+UseCompactObjectHeaders`) are enabled by default (`compactHeaders=true` in `gradle.properties`), reducing object headers from 128 bits to 64 bits and slashing daemon heap usage by over 60%. To disable for comparison testing, pass:
```bash
./gradlew test -PcompactHeaders=false
```

#### Running static checks alongside the unit tests

Gradle runs the tasks of one project one after another, so Checkstyle and the NullAway baseline used to start only after `test` (about 4 minutes) finished, while the CPUs were mostly idle. With `parallelStaticChecks=true` (the default in `gradle.properties`) the `test` task starts those tasks in a second Gradle process and waits for it when the tests end.

- The second process only pre-warms the work. The main build still schedules the same tasks after `test`: it skips them as `UP-TO-DATE` if they passed, and re-runs and reports them itself if they failed. A static check cannot be skipped or hidden.
- It only applies when `test` and at least one static task are in the same build (for example `./gradlew check`). `check -x test` is unchanged, and Checkstyle stays skipped when `CHECKSTYLE_SKIP=true`.
- The second process never runs Java compile or resource tasks (other than `nullAwayCompile`, which writes to its own directory). Recompiling there would rewrite `build/classes` while the test JVMs are loading from it and cause `NoClassDefFoundError`, so Checkstyle in that process uses the classes the main build has already compiled.
- The second process uses `parallelStaticChecksWorkers` workers (default `2`). Its output is in `build/reports/parallel-static-checks.log`.
- To go back to strictly sequential execution, pass `-PparallelStaticChecks=false` or set it to `false` in `gradle.properties`. The GitHub Actions `build` job sets it to `false` because its 2-CPU runners have no spare capacity.

### Running the application

#### Environment variables

You will need the following environment variables setup in your bashrc/zshrc or IntelliJ run configuration. API keys can
be found in the Azure key store.

| Name | Use | Value |
| ---- | --- | ----- |
| `DOCMOSIS_TORNADO_KEY` | [Docmosis](https://www.docmosis.com/) is our document generation service. For development purposes we have been using trial keys which can be obtained [here](https://www.docmosis.com/products/tornado/try.html). **Note:** These expire after a month. | |
| `GOV_NOTIFY_API_KEY` | [GOV.UK Notify](https://www.notifications.service.gov.uk/) is our notification service for sending emails.  | |
| `LAUNCH_DARKLY_SDK_KEY` | [LaunchDarkly](https://launchdarkly.com/) is our platform for managing feature toggles. | |
| `LAUNCH_DARKLY_OFFLINE_MODE` | Sets LaunchDarkly to use local values for flags rather than connecting to the service | `true` |
| `SPRING_PROFILES_ACTIVE` | Sets the active Spring profile | `local` |

Civil Service uses LaunchDarkly Java server SDK 7.x contexts for feature-flag evaluation. The default context has the
`user` kind and `civil-service` key, with `environment` and `timestamp` attributes; location-aware evaluations also
include `location`. The SDK client is a singleton Spring bean and is closed during application shutdown. When the SDK
is offline or LaunchDarkly is unavailable, each evaluation returns the default value supplied by the caller. Local
development can use the flag files configured in `application-dev.yaml` with offline mode enabled. No proxy or custom
network timeout overrides are configured, so the SDK defaults apply.


#### Create a Docker image

While not necessary for local development, you can create the image of the application by executing the following
command:

```bash
  ./gradlew assemble
```

Create docker image:

```bash
  docker-compose build
```

Run the distribution (created in `build/install/civil-service` directory) by executing the following command:

```bash
  docker-compose up
```

This will start the API container exposing the application's port (set to `4000` in this template app).

In order to test if the application is up, you can call its health endpoint:

```bash
  curl http://localhost:4000/health
```

You should get a response similar to this:

```
  {"status":"UP","diskSpace":{"status":"UP","total":249644974080,"free":137188298752,"threshold":10485760}}
```

### Preview environment

Preview environment will be created when opening new PR. CCD and Camunda BPMN definitions will be pulled from the latest
GitHub releases.

To access XUI visit url (make sure that it starts with `https`, otherwise IDAM won't let you log in):

- `https://xui-civil-service-pr-PR_NUMBER.service.core-compute-preview.internal`

To access Camunda visit url (login and password are both `admin`):

- `https://camunda-civil-service-pr-PR_NUMBER.service.core-compute-preview.internal`


### Functional test labels for targeted testing
There are a variety of labels that can be added to PRs for the purpose of running sub-groups of functional tests, relevant to specific journeys. All functional test labels begin with the pr_ft_ prefix.

Adding a functional test label allows the user to run a greater amount of tests relevant to the journey where changes are being made, and reduces the amount of time taken to run a build.

For example, if the label pr_ft_spec-part-admit is added to a PR, the PR will run only the API tests relevant to the Spec Part Admit journey.

It is also possible to add two labels to a PR to target multiple journeys. For example, if the labels pr_ft_spec-part-admit, and pr_ft_spec-part-admit are added to a PR, the PR will run only the API tests relevant to the Spec Part Admit, and Spec Full Admit journeys.

If no functional test label has been added to a PR, the full set of regression tests (api-nonprod) will be run.

For more details about the functional test labels available, the tests that run under each label, and the guidelines for using them, please refer to this confluence page: https://tools.hmcts.net/confluence/display/ROC/GitHub+Labels+for+Testing


## Contract testing

### Generate contracts

You can generate contracts as follows:

```
./gradlew contract
```

### Publish contracts

If you want to publish the contracts to hmcts pact broker, please set this env variable accordingly before running the
publish command.

```
export PACT_BROKER_FULL_URL=http://pact-broker.platform.hmcts.net/
```

If you want to publish the RPA contract to the PactFlow pact broker, please set this env variable accordingly before
running the publish command. By setting your env variable to this, the IDAM contract will be ignored and only the RPA
contract will be published to PactFlow.

```
export PACT_BROKER_FULL_URL=https://civil-claims.pactflow.io/
```

Before running, you should set the API token to connect to the pactflow portal as follows:

```bash
export PACT_BROKER_TOKEN=<api token here>
```

The API Token can be obtained on [Confluence](https://tools.hmcts.net/confluence/display/CU/Pactflow).

To publish your contracts:

```
./gradlew pactPublish
```

* If connecting to Pactflow, please disable the HMCTS VPN.

## Adding Git Conventions

### Include the git conventions.
 * Make sure your git version is at least 2.9 using the `git --version` command
 * Run the following command:
```
git config --local core.hooksPath .git-config/hooks
```
Once the above is done, you will be required to follow specific conventions for your commit messages and branch names.

If you violate a convention, the git error message will report clearly the convention you should follow and provide
additional information where necessary.

*Optional:*
* Install this plugin in Chrome: https://github.com/refined-github/refined-github

  It will automatically set the title for new PRs according to the first commit message, so you won't have to change it manually.

  Note that it will also alter other behaviours in GitHub. Hopefully these will also be improvements to you.

*In case of problems*

1. Get in touch with your Technical Lead so that they can get you unblocked
2. If the rare eventuality that the above is not possible, you can disable enforcement of conventions using the following command

   `git config --local --unset core.hooksPath`

   Still, you shouldn't be doing it so make sure you get in touch with a Technical Lead soon afterwards.

## Gradle Dependency Check - Running Locally
In the local environment, as of 15/12/2023 where dependency check is mandated to use version 9 or above:
https://github.com/jeremylong/DependencyCheck?tab=readme-ov-file#900-upgrade-notice

Users will now need to generate a NVD API key for themselves in order to run some gradle dependency commands:
https://nvd.nist.gov/developers/request-an-api-key

Example
```
./gradlew -DdependencyCheck.failBuild=true -Dnvd.api.check.validforhours=24 -Dnvd.api.key=<YOUR_API_KEY_HERE> dependencyCheckAggregate
```

If you're seeing errors when pulling images, run the following command:

If you're seeing errors after importing bpmn files then run it again.
XUI will be running on http://localhost:3000/

After creating a case in XUI, complete the payment using service request.
To update the payment success callback on a created case, please use [[civil-operation]](https://github.com/hmcts/civil-operations/)
http://rpe-service-auth-provider-aat.service.core-compute-aat.internal/testing-support/lease to generate token
then use http://localhost:4000/service-request-update-claim-issued endpoint with above token and then
update body with case id and payment reference no

## Development / Debugging Environment - Preview with Mirrord

  As an alternative for a development environment there is a procedure in place where after running the command
below the required services for Civil are created in Preview under the developer's name, so these will be exclusively
for the named developer use.

While connected to the VPN simply run one of the below commands from your project's (civil-service) folder:
Note: be sure to have Docker running
```shell
./bin/dev-setup/start-devuser-preview-environment.sh
```
You can optionally specify branches for CCD definitions and WA DMN definitions like below or leave them blank to use master.

```shell
./bin/dev-setup/start-devuser-preview-environment.sh ccdBranchName dmnBranchName
```
If you want to clean up the environment just run:

```shell
npx @hmcts/dev-env@latest --delete
```

Once the pods are up and running you can connect to them using a plugin called Mirrord on Intellij.
https://mirrord.dev

Most times, by just enabling the Mirrord plugin and running the application in debug mode a popup will come for you to select the target pod running civil-service.
In some setups you will need a mirrord config file specifying the pod as below.

The script should create a /.mirrord/.mirrord.json config file under the project's root directory.

Specifically for civil-service you might need to exclude a flyway environment variable to allow the startup process to run without errors.
For that you should have such file as this:

```json
{
  "feature": {
    "network": {
      "incoming": "steal",
      "outgoing": true
    },
    "fs": "read",
    "env": {
      "override": {
        "REFERENCE_DATABASE_MIGRATION": "false"
      }
    }
  },
  "target": {
    "path": {
      "pod": "Your civil-service pod ID"
    },
    "namespace": "civil"
  },
  "operator": false,
  "agent": {
    "flush_connections": false,
    "startup_timeout": 300,
    "namespace": "civil"
  }
}
```
## Point CCD definitions to a specific branch

Add the following label to your GitHub PR.

```
civilDefinitionBranch:????

where ???? is the branch name you want to point to. e.g civilDefinitionBranch:DTSCCI-1699

"disableWiremock" label to disable WireMock stubs and point API endpoints to real AAT instances.
By default, preview environments use WireMock for external services (fees-api, send-letter,
role-assignment, etc.). Add this label when you need to test against live AAT services.
```

## [Scheduler Framework](docs/scheduler-framework.md)

Detailed documentation on core components, safety mechanisms, and instructions for creating new schedulers can be found in [docs/scheduler-framework.md](docs/scheduler-framework.md).

## [Handler Decomposition](docs/handler-decomposition.md)

The convention for breaking business logic out of CCD callback handlers into task classes, including package layout, the testing rule and when the pattern does not apply, is in [docs/handler-decomposition.md](docs/handler-decomposition.md). Read it before picking up a [DTSCCI-365](https://hmcts.atlassian.net/browse/DTSCCI-365) subtask.

## Null-safety baseline

`./gradlew nullAwayBaseline` runs NullAway in WARN mode against production Java
sources under `uk.gov.hmcts`. It also runs as part of `check` and `build`.
The log prints `NullAway warning count (src/main/java): <count>` on every run,
including when analysis is up to date. Full compiler diagnostics are saved to
`build/reports/nullaway/diagnostics.txt` instead
of printing each warning in the console. If analysis compilation fails, its
diagnostics are also printed in the console and the build fails.
Use `./gradlew nullAwayBaseline --rerun-tasks` to force a fresh analysis.

Analysis compiles into `build/classes/nullaway`, outside application outputs.
Normal compilation retains `-Werror`; the analysis compilation omits it and
only enables the NullAway Error Prone check. Test sources are excluded from the
production baseline. Warnings are observations, not a build threshold.
The analysis uses command-line javac to redirect diagnostics. Gradle supports
up-to-date checks for this task but disables build-cache reuse with an explicit
compiler executable.

## License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details
