# State model (CFTD-111)

Three small machines in `multiparty/state`. Each is a table of transitions in code
(`LineStateMachine.TRANSITIONS`, `ClaimStateMachine.TRANSITIONS`, `HoldMachine.TRANSITIONS`) with its guard in
words and its source, so the table below is the code, not a description of it.

| | States | Transitions |
|---|---|---|
| Line (one defendant on a claim) | 7 | 17 |
| Claim | 8 | 13 |
| Hold | 4 | 7 |
| **Total** | **19** | **37** |
| `FlowState.Main` today | 70 | 182 |

The machines cover a claim from creation to its final order: issue, service, response, the claimant's decision,
settlement, judgment without trial, mediation, directions, listing, hearing, decision, and reopening when a
judgment is set aside. Enforcement is left out. `FlowState.Main` stops at the hand-over to a judge, so its 70
states cover less of the journey than these 19. The steps and guards were taken from the Civil Procedure Rules and
the two pilot practice directions (PD 51R, PD 51ZB); each transition names its rule.

[event-coverage.md](event-coverage.md) sets every event of the CIVIL case type against the model.

## Line

```mermaid
stateDiagram-v2
    [*] --> AWAITING_SERVICE
    AWAITING_SERVICE --> AWAITING_PARTICULARS: claim notified (unspecified)
    AWAITING_SERVICE --> AWAITING_RESPONSE: served with its details
    AWAITING_PARTICULARS --> AWAITING_RESPONSE: details notified
    AWAITING_SERVICE --> ENDED: not served in time
    AWAITING_PARTICULARS --> ENDED: details not notified in time
    AWAITING_RESPONSE --> ENDED: no response for six months (unspecified)
    AWAITING_RESPONSE --> AWAITING_RESPONSE: acknowledge / agree extension
    AWAITING_RESPONSE --> AWAITING_CLAIMANT: respond
    AWAITING_RESPONSE --> ENDED: default judgment (specified)
    AWAITING_RESPONSE --> IN_CASE_MANAGEMENT: default judgment (amount to be decided)
    AWAITING_CLAIMANT --> IN_CASE_MANAGEMENT: proceed
    AWAITING_CLAIMANT --> SETTLING: accept admission
    AWAITING_CLAIMANT --> ENDED: do not proceed / judgment on admission
    SETTLING --> ENDED: paid / judgment on admission
    IN_CASE_MANAGEMENT --> ENDED: court concludes
    ENDED --> AWAITING_RESPONSE: default judgment set aside
```

Settling and discontinuing are possible from every open step and are left off the diagram.

| State | Who acts next | Deadline running | Why it is a state |
|---|---|---|---|
| AWAITING_SERVICE | Claimant | Period for service (4 months) | Only the claimant can act; unspecified claims only |
| AWAITING_PARTICULARS | Claimant | 4pm on the 14th day after the claim was notified, and no later than the four months | Same actor as AWAITING_SERVICE but a different, shorter deadline with its own automatic dismissal (PD 51ZB paras 3.9, 4.3) |
| AWAITING_RESPONSE | Defendant | Response deadline | Defendant acts; claimant gains default judgment when it passes |
| AWAITING_CLAIMANT | Claimant | Claimant's decision | The actor and the choices change |
| SETTLING | Defendant pays | Payment terms | Nothing is contested but the line is not over |
| IN_CASE_MANAGEMENT | Court | None of the line's own | The line now moves only with its claim |
| ENDED | Nobody | None | Reopened only by setting a judgment aside |

