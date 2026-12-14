# Multiparty PoC: state model (CFTD-111)

Three small journey machines and three cross-cutting ones replace the single flow state. Combinations arise from parties
being at different steps; none is enumerated. The diagrams and counts below are generated from the transition tables in
`src/main/java/uk/gov/hmcts/reform/civil/multiparty/state/` and checked by `StateModelDocTest`, so they cannot drift
from the code.

| Machine | Runs on | Class |
|---|---|---|
| Claim | each claim | `ClaimMachine` |
| Defendant position | each defendant on each claim | `DefendantMachine` |
| Claimant position | each claimant on each claim | `ClaimantMachine` |
| Stay | each claim | `CrossCuttingMachines.STAY` |
| Breathing space | each party (a debtor, across every claim) | `CrossCuttingMachines.BREATHING_SPACE` |
| Case online | the case (Caseman takes all of it) | `CrossCuttingMachines.ONLINE` |

`ClaimEngine` applies actions: it fires the position machine, records the data the action carries, then lets the claim
move when its guards hold. The cross-cutting machines are applied as guards on everything: nothing moves on an offline
case, only settlement or discontinuance happens on a stayed claim, and breathing space blocks judgments against the
debtor.

## Counts

| | States | Transitions |
|---|---|---|
| Current `FlowState.Main` | 70 (69 per track: unspec has no `SPEC_DRAFT`, spec has no `DRAFT`) | 182 (`.moveTo(` calls; 163 distinct from-to pairs) |
| New: claim | 5 | 8 |
| New: defendant position | 6 | 15 (2 of them self-transitions that only move the deadline) |
| New: claimant position | 2 | 1 |
| New: stay, breathing space, online | 2 + 2 + 2 | 2 + 2 + 1 |
| **New, all six machines** | **19** | **29** |

A transition allowed from several states counts once per state it leaves, so the new figures are comparable with
from-to pairs. Self-transitions that only move a deadline (acknowledge, agree an extension) are counted.

The current figures come from `FlowState.java:24-94` and the 44 transition builders plus `DraftTransitionBuilder`. Of
the 70 states, 9 exist only because of the 1v2/2v1 shapes, 6 record that a payment, document or notification happened,
4 wait for a scheduler after a deadline, 2 only record an extension, 12 are named `TAKEN_OFFLINE_*` and 3 are
unreachable.

## Diagrams

<!-- machine:claim states=5 transitions=8 -->
```mermaid
stateDiagram-v2
    [*] --> PENDING_ISSUE
    PENDING_ISSUE --> ISSUED : ISSUE
    ISSUED --> IN_MEDIATION : REFER_TO_MEDIATION [statements of case closed, specified small claim]
    ISSUED --> CASE_MANAGEMENT : START_CASE_MANAGEMENT [statements of case closed, someone proceeding]
    IN_MEDIATION --> CASE_MANAGEMENT : START_CASE_MANAGEMENT [statements of case closed, someone proceeding]
    PENDING_ISSUE --> ENDED : END [every defendant's position ended, or the court ends it]
    ISSUED --> ENDED : END [every defendant's position ended, or the court ends it]
    IN_MEDIATION --> ENDED : END [every defendant's position ended, or the court ends it]
    CASE_MANAGEMENT --> ENDED : END [every defendant's position ended, or the court ends it]
    ENDED --> [*]
```

