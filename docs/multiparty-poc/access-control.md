# Multiparty PoC: access control (CFTD-115)

CCD's model, a case role per party slot and permissions per field, cannot say "this user acts for 14 of the 22
defendants on claim 1 and for 3 of them on claim 2". In the PoC, CCD only admits a user to the case. The service decides
who the user is on the case, what they see and what they may do, from its own tables.

## One policy

`CaseAccessPolicy.evaluate(user, case, now)` returns a `CaseAccess` that answers three questions. Views, event handlers
and screens call it; none carries rules of its own.

| Question | `CaseAccess` |
|---|---|
| Which parties am I, or do I act for? | `partiesIAm()`, `actingFor(claimId)`, `partiesActedFor()` |
| Which claims and parties may I see, and in how much detail? | `claimDetail(claimId)`, `partyDetail(claimId, partyId)`: `FULL`, `SUMMARY`, `OUTLINE` or `NONE` |
| Which actions may I take, on which claim, for which parties? | `mayAct(action, claimId, parties)`, which returns `ALLOWED` or the reason it is refused |

The rules it applies:

- **Citizens** are the party whose `idam_user_id` is theirs. They act for themselves on each claim they are on, unless
  a representative acts for them on that claim (a represented party acts through their representative). They still see
  their own detail in full.
- **Representatives** are firms. A user acts for every party covered by an active appointment of an agent whose PRD
  organisation is the user's own, on that appointment's claims only. An appointment to a group covers its current
  members.
- **Witnesses and experts** are agents too, but never give access.
- **What a party sees:** everything about the parties they are or act for; a summary of everyone else on a claim they
  are on (name, capacity, step, response type and representative, because a defence is served on every party under
  CPR 15.6); only the outline of claims they are not on (who is on it and its state, no responses).
- **Actions:** every party named must be on the claim in the capacity the action needs (a defendant responds, a
  claimant decides), and the user must act for each of them. One party outside the user's clients refuses the whole
  submission, and nothing changes. Claimants on one claim decide together.
- **Staff and judiciary see the whole case.** Staff may also act for any party, for example to record a response that
  arrived on paper. Judiciary act through orders, so the policy does not let them take party actions. This is stated
  in `CaseUser.INTERNAL_ROLES` and `STAFF_ROLES`, not left as a side effect.

Granting or ending an appointment changes the answer at once, with no change to the CCD definition
(`CaseAccessPolicyTest.grantingAndEndingAnAppointmentChangesAccessWithNoDefinitionChange`).

## The four layers, compared with PCS

| Layer | PCS | PoC |
|---|---|---|
| Admission | Generic case roles plus `caseAccessGroups` derived on read | Unchanged in the PoC: CCD case roles admit the user. Moving Civil to generic roles and access groups is part of lifting the cap (see `migration.md`) |
| Who the user is | IDAM id to party; organisation to parties through `claim_party_organisation` | IDAM id to party; organisation to parties through `appointment`, which also says which claims |
| Reads | Filtered in each view class | One policy; `ParticipationView` and the screens only render what it allows |
| Writes | Checked in each handler | `MultipartyActions` asks `mayAct` before the state machines, for every party named |

Improvements on PCS: one policy instead of rules spread across views and handlers; no shortcut when there is one
defendant; claims are first class, so a firm can act for a party on one claim and not another.

## Tests

`CaseAccessPolicyTest` runs against the seeded cases:

| Acceptance criterion | Test |
|---|---|
| Two representatives opening the same case see different content | `twoRepresentativesOpeningTheSameCaseSeeDifferentContent` (Aldgate sees claim 2 in full; Bramley sees its outline, and Driver 01 only in summary) |
| A representative acting across two claims | `representativeActsForTheirGroupOnEachClaimTheirAppointmentCovers` |
| An event for a party the user does not represent is rejected | `actionForAPartyTheUserDoesNotRepresentIsRefused` |
| An event naming a party on a claim the user has no part in is rejected | `actionNamingAPartyOnAClaimTheUserHasNoPartInIsRefused` |
| Acting for a selected subset in one submission | `representativeCanActForASelectedSubsetInOneSubmission`; end to end in `MultipartyScreensTest` and `DivergentDefendantResponseTest` |
| Granting and ending representation without definition changes | `grantingAndEndingAnAppointmentChangesAccessWithNoDefinitionChange` |
| Caseworker and judicial access | `staffAndJudgesSeeEverythingButOnlyStaffActForParties` |

## Every route by which case data leaves the service

| Route | Covered by the policy? | Status | Notes |
|---|---|---|---|
| Case view (`GET /ccd-persistence/cases`) | Yes, for the new fields | Verified (unit tests) | `mpClaims`, `mpPartiesSummary` and `mpActingFor` are built per user. The numbered fields are projected as today and still rely on CCD field permissions. |
| `case_event` snapshots (case history) | Yes, by exclusion | Verified on the local stack (the snapshots of the walkthrough's events hold none of the per-user fields) | The runtime loads the case view while writing the snapshot. The per-user fields are only added on a `GET`, so a snapshot never holds one user's view. Found while building the PoC; worth a runtime-level answer (a view load with no user for snapshots). |
| Multiparty events (`ext:mpRespond`, `ext:mpDecide`) | Yes | Verified on the local stack, through data-store | The handler resolves the user from the forwarded token and calls `mayAct` before changing anything; a refusal reaches the screen as data-store's 422 with the policy's reason. |
| Existing (JSON-defined) events | No | Not covered | Governed by case roles and field permissions on the numbered fields, as today. |
| Service-owned screens | Yes | Verified (`MultipartyScreensTest`, and on the local stack) | Every page and submission goes through the policy. |
| Elasticsearch search results | No | Not covered | Data-store searches the index itself and applies CCD's field permissions. The indexed document comes from a case view load with no user, so it has only the numbered fields and none of the per-user fields: nothing leaks, but search cannot be party-aware. Party-level search needs either per-party documents or a service-side search API. |
| Global search (`SearchCriteria`) | No | Assumed unchanged | Computed by the SDK from the definition after the view loads; `SearchParty` still comes from the numbered fields, so parties beyond the numbered model are not searchable yet. |
| Document download through CDAM | No | Not covered | CDAM checks case-level access through data-store. A document filed by one defendant can be downloaded by anyone admitted to the case. Needs CDAM to ask the service, or documents keyed to parties with a service-side download check. |
| Work allocation tasks | No | Not covered | Tasks are keyed by case and task type and assigned by role. Per-position tasks (for example "decide on Driver 07's response") need party and claim attributes on tasks. |
| Notifications | No | Not covered | Generated by handlers addressed to numbered slots. The policy's `actingFor` is the natural way to find who to tell. |
| Generated documents (Docmosis) | No | Not covered | Templates take numbered parties; a per-recipient document would be built from the policy's view. |