| From | Action | By | Guard | To | Source |
|---|---|---|---|---|---|
| AWAITING_SERVICE | Notify claim | Claimant | Unspecified claim, within four months of issue | AWAITING_PARTICULARS | PD 51ZB paras 3.4, 4.1; CPR 7.5 |
| AWAITING_SERVICE, AWAITING_PARTICULARS | Serve | Claimant | Within the period running | AWAITING_RESPONSE | CPR 7.4, 7.5; PD 51ZB paras 3.9, 4.3 |
| AWAITING_SERVICE, AWAITING_PARTICULARS | Dismiss, not served | System | The period running has passed | ENDED (dismissed) | CPR 7.5; PD 51ZB paras 3.4, 3.9 |
| AWAITING_RESPONSE | Dismiss, no response | System | Unspecified claim, six months after its details were notified | ENDED (dismissed) | PD 51ZB para 6.7 |
| AWAITING_RESPONSE | Acknowledge service | Defendant | None; moves the deadline to 28 days | same | CPR 10.3, 15.4(1)(b) |
| AWAITING_RESPONSE | Extend time | Defendant | Agreed, up to 28 days | same | CPR 15.5 |
| AWAITING_RESPONSE | Respond | Defendant | None | AWAITING_CLAIMANT | CPR 9.2, 14.2, 15.2 |
| AWAITING_RESPONSE | Request default judgment | Claimant | Response deadline passed | ENDED, or IN_CASE_MANAGEMENT if the amount is to be decided | CPR 12.3, 12.5, 12.9(1) |
| ENDED | Set judgment aside | Court | Ended in default judgment | AWAITING_RESPONSE | CPR 13.2, 13.3 |
| AWAITING_CLAIMANT | Proceed | Claimant | None | IN_CASE_MANAGEMENT | CPR 14.4(2), 26.4 |
| AWAITING_CLAIMANT | Accept | Claimant | Defendant admitted all or part | SETTLING | CPR 14.2(4), 14.6 |
| AWAITING_CLAIMANT | Do not proceed | Claimant | None | ENDED | CPR 15.10 |
| AWAITING_CLAIMANT, SETTLING | Request judgment on admission | Claimant | Defendant admitted all or part | ENDED, or IN_CASE_MANAGEMENT if the amount is to be decided | CPR 14.2(4)–(9) |
| SETTLING | Record paid | Claimant | None | ENDED (settled) | CPR 14.2(6) |
| Any open | Settle | Claimant | None | ENDED (settled) | Settle events today |
| Any open | Discontinue | Claimant | Only claimant, or the others consent, or the court permits | ENDED (discontinued) | CPR 38.2 |
| IN_CASE_MANAGEMENT | Conclude | Court | An outcome is given | ENDED | CPR 26.4(9), Part 40 |

## Claim

```mermaid
stateDiagram-v2
    [*] --> PENDING_ISSUE
    PENDING_ISSUE --> PLEADINGS: issued
    PENDING_ISSUE --> CLOSED: cancelled before issue
    PLEADINGS --> MEDIATION: pleadings complete, mediation applies
    PLEADINGS --> DIRECTIONS: pleadings complete
    MEDIATION --> DIRECTIONS: not all settled
    DIRECTIONS --> PREPARATION: directions given
    PREPARATION --> PREPARATION: directions given again
    DIRECTIONS --> LISTED: hearing listed
    PREPARATION --> LISTED: hearing listed
    LISTED --> PREPARATION: hearing vacated
    LISTED --> DECISION: hearing held
    DECISION --> PREPARATION: further steps ordered
    LISTED --> CLOSED: hearing fee unpaid
    DIRECTIONS --> CLOSED: decided without a hearing
    PREPARATION --> CLOSED: decided without a hearing
    DECISION --> CLOSED: decided
    PLEADINGS --> CLOSED: no line left open
    CLOSED --> PLEADINGS: a judgment set aside
```

| State | Who acts next | Deadline running | Why it is a state |
|---|---|---|---|
| PENDING_ISSUE | Claimant, then the court | None | Nothing can happen on a line yet |
| PLEADINGS | The parties, line by line | Each line's own | The only step where lines move apart |
| MEDIATION | Mediator and parties | The mediation stay (28 days, PD 51R para 6.2(5A)) | Nobody can take a step in the claim |
| DIRECTIONS | Court | None | Waiting for a judge or legal adviser |
| PREPARATION | The parties | The dates in the directions | The parties are doing what the order says; the court lists when ready |
| LISTED | Claimant (hearing fee), then the court | Hearing fee due date; the hearing date | A missed fee ends the claim (CPR 3.7) |
| DECISION | Court | None | The hearing has happened; the order has not been made |
| CLOSED | Nobody | None | Reopened only by setting a judgment aside |