<!-- machine:defendant states=6 transitions=15 -->
```mermaid
stateDiagram-v2
    [*] --> NOT_SERVED
    NOT_SERVED --> AWAITING_PARTICULARS : SERVE_CLAIM_FORM [unspecified, particulars to follow, in time]
    NOT_SERVED --> AWAITING_RESPONSE : SERVE_CLAIM_FORM [particulars in or with the claim form, in time]
    AWAITING_PARTICULARS --> AWAITING_RESPONSE : SERVE_PARTICULARS [in time]
    AWAITING_RESPONSE --> AWAITING_RESPONSE : ACKNOWLEDGE [first time, in time, not on a counterclaim]
    AWAITING_RESPONSE --> AWAITING_RESPONSE : AGREE_EXTENSION [first time, in time]
    AWAITING_RESPONSE --> AWAITING_CLAIMANT_DECISION : RESPOND [a response allowed for the category]
    AWAITING_RESPONSE --> ENDED : REQUEST_DEFAULT_JUDGMENT [specified, time expired, no breathing space]
    AWAITING_RESPONSE --> PROCEEDING : REQUEST_DEFAULT_JUDGMENT [unspecified, time expired, no breathing space]
    AWAITING_CLAIMANT_DECISION --> PROCEEDING : DECIDE [dispute remains, or liability admitted on an unspecified claim]
    AWAITING_CLAIMANT_DECISION --> ENDED : DECIDE [not proceeding, or admission accepted with no breathing space]
    NOT_SERVED --> ENDED : END [an outcome allowed from this step]
    AWAITING_PARTICULARS --> ENDED : END [an outcome allowed from this step]
    AWAITING_RESPONSE --> ENDED : END [an outcome allowed from this step]
    AWAITING_CLAIMANT_DECISION --> ENDED : END [an outcome allowed from this step]
    PROCEEDING --> ENDED : END [an outcome allowed from this step]
    ENDED --> [*]
```

<!-- machine:claimant states=2 transitions=1 -->
```mermaid
stateDiagram-v2
    [*] --> ACTIVE
    ACTIVE --> ENDED : END [other claimants consent to a discontinuance, or the court permits]
    ENDED --> [*]
```

<!-- machine:stay states=2 transitions=2 -->
```mermaid
stateDiagram-v2
    [*] --> NONE
    NONE --> STAYED : STAY
    STAYED --> NONE : LIFT_STAY
```

<!-- machine:breathing-space states=2 transitions=2 -->
```mermaid
stateDiagram-v2
    [*] --> NONE
    NONE --> IN_BREATHING_SPACE : ENTER_BREATHING_SPACE
    IN_BREATHING_SPACE --> NONE : LIFT_BREATHING_SPACE
```

<!-- machine:online states=2 transitions=1 -->
```mermaid
stateDiagram-v2
    [*] --> ONLINE
    ONLINE --> OFFLINE : TAKE_OFFLINE
    OFFLINE --> [*]
```

<!-- totals states=19 transitions=29 -->

## The state test, state by state

A state earns its place only if, against every other state in the same machine, the actor, the available actions or the
running deadline differs.

