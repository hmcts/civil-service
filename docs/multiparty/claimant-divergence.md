# When claimants on one claim diverge: the open design decision

This note records a comparison between this PoC (branch `CFTD-109-multiparty-poc`) and Jason's
(`CFTD-109-multiparty-poc-jp`, read at commit `cb6dc446c4`), and what the Civil Procedure Rules say on the points it
turns on. It was written on 16 December 2026. Jason's branch was read, not built or run.

The two PoCs agree about defendants: each defendant on a claim has their own step, deadline, response and outcome.
They differ only on what happens when the **claimants** on one claim stop moving together. Neither is right for
every case, and the decision needs input from the judiciary (questions at the end).

## The two models

| | This PoC | Jason's PoC |
|---|---|---|
| Unit that carries state | A claim line: one defendant against the claimants being treated alike (`claim_line`, `claim_line_claimant`) | A party's position on a claim (`claim_party`) |
| Claimants on one claim | May be acted for separately; the line splits (`CaseLedger.splitIfOnlySome`) | Decide together; a decision that leaves one out is refused (`CaseAccess.mayAct`) |
| A defendant who answers claimants differently | The line splits | The case holds two claims on one claim form (CPR 7.3) |
| A claimant who stops | Moves to their own line, which ends | Their own position ends; needs the others' consent or the court's permission |

## A worked example

Three passengers (Ann, Bob, Cy) bring one claim against a coach company. The company admits half the amount.

If all three want the same thing, both models behave the same: one record, one decision, one submission.

**Ann wants to take the admitted money; Bob and Cy want to carry on.**

| | This PoC | Jason's PoC |
|---|---|---|
| What the user does | Ann's solicitor ticks Ann only and accepts | Refused: "the claimants on claim 1 decide together; this decision does not include Bob" |
| What happens to the data | The line splits into Ann v company (settling) and Bob and Cy v company (unchanged). Still one claim | Nothing, until all three agree or Ann leaves the claim |
| Does Ann get her admitted money? | Yes, on her own line | Not modelled |

**The company answers the claimants differently from the start** (admits Ann's claim, defends the others').

| | This PoC | Jason's PoC |
|---|---|---|
| What the user does | Intended: respond for Ann only, and the line splits | Not possible on one claim. The case must hold two claims |
| When that is decided | At the response | Before it: at issue, or at backfill for an existing 2v1 case. Splitting a live claim later is not modelled |

In this PoC the engine splits on any action that names some of a line's claimants. Splitting on the claimant's
decision is replayed in `CaseLedgerReplayTest`. Splitting on the response is less proven: `LegacyBackfill` does not
yet read the existing pair-level fields such as `respondent1ClaimResponseTypeToApplicant2`.

## What each costs

**This PoC**

- One more concept (the line) and a join table saying which claimants are on which line.
- Lines can multiply. Fifty-two claimants against one defendant start as one row and could become 52; with many
  claimants and many defendants the ceiling is claimants × defendants.
- Screens must show which claimants a row is for, and the court's table gets harder to read once lines have split.
- A split copies the line, so two rows carry the same response and deadline.

**Jason's PoC**

- One row per party per claim, never more. State and access are easier to reason about.
- Claimants who diverge need a new claim, and nothing creates one mid-case. Until that exists a group claim where
  one claimant wants to stop is stuck, or the claimant leaves.
- Two firms acting for different claimants on one claim must submit one agreed decision; they cannot act separately.
- Two claims on one claim form means two claim numbers and two rows in every list for what users think of as one
  claim, and a question about fees and the claim form document.

His model is simpler today because the hard case is refused. Adding "split a claim when claimants diverge" would be
the same split as ours, done at claim level with heavier consequences (a new claim number, new access, new documents).

## What the rules say

The rule text below was read from the Ministry of Justice's CPR pages on 16 December 2026 (Parts 3, 14, 19, 20 and
38). The practice directions to Parts 3 and 20 were not read.

| Rule | In plain terms | Text |
|---|---|---|
| CPR 19.1 | Any number of people can be on either side | "Any number of claimants or defendants may be joined as parties to a claim." |
| CPR 7.3 | One claim form and one fee can start more than one claim, if they can conveniently be dealt with together | Not re-read for this note |
| CPR 14.2(4), 14.4(2) | A defendant can admit all or part. The claimant can take judgment for the admitted part, carry on for the rest, or both | "the claimant may file a request for judgment"; "the claimant may give written notice that the claim is to continue in relation to the balance not admitted to be due" |
| CPR 38.2(2)(c) | One of several claimants cannot simply drop out, because the others may be affected | "where there is more than one claimant, a claimant may not discontinue unless every other claimant consents in writing or the court gives permission" |
| CPR 19.3 | People who share one entitlement must all be in the case; one who will not claim is made a defendant | "All persons jointly entitled to the remedy claimed by a claimant must be parties unless the court orders otherwise." |
| CPR 15.6 | A defence goes to every other party, which is why parties on a claim see each other's response type | Not re-read for this note |
| CPR 3.1(2)(f) | The court can cut part of a case off to run on its own | "direct that part of any proceedings (such as a counterclaim) be dealt with as separate proceedings" |
| CPR 3.1(2)(j), (k), (g) | Lighter powers that keep one case: a separate trial of an issue, the order of issues, a stay of part | "direct a separate trial of any issue" |
| CPR 20.9 | The court can order an additional claim to be handled apart from the main claim, weighing how connected they are | "require an additional claim to be dealt with separately from the claim by the claimant against the defendant" |
| CPR 20.13 | The default is the opposite: keep them together | "so far as practicable, the original claim and all additional claims are managed together" |