| From | Action | By | Guard | To | Source |
|---|---|---|---|---|---|
| PENDING_ISSUE | Issue | Court | Issue fee paid | PLEADINGS | CPR 7.2 |
| PENDING_ISSUE | Cancel | Claimant | None | CLOSED | `CANCEL_UNISSUED_CLAIM` |
| PLEADINGS | Start case management | System | Pleadings complete | MEDIATION or DIRECTIONS | CPR 26.4(3), 26.6 |
| MEDIATION | End mediation | Court | A line is still open | DIRECTIONS | CPR 26.7(3) |
| DIRECTIONS, PREPARATION | Give directions | Court | None | PREPARATION | CPR 27.4(1), 28.2, 29.2 |
| DIRECTIONS, PREPARATION | List hearing | Court | None | LISTED | CPR 27.4(1)(a), 28.5, 29.2(2) |
| LISTED | Vacate hearing | Court | None | PREPARATION | CPR 28.3, 29.5 |
| LISTED | Hold hearing | Court | None | DECISION | CPR 27.8, 39.3 |
| DECISION | Order further steps | Court | A line is still open | PREPARATION | CPR 28.12, 29.2(1)(b) |
| LISTED | Dismiss, fee unpaid | System | Hearing fee overdue | CLOSED | CPR 3.7 |
| DIRECTIONS, PREPARATION, DECISION | Decide | Court | None | CLOSED | CPR 27.10, Part 40 |
| Any open | Close | System | No line open | CLOSED | Follows from the lines |
| CLOSED | Reopen | System | A line is open again | PLEADINGS | CPR 13.2, 13.3 |

The three tracks share this machine. Small claims, fast, intermediate and multi-track differ in which directions
are given, how many hearings there are and what costs apply (CPR Parts 27 to 29). Those are the content of the
order and the number of times round the PREPARATION, LISTED, DECISION loop, not different steps: a multi-track
claim with a case management conference, a pre-trial review and a trial goes round three times.

During PLEADINGS the claim does nothing itself; its lines move. Pleadings are complete when at least one line is
contested and every other open line is either contested or out of time to respond (CPR 26.4(3): every defendant
has filed a defence, or the last period for filing has ended). From then the contested lines go on together.

## Hold

`NONE`, `STAYED`, `BREATHING_SPACE`, `OFFLINE`, on a claim or on one line. A hold blocks the steps of whatever it
is on without changing the step, so lifting it resumes where things were. Settling, discontinuing and court
actions are still possible under a stay or breathing space. Nothing is possible once offline.

This is why there are no stayed or offline copies of each step. `FlowState.Main` has twelve `TAKEN_OFFLINE_*`
states reached by 53 transitions; here that is one value and one transition per starting hold.

## What was deliberately not made a state

| In the flow engine today | Here |
|---|---|
| `FULL_DEFENCE`, `FULL_ADMISSION`, `PART_ADMISSION` and their `_PROCEED` / `_NOT_PROCEED` / repayment variants (18 states) | `response_type` on the line, used in guards; the step is AWAITING_CLAIMANT or SETTLING |
| `AWAITING_RESPONSES_*`, `ALL_RESPONSES_RECEIVED`, `DIVERGENT_RESPOND_*` (6 states) | Not needed: each defendant has a line, so there is nothing to wait for or compare |
| `NOTIFICATION_ACKNOWLEDGED`, `*_TIME_EXTENSION` (3 states) | `acknowledged_at` and the response deadline; the actor and choices do not change |
| `CLAIM_NOTIFIED` and `CLAIM_DETAILS_NOTIFIED` | AWAITING_SERVICE and AWAITING_PARTICULARS. Kept as two steps because each has its own deadline and its own automatic dismissal |
| `PAST_*_AWAITING_CAMUNDA` (4 states) | A deadline having passed is a guard, not a state |
| `CLAIM_DISMISSED_*` (4), `TAKEN_OFFLINE_*` (12) | `outcome` on the line; `hold = OFFLINE` |
| `PENDING_CLAIM_ISSUED_*` variants by representation (5) | Representation is engagements, not state |
| Payment failed, bilingual response, contact-details change | Not modelled; they are facts or side effects |