| Machine | State | Who acts next | Actions | Deadline running |
|---|---|---|---|---|
| Claim | `PENDING_ISSUE` | Claimant (fee), court (issue) | pay, issue | none |
| Claim | `ISSUED` | Whoever the positions say | position actions; bring a Part 20 claim | each position's own |
| Claim | `IN_MEDIATION` | Mediation service | record the mediation outcome | mediation period |
| Claim | `CASE_MANAGEMENT` | Court | directions, orders, hearings (existing case progression events) | court-set |
| Claim | `ENDED` | nobody | none | none |
| Defendant | `NOT_SERVED` | Claimant | serve the claim form | 4 months from issue (CPR 7.5(1)) |
| Defendant | `AWAITING_PARTICULARS` | Claimant | serve the particulars | 14 days from the claim form (CPR 7.4(1)(b)) |
| Defendant | `AWAITING_RESPONSE` | Defendant | respond, acknowledge, extend; claimant may ask for default judgment once the deadline passes | response deadline (CPR 10.3, 15.4, 15.5) |
| Defendant | `AWAITING_CLAIMANT_DECISION` | Claimants | decide (proceed, not proceed, accept or reject an admission) | decision deadline (Civil's applicant response deadline) |
| Defendant | `PROCEEDING` | Court, at claim level | none on the position | none on the position |
| Defendant | `ENDED` | nobody | none | none |
| Claimant | `ACTIVE` | Claimant | leave or discontinue (and the actions on defendants' positions) | none of its own |
| Claimant | `ENDED` | nobody | none | none |
| Stay | `NONE` / `STAYED` | court / any party to lift | journey actions / lift, settle, discontinue | none / stay period |
| Breathing space | `NONE` / `IN_BREATHING_SPACE` | creditor / debt adviser | judgment allowed / judgment blocked | none / end of the moratorium |
| Online | `ONLINE` / `OFFLINE` | this service / Caseman | everything / nothing here | n/a |

## Rules table

Where a rule lives, in order of preference: **not modelled**, **data**, **derived**, **guard**, **separate machine**,
**state**. CPR rule numbers were checked against the live CPR pages on 14 December 2026; pilot practice directions
(PD 51R, 51ZB, 51ZE) were not fetched and are marked.

| # | Rule | Source | Lives as |
|---|---|---|---|
| 1 | One claim form can start several claims | CPR 7.3 | data: several claims per case; used to split a 2v1 case whose defendant answered differently |
| 2 | Serve the claim form within 4 months of issue | CPR 7.5(1); `claimNotificationDeadline` | guard on `SERVE_CLAIM_FORM`; deadline on `NOT_SERVED`; `END(CLAIM_FORM_EXPIRED)` once passed |
| 3 | Particulars in or with the claim form, or within 14 days after it | CPR 7.4(1) | guard choosing the target of `SERVE_CLAIM_FORM`; state `AWAITING_PARTICULARS` (its deadline differs) |
| 4 | Particulars no later than the latest time for serving the claim form | CPR 7.4(2) | guard on `SERVE_PARTICULARS` |
| 5 | Unspecified only: notify claim, then claim details | `ClaimIssuedTransitionBuilder` (`isSpec.negate()`) | category branch on `SERVE_CLAIM_FORM` only |
| 6 | Acknowledgment of service within 14 days | CPR 10.3(1) | self-transition `ACKNOWLEDGE` (data: `acknowledged`); was `NOTIFICATION_ACKNOWLEDGED` |
| 7 | Defence within 14 days of the particulars, 28 if acknowledged | CPR 15.4(1) | deadline data on `AWAITING_RESPONSE` |
| 8 | Parties may agree up to 28 more days, once | CPR 15.5(1) | self-transition `AGREE_EXTENSION` with guard; was `*_TIME_EXTENSION` |
| 9 | Defendant tells the court about the extension | CPR 15.5(2) | not modelled (the action is the notice) |
| 10 | A defence is served on every other party | CPR 15.6 | access policy: response type visible to every party on the claim |
| 11 | The responses a defendant can give | CPR 9.2, 14.2(2), 15 | data (`response_type`), guard on `RESPOND` |
| 12 | No acknowledgment on a counterclaim | CPR 20.4(3) | guard on `ACKNOWLEDGE` |
| 13 | Default judgment only if nothing filed and time expired, on the date of entry | CPR 10.2, 12.3(1)-(2) | guard on `REQUEST_DEFAULT_JUDGMENT` (still `AWAITING_RESPONSE`, deadline passed) |
| 14 | No default judgment with a pending strike-out, satisfied claim, or admission with time to pay | CPR 12.3(3) | not modelled (would be guards) |
| 15 | Specified: judgment for the sum; unspecified: amount to be decided | CPR 12.5(1), 12.5(3) | category branch on the target of `REQUEST_DEFAULT_JUDGMENT` (`ENDED` or `PROCEEDING`) |
| 16 | Default judgment against one of several defendants, carry on against the rest | CPR 12.9(1) | falls out of per-position machines; no state |
| 17 | Where the claim against one cannot be dealt with separately | CPR 12.9(2) | not modelled |
| 18 | Part 12 applies to a counterclaim, not other additional claims | CPR 20.3(3) | guard on `REQUEST_DEFAULT_JUDGMENT` |
| 19 | Additional-claim defendant who files nothing is deemed to admit | CPR 20.11 | not modelled |
| 20 | Claimant may request judgment on an admission | CPR 14.2(4)-(6) | `DECIDE(ACCEPT_ADMISSION)` to `ENDED` with a judgment row |
| 21 | Liability admitted on an unspecified claim: amount decided by the court | CPR 14.2(7) | category branch on `DECIDE(ACCEPT_ADMISSION)` to `PROCEEDING` |
| 22 | Claimant may continue for the balance not admitted | CPR 14.4(2) | `DECIDE(REJECT_ADMISSION)` to `PROCEEDING` |
| 23 | Time to pay, and the court setting the rate | CPR 14.2(6), 14.6 | data (payment terms); determination not modelled |
| 24 | No CPR deadline for a claimant's answer to a part admission (PD 7C 5.3: 28 days at the CNBC) | CPR 14; PD 7C | deadline data (28 days, as Civil does) |
| 25 | States-paid defence: claimant to say whether to go on within 28 days, otherwise stayed | CPR 15.10 | response type `STATES_PAID`; `DECIDE`; lapse triggers `STAY` |
| 26 | Stay after 6 months with no step | CPR 15.11(1) | cross-cutting `STAY` (system trigger); derived condition |
| 27 | Counterclaim needs no permission if filed with the defence | CPR 20.4(2) | guard on bringing a Part 20 claim |
| 28 | Counterclaim against a non-party needs an order adding them | CPR 20.5 | not modelled (adding a party is data plus a permission guard) |
| 29 | Contribution from a co-defendant by notice; no permission with the defence | CPR 20.6 | guard on bringing a Part 20 claim against existing parties |
| 30 | Other additional claims; no permission before or with the defence | CPR 20.7(3) | guard |
| 31 | Additional claim served within 14 days of issue | CPR 20.8(1) | deadline data on the new defendant's position |
| 32 | A person served with an additional claim becomes a party | CPR 20.10 | data (party and position rows) |
| 33 | Part 20 claims managed with the main claim | CPR 20.13 | CCD state derived from the main claims (below) |
| 34 | Part 26 does not apply to additional claims | CPR 20.3(2) | not modelled separately |
| 35 | With several defendants, the DQ stage starts when all have defended or the last defence period has expired, whichever is sooner | CPR 26.4(3) | guard on `START_CASE_MANAGEMENT` (`pleadingsClosed`) |
| 36 | Settlement stay if every party asks | CPR 26.5(1)-(2) | cross-cutting `STAY` |
| 37 | Track limits | CPR 26.9 | data/derived; the small claims limit guards `REFER_TO_MEDIATION` |
| 38 | The intermediate track is only for 1v1, 1v2 or 2v1 | CPR 26.9(7)(d) | guard on allocation (not modelled; a bigger case cannot be intermediate track) |
| 39 | Automatic mediation referral for small claims | PD 51ZE (not fetched) | guard on `REFER_TO_MEDIATION` |
| 40 | Discontinue against one or more defendants | CPR 38.2(1) | `END(DISCONTINUED)` on a defendant's position |
| 41 | One of several claimants discontinues only with the others' consent or permission | CPR 38.2(2)(c) | guard on the claimant's `END(DISCONTINUED)` |
| 42 | Permission after an injunction or interim payment; setting aside a discontinuance | CPR 38.2(2)(a)-(b), 38.4 | not modelled |
| 43 | The court may stay all or part | CPR 3.1(2)(g) | cross-cutting `STAY`, per claim |
| 44 | The court may deal with part separately | CPR 3.1(2)(f) | how a joint claim splits when claimants need different answers; not modelled |
| 45 | The court may dismiss or give judgment on a claim | CPR 3.1(2)(m) | `ClaimMachine.END` by the court |
| 46 | Breathing space moratorium | Debt Respite Scheme Regulations 2020 | cross-cutting machine on the party; guard on default judgment and judgment by admission |
| 47 | Notifications and documents at each step | `NOTIFY_*`, `GENERATE_*` handlers | not states: handlers react to transitions |
| 48 | Fee paid or failed | `CLAIM_ISSUED_PAYMENT_*` | data on `PENDING_ISSUE` |
| 49 | Bilingual response waits for translation | `RESPONDENT_RESPONSE_LANGUAGE_IS_BILINGUAL` | data guarding the claimant's decision (not modelled) |
| 50 | Contact details changed in a response | `CONTACT_DETAILS_CHANGE` | data |
| 51 | Deadline passed, waiting for a scheduler | `PAST_*_AWAITING_CAMUNDA` (4 states) | derived ("deadline passed") plus a system trigger |
| 52 | Taken offline by staff, after an SDO, SDO not drawn, past a deadline | `TAKEN_OFFLINE_*` | cross-cutting `ONLINE` machine, reason as data |
| 53 | Unrepresented or unregistered defendant at issue goes offline | `PENDING_CLAIM_ISSUED_UNREPRESENTED_*` | representation is data; whether such a case goes offline is a policy guard on `TAKE_OFFLINE` |
| 54 | Notice of change for a litigant in person | `SPEC_DEFENDANT_NOC` | data (an appointment starts); access follows |
| 55 | Hearing fee unpaid | `CLAIM_DISMISSED_HEARING_FEE_DUE_DEADLINE` | claim `END(DISMISSED)` by the system |

## Where today's states went

| New state | Current states it absorbs | Dropped as shape-specific or side-effect-only |
|---|---|---|
| Claim `PENDING_ISSUE` | `CLAIM_SUBMITTED`, `PENDING_CLAIM_ISSUED`, `PENDING_CLAIM_ISSUED_UNREPRESENTED_DEFENDANT`, `..._ONE_V_ONE_SPEC`, `..._UNREGISTERED_DEFENDANT`, `..._UNREPRESENTED_UNREGISTERED_DEFENDANT` | `CLAIM_ISSUED_PAYMENT_SUCCESSFUL`, `CLAIM_ISSUED_PAYMENT_FAILED` (data); `DRAFT`, `SPEC_DRAFT` (drafts live in the draft store, before the case) |
| Claim `ISSUED` and defendant `NOT_SERVED` | `CLAIM_ISSUED` | |
| Defendant `AWAITING_PARTICULARS` | `CLAIM_NOTIFIED` | `TAKEN_OFFLINE_AFTER_CLAIM_NOTIFIED`, `TAKEN_OFFLINE_AFTER_CLAIM_DETAILS_NOTIFIED` (notifying one of two defendants is just one position moving) |
| Defendant `AWAITING_RESPONSE` | `CLAIM_DETAILS_NOTIFIED`, `CLAIM_DETAILS_NOTIFIED_TIME_EXTENSION`, `NOTIFICATION_ACKNOWLEDGED`, `NOTIFICATION_ACKNOWLEDGED_TIME_EXTENSION` | `PAST_CLAIM_DISMISSED_DEADLINE_AWAITING_CAMUNDA` (derived) |
| Defendant `AWAITING_CLAIMANT_DECISION` | `ALL_RESPONSES_RECEIVED`, `FULL_DEFENCE`, `FULL_ADMISSION`, `PART_ADMISSION`, `COUNTER_CLAIM` (the counterclaim becomes its own claim) | `AWAITING_RESPONSES_FULL_DEFENCE_RECEIVED`, `AWAITING_RESPONSES_FULL_ADMIT_RECEIVED`, `AWAITING_RESPONSES_NOT_FULL_DEFENCE_OR_FULL_ADMIT_RECEIVED`, `DIVERGENT_RESPOND_GO_OFFLINE`, `DIVERGENT_RESPOND_GENERATE_DQ_GO_OFFLINE` (divergence is positions at different steps); `CONTACT_DETAILS_CHANGE`, `RESPONDENT_RESPONSE_LANGUAGE_IS_BILINGUAL` (data); `PAST_APPLICANT_RESPONSE_DEADLINE_AWAITING_CAMUNDA` (derived) |
| Defendant `PROCEEDING` | `FULL_DEFENCE_PROCEED`, `PART_ADMIT_PROCEED`, `FULL_ADMIT_PROCEED`, `PART_ADMIT_NOT_SETTLED_NO_MEDIATION`, `FULL_ADMIT_REJECT_REPAYMENT`, `PART_ADMIT_REJECT_REPAYMENT` (the court decides the rate) | |
| Defendant `ENDED` | `FULL_DEFENCE_NOT_PROCEED`, `PART_ADMIT_NOT_PROCEED`, `FULL_ADMIT_NOT_PROCEED`, `FULL_ADMIT_PAY_IMMEDIATELY`, `FULL_ADMIT_AGREE_REPAYMENT`, `FULL_ADMIT_JUDGMENT_ADMISSION`, `PART_ADMIT_PAY_IMMEDIATELY`, `PART_ADMIT_AGREE_REPAYMENT`, `PART_ADMIT_AGREE_SETTLE`, `SIGN_SETTLEMENT_AGREEMENT`, `CLAIM_DISMISSED_PAST_CLAIM_NOTIFICATION_DEADLINE`, `CLAIM_DISMISSED_PAST_CLAIM_DETAILS_NOTIFICATION_DEADLINE`, `CLAIM_DISMISSED_PAST_CLAIM_DISMISSED_DEADLINE` (outcome and payment terms are data) | `PAST_CLAIM_NOTIFICATION_DEADLINE_AWAITING_CAMUNDA`, `PAST_CLAIM_DETAILS_NOTIFICATION_DEADLINE_AWAITING_CAMUNDA` (derived) |
| Claim `IN_MEDIATION` | `IN_MEDIATION` | |
| Claim `CASE_MANAGEMENT` | `MEDIATION_UNSUCCESSFUL_PROCEED`, `IN_HEARING_READINESS`, `PREPARE_FOR_HEARING_CONDUCT_HEARING` (unreachable today) | |
| Claim `ENDED` | `All_FINAL_ORDERS_ISSUED` (unreachable today), `CLAIM_DISMISSED_HEARING_FEE_DUE_DEADLINE` | |
| Stay `STAYED` | `CASE_STAYED` (unreachable today) | |
| Online `OFFLINE` | `TAKEN_OFFLINE_BY_STAFF`, `TAKEN_OFFLINE_AFTER_SDO`, `TAKEN_OFFLINE_SDO_NOT_DRAWN`, `TAKEN_OFFLINE_PAST_APPLICANT_RESPONSE_DEADLINE`, `TAKEN_OFFLINE_UNREPRESENTED_DEFENDANT`, `TAKEN_OFFLINE_UNREGISTERED_DEFENDANT`, `TAKEN_OFFLINE_UNREPRESENTED_UNREGISTERED_DEFENDANT`, `TAKEN_OFFLINE_SPEC_DEFENDANT_NOC_AFTER_JBA` | `SPEC_DEFENDANT_NOC`, `TAKEN_OFFLINE_SPEC_DEFENDANT_NOC` (a change of representation is an appointment) |

Scope note: like the flow state engine, the model covers issue to case management. After allocation Civil moves
through CCD states (`CASE_PROGRESSION`, `HEARING_READINESS`, ...) driven by the case progression events; the model leaves
those alone (see the derivation rule).

## Deriving the CCD case state

`CaseStateDeriver`, used by the event handlers (`movingTo`):

1. An offline case is `PROCEEDS_IN_HERITAGE_SYSTEM`.
2. The driving claims are the original claims still going. If none is going, the Part 20 claims still going drive the
   case. If nothing is going, the state is terminal and follows the outcome of the original claims (`CASE_SETTLED`,
   `CASE_DISCONTINUED`, `CASE_DISMISSED`, otherwise `CLOSED`).
3. If every driving claim is stayed, `CASE_STAYED`.
4. Otherwise the **least advanced** step on any driving claim or defendant: `PENDING_CASE_ISSUED`, `CASE_ISSUED`,
   `AWAITING_CASE_DETAILS_NOTIFICATION`, `AWAITING_RESPONDENT_ACKNOWLEDGEMENT`, `AWAITING_APPLICANT_INTENTION`,
   `IN_MEDIATION`, `JUDICIAL_REFERRAL`.
5. Case management maps to `JUDICIAL_REFERRAL`; a case already further on (`CASE_PROGRESSION`, `HEARING_READINESS`,
   ...) keeps its state.

Least advanced keeps a case in the work-allocation queues, searches and scheduled jobs that look for outstanding
responses while anyone still owes one. The cost: a claimant who can already decide on one defendant's response while
another is still in time sees `AWAITING_RESPONDENT_ACKNOWLEDGEMENT`. That is acceptable because what anyone can do now
comes from the positions, not the CCD state; work allocation would need a task per position, triggered by the position
transition (see `migration.md`).

## Replays

`JourneyReplayTest` replays these through the engine and checks positions, claim states and the derived CCD state:

| Journey | Tests |
|---|---|
| 1v1 specified: defence, admission, no response | `OneVOneSpecified` (defence then mediation; full admission accepted; default judgment only after the deadline; breathing space blocks it) |
| 1v1 unspecified: defence, admission, no response | `OneVOneUnspecified` (particulars step; acknowledgment and extension move only the deadline; liability admitted goes on for the amount; default judgment for an amount to be decided; claim form expires) |
| 1v2, defendants respond differently | `oneVTwoDefendantsRespondDifferentlyAndTheCaseStaysOnline`, `oneVTwoCaseManagementStartsWhenTheSilentDefendantsTimeHasExpired` |
| 2v1, claimants decide differently | `twoVOneClaimantsDecideDifferentlyOnWhetherToProceed` (including the CPR 38.2(2)(c) refusal) |
| Homeowner, architect, builder, brick supplier, with the counterclaim | `homeownerArchitectBuilderBrickSupplierChain` |
| Cross-cutting | `aStayedClaimOnlySettlesOrDiscontinuesUntilTheStayIsLifted`, `anOfflineCaseRefusesEverything` |

## Reductions considered

| Considered | Outcome | Why |
|---|---|---|
| Merge acknowledged and extended into awaiting response | Done | Same actor, same actions, same kind of deadline; only its date moves. |
| Response overdue as a state | Rejected | Derived from the deadline; the only change is that default judgment becomes possible, which is a guard. |
| Split awaiting decision by response type (defence vs admission) | Rejected | Same actor and deadline; which decisions are allowed is a guard on the recorded response. |
| Merge `AWAITING_PARTICULARS` into `NOT_SERVED` | Rejected | Different action and a different deadline (CPR 7.4(1)(b) vs 7.5(1)). |
| Merge `PROCEEDING` into the claim's `CASE_MANAGEMENT` | Rejected | Under CPR 26.4(3) a defendant can be done with the statements of case while the claim still waits for the others. |
| Merge `PROCEEDING` into `ENDED` | Rejected | A proceeding defendant is still in the dispute: a judgment can be against them and they take part in the hearing. |
| Mediation as a cross-cutting flag | Rejected | It is a step with its own actor and deadline that holds back case management, not something that can fall at any step. |
| A claimant decision state on the claimant's position | Rejected | The decision is about a defendant's response, so it lives on that defendant's position; the claimant's own machine only says whether they are still pursuing. |
| A state per claimant-defendant pair | Rejected | No rule found needs it; a defendant who must answer claimants differently is on separate claims (CPR 7.3). |
