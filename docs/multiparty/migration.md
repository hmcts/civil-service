# Migration of existing cases (CFTD-114)

`LegacyBackfill.convert` turns a case on the numbered model into parties, a claim, lines, representatives and
engagements. It reads the stored case data as a map and changes nothing in it.

Every case on the numbered model is one claim with one or two claimants and one or two defendants, so every such
case has a place in the new model. `LegacyBackfillTest` converts a 1v1, a 1v2 and a 2v1 and checks that
`LegacyProjection` gives back the same party fields.

## Order of work

1. Add the tables. Nothing reads them.
2. Backfill existing cases, and write the tables alongside the numbered fields for new ones.
3. Rebuild the numbered fields from the tables on read (`CivilCaseView` does this now). From here the tables are
   the source and the blob copies are for readers that have not moved.
4. Move readers one at a time. The Caseman mapper and robotics stay on the numbered fields throughout.
5. Open the shapes that do not fit two-by-two, for journeys whose readers have all moved.

Steps 1 to 3 change nothing a user can see, and each can be undone by ignoring the tables.

## Mapping

| Numbered model | New model |
|---|---|
| `applicant1`, `applicant2`, `respondent1`, `respondent2` | A party each, with its slot and its details kept whole |
| `CaseAccessCategory` | Claim category |
| `issueDate`, `totalClaimAmount` | Claim |
| `respondentNResponseDeadline`, `ResponseDate`, `AcknowledgeNotificationDate`, `ClaimResponseType[ForSpec]` | That defendant's line |
| `applicant1OrganisationPolicy`, `respondentNOrganisationPolicy`, `respondent2SameLegalRepresentative` | One engagement per represented party, naming the organisation |
| CCD state | Claim state, and a hold for stayed or offline |

## Existing events after a case is converted

Existing events keep writing the numbered fields to the stored case. `CivilCaseView` rebuilds those fields from the
tables on read, so without more a change an existing event made would be hidden by the next read.

`MultipartyCaseEventHook` closes that gap when `multiparty.record-events.enabled` is on. It is an SDK
`CaseEventHook`: the runtime runs it for every saved event, in the event's transaction, under the case lock and
before the event's snapshot. For a case that has rows it copies each party's details and representative, and each
defendant's response deadline and acknowledgement date, from the stored case to the tables (`LegacySlotSync.copy`),
then takes any new response on the defendant's own line.

A change of solicitor reaches the tables this way. Notice of Change writes the slot's organisation policy; the
copy ends the party's engagement with the old firm and starts one with the new, so the old firm loses access to the
service's screens in the same transaction and the tables keep who acted when
(`LegacyEventReplayTest.changeOfSolicitorEndsOneEngagementAndStartsAnother`). The projection does not write
organisation policies, so the stored case stays the only source for CCD's own access.

It then compares the numbered fields rebuilt from the tables with the stored case (`LegacySlotSync.differences`) and
logs any that differ. That comparison is the check to run in shadow, with reads still coming from the stored case,
before reads are switched to the tables. The PoC switches reads as soon as a case has rows; a rollout would not.

## What cannot be recovered

`convert` returns notes for these, for a migration report.

- **Counterclaim responses.** The numbered model holds no counterclaim. The response is recorded as a defence and
  flagged for the counterclaim to be added by hand.
- **How each defendant's part ended.** A closed case has one state, so both lines get the same outcome.
- **The step before a stay.** Taken from the response data, not from `preStayState`.
- **Pair-level answers, in part.** Where a defendant answered two claimants differently
  (`respondent1ClaimResponseTypeToApplicant2`, or `claimant1ClaimResponseTypeForSpec` and
  `claimant2ClaimResponseTypeForSpec` with `defendantSingleResponseToBothClaimants` No), each claimant gets a line of
  their own with the answer given to them, and the claim is marked as not jointly held. The claimants' own
  per-defendant choices (`applicant1ProceedWithClaimAgainstRespondent1MultiParty1v2` and the like) are not read:
  in a 1v2 case each defendant already has a line, and its state comes from the case state.
- **Whether a claim is jointly held.** Nothing in the case data says. A 2v1 claim is taken as jointly held unless
  the defendant answered the claimants differently.
- **Unrepresented parties.** No IDAM id is set, so a citizen would not be matched to their party.
- **Engagement dates.** All start at issue. Past changes of representative are not reconstructed; changes after conversion are kept.

Not tested against real case data. The three test cases are hand-written, so field coverage across ~1,100 case
fields is unknown.

## Cases already taken offline

A 1v2 case that went offline because the defendants answered differently converts to two lines at
AWAITING_CLAIMANT under an OFFLINE hold. The test lifts the hold and carries both lines on (judgment on the
admission for one, proceed against the other). Whether such cases should ever come back online is a policy
question; the model does not prevent it.

## Effects on common components

Not investigated in the PoC. Each of these reads the case as CCD holds it and would need a decision for cases that
do not fit two-by-two: work allocation (task configuration reads case fields and state), global search
(`SearchCriteria` parties), hearings (party lists sent to HMC), case flags (held on numbered parties), Notice of
Change (organisation policies per numbered slot), bundling, and payments.