## Known simplifications

These are rules the model does not yet carry. None looks to need a new state.

- Counterclaims: a counterclaim is added as a claim. Responding with one in a single step is not modelled.
- Small-claims mediation and CARM: one flag decides whether a claim goes to MEDIATION. The rules that set it are
  not encoded.
- Judgment after a default or an admission where the claim continues against other defendants (CPR 12.9(2)): the
  line ends, but whether the court must decide the claim against the others first is not checked.
- Timed stays are rules, not transitions. A specified claim is stayed when nobody responds for six months (PD 51R
  para 11.2) and when the claimant is silent for 33 days after an admission (paras 7.17, 7.44), and that stay lifts
  when the claimant answers. The hold exists; nothing applies or lifts it on a timer, and a claimant's step is
  blocked while a line is held.
- A settlement agreement (PD 51R paras 7.8 to 7.14): the defendant accepts within 7 days or the claimant may ask
  for judgment. The line is SETTLING throughout. Who signed and by when is not stored, so the model cannot say
  whose turn it is inside that step.
- After judgment: paid in full, varied, certificate of satisfaction. These are facts about a judgment and need a
  judgment record (ADR-0002 has one); they are not steps and are not stored here.
- The court and the track a claim is allocated to are not stored. Transfer and reallocation change neither step.
- Help with fees is its own small process (applied, more information, granted in full or part, refused). The model
  only knows whether the issue fee and the hearing fee are settled.
- General applications stay a separate case type and are not in these machines.
- Time periods are calendar days from the action. Deemed service, the 4pm cut-off and rolling to the next working
  day are not applied; civil-service's `DeadlinesCalculator` does all three.
- A specified claim made online is answered within 28 days of issue (PD 51R para 5.1(1)), which is what the model
  uses. An earlier version used 14 days; the check against the Civil CPR reference pages found it.
- A claimant in person has 33 days to say whether they proceed (PD 51R), not 28. The model uses 28 for everyone
  because it does not look at representation when setting a deadline.
- After a default judgment is set aside the new response period is 14 days for both categories. No rule was found
  for this; the court's order would set it.
- Spec and unspec share the machines. They differ by one guard (service on issue) and one target (default or
  admission judgment for an amount to be decided). The CFTD-111 ask was a diagram for each; they are the same
  diagram with those two differences.

## The one CCD state

`CaseStateDeriver` gives the single state CCD shows. The case follows its earliest open claim. While that claim is
in pleadings the case shows the step of its **least advanced** open line, because that is the next thing someone
must do. A hold on that claim shows in place of the step. A listed claim shows `HEARING_READINESS` until its hearing fee is
settled and `PREPARE_FOR_HEARING_CONDUCT_HEARING` after; a claim closed without ever being issued shows
`UNISSUED_CLAIM_CANCELLED`. The deriver produces 19 of the 20 CIVIL states. It never produces `JUDGMENT_REQUESTED`,
which today marks a judgment request waiting to be processed; in the model a valid request takes effect at once. A closed claim shows how it ended, a judgment outranking
the rest.

This loses information by design: one value cannot describe twenty defendants. Work allocation and search that
depend on the state will see the slowest line. Whether that is acceptable is a question for the business.

## Replays

`CaseLedgerReplayTest` replays 20 journeys. Six cover the whole journey (two-step notification with a late dismissal, dismissal after six months without a response, cancelling before issue, directions to a relisted hearing to a final order, dismissal for an unpaid hearing fee, a decision without a hearing). Seven are supported today (1v1 defence to hearing, unspecified service
with acknowledgement and extension, dismissal for no service, admission with accepted plan, default judgment and
set aside, unspecified default judgment, stay). Seven are sent offline or impossible today (1v2 divergent
responses, case management waiting for the last defendant, two claimants diverging, 50 v 1, 1 v 20, the chain of
four claims, breathing space for one defendant).