Two things the text does not say:

- **Part 14 is silent on more than one claimant.** It does not say co-claimants must answer an admission together,
  and it does not say they may answer apart. It sets no time limit for the claimant's answer to a part admission.
- **Nothing read defines "dealt with as separate proceedings"** or states its consequences.

The Part 20 page's note to rule 20.9 still cites the separate-proceedings power as 3.1(2)(e). On the current Part 3
page it is (f).

For a specified sum, the rules have no step for "accept the lower amount in full settlement". The claimant takes
judgment for the admitted part, or continues for the balance, or both. Settling for less is an agreement between the
parties, not a Part 14 step.

## Can claimants diverge?

It depends on whether they have separate claims or one shared claim. This distinction comes from general law, not
from the rule text, and is my reading.

| | Separate claims | One shared claim |
|---|---|---|
| Example | Two passengers injured in one crash, each owed their own damages | Two co-owners suing a builder; two joint lenders owed one debt |
| One claimant takes judgment on the admission while the other carries on | Nothing found to stop it. Taking judgment is not discontinuing, so CPR 38.2(2)(c) does not apply, and the other claim is untouched | Doubtful. There is one sum owed to both, and CPR 19.3 points to them moving together or the court deciding |
| Which PoC gets it right | This one. Jason's "decide together" blocks it | Jason's. Our split allows it |

Neither PoC records which kind a claim is. A value on the claim (jointly held or not), set at issue, would let one
model apply the right rule to each.

## Separate handling and the single CCD state

A judge ordering part of a case to be handled separately could mean either of two things:

1. **Same proceedings, separate track.** One case; this claim or issue gets its own directions, hearing and judgment.
2. **Separate proceedings.** The part is cut off and carries on as its own case. My understanding, from general
   knowledge and not from the rule text, is that CPR 3.1(2)(f) means this and the part normally gets its own claim
   number and file.

| Judge orders | This PoC | Jason's PoC |
|---|---|---|
| A whole claim (say the counterclaim) runs on its own timetable within the case | Yes. Each claim has its own directions, listing, hearing and decision states and can close while others carry on | Partly. Each claim has its own state, but the model stops at case management |
| Some claimants or defendants within one claim are heard separately | No. A line in case management moves only with its claim | No |
| A part becomes separate proceedings | No. Nothing lifts a claim out into a new case | No |

The single CCD state does not prevent the first row; it hides it. `CaseStateDeriver` shows the state of the case's
earliest open claim, so a counterclaim on its own track could be listed for hearing while Manage Cases, work
allocation and search still show the main claim's step. The service's own screens show each claim correctly.

- A separate track within the case fits the model, provided tasks and search are driven per claim and not by the
  case state.
- Separate proceedings would be better as a new CCD case linked to the original, with the claim and its parties
  moved across, so it has its own state, tasks, hearings and access. That needs a "sever claim" action neither PoC
  has. The same action would let a judge separate claimants who have diverged, so the model need not split by itself.

## Where this leaves the model

The PoC keeps the claim line, and the claim now says which kind it is (`claim.jointly_held`):

| | Jointly held | Not jointly held |
|---|---|---|
| Example | One debt owed to two partners; co-owners of one property | Tenants each owed their own deposit; leaseholders each with their own loss |
| Something done for only some claimants | Refused: "The claimants hold this claim jointly" | Those claimants move to a line of their own; the rest stay |
| Ann accepts the £4,000 admitted, Bob goes on | They agree, or one discontinues with the other's consent or the court's permission | Two lines against the one defendant on the one claim: Ann's ends in judgment on the admission, Bob's proceeds |

The split stays inside the claim, so the claim keeps one set of directions, one listing and one amount, and the CCD
state still follows one claim (`CaseLedgerReplayTest.twoClaimantsDivergeAgainstOneDefendant` and
`claimantsWhoHoldAClaimJointlyCannotBeDealtWithApart`).

Not settled:

- **Who sets the value, and when.** It is true unless set. No screen sets it. The conversion sets it to false only
  where a defendant has already answered the claimants differently. The 2v1 and fifty-claimant seed cases are not
  jointly held.
- **Each claimant's share** of the amount on a claim that is not jointly held is not stored.

## Questions for the judiciary

1. How often do co-claimants on one claim want different things (one settles or takes judgment, another carries on)?
   Cases going to Caseman today suggest it is common.
2. Are today's 2v1 cases mostly separate claims brought together, or one shared claim?
3. May one of several claimants with separate claims take judgment on a part admission without the others?
4. When a part of a case is "dealt with as separate proceedings", does it get its own claim number and file, and how
   does that differ in practice from a separate trial within the same case?
5. Should a case show one state when its claims are on different tracks, and if so, whose?
