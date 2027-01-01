# General application hearing request: field mapping

What `/serviceHearingValues` sends to HMC for a general application, next to what the main
case sends and what the general application's own manual hearing notice uses. Written
31 December 2026 for DTSCCI-7415, before changing the parties.

Everything below was read from the code on `DTSCCI-7333-ga-hearing-values`. Where a row says
a value was seen in List Assist, that is from Leanne Kershaw's screenshot of hearing
`2030128496` on 30 December 2026.

## The three sources

| | What it is |
| --- | --- |
| **Main case** | `HearingValuesService` main branch, the established path |
| **GA today** | `HearingValuesService` general application branch, added by the PoC |
| **Manual notice** | `GaHearingFormGenerator`, the notice for a manually scheduled GA hearing |

## Parties: the substantive gap

| | Parties sent |
| --- | --- |
| Main case | the **litigants**, plus their representatives separately under `PartyRole.LEGAL_REP_ROLE` (`HearingsPartyMapper.buildPartyObjectForHearingPayload`) |
| Manual notice | the **litigants**: `claimant1PartyName`, `claimant2PartyName`, `defendant1PartyName`, `defendant2PartyName`, `applicantPartyName`, with solicitors attached as *references* only (`applicantSolicitor1Reference`, `respondentSolicitor1Reference`), and each party's appearance gated by `canViewClaimant` / `canViewResp`, which resolve to `isWithNoticeOrAgreed` |
| GA today | the **solicitors**, placed directly in the applicant and respondent roles. No litigants. No representative role. One per side |

Three consequences, all observable:

- every participant reads **Self Represented** in List Assist, because there is no representation to show
- a participant can be named with an **email address**, because `generalApplicationPartyName` falls back to the solicitor's email when the record has no forename or surname
- each solicitor appears **twice**, because `toGeneralApplicationParties` adds an organisation party and an individual party for the same person

The manual notice and the main case agree with each other. The general application HMC path is
the outlier.

## Fields the GA path does not set

All five are set by the main case.

| Field | Main case source | Notes |
| --- | --- | --- |
| `caseSLAStartDate` | `getCaseSLAStartDate(caseData)` | not investigated for a GA equivalent |
| `facilitiesRequired` | `getFacilitiesRequired(caseData)` | main case derives this from case flags, which a GA does not carry |
| `listingComments` | `getListingComments(caseData)` | the manual notice has `generalAppHearingNoticeInformation`, a plausible source |
| `hearingChannels` | `getHearingChannels(authToken, hmctsServiceID, caseData)` | the manual notice uses `gaHearingNoticeDetail.channel` |
| `caseFlags` | `getCaseFlags(caseData)` | known absent, recorded on 17 December as not blocking the request |

## Fields set, but not the same way

| Field | Main case | GA today | Comment |
| --- | --- | --- | --- |
| `hmctsServiceID` | `getHmctsServiceID(caseData, paymentsConfiguration)`, derived spec or unspec | `paymentsConfiguration.getSiteId()`, hardcoded unspec | known since 15 December, should come from the parent claim |
| `caseCategories` | from the case's own track | from the **parent claim's** track | correct, and confirmed by the HMC team on 17 December. A GA has no track of its own |
| `caseManagementLocationCode` | the case's base location | the GA's base location | correct. CNBC by default, and follows a judge transfer to a local court under DTSCCI-7037 |
| `hearingLocations` | `[{locationId, COURT}]` from the same base location | the same, added 30 December | was absent entirely until then. Whether it changes the venue List Assist derives is **untested** |
| `externalCaseReference` | null | the parent claim reference | deliberate, so HMC can see which claim a GA hearing belongs to |

## Not a gap, despite appearances

`hearingType`, `duration`, `hearingWindow`, `panelRequirements` and `numberOfPhysicalAttendees`
come from shared no-arg mappers that return `null`, `0`, `null`, `null` and `0`. **The main case
sends exactly the same.** So the blank `Hearing Type` in List Assist is not a general application
defect, and should not be fixed here on that basis. It is presumably filled in during the ExUI
request journey. Worth confirming with the HMC team rather than assuming.

## Suggested order of work

1. **Parties.** Follow the manual notice: litigants as the parties, solicitors as representatives.
   This fixes the self represented reading, the email as a name, and the duplicates together,
   and it needs the business to confirm that an HMC request should match the notice
2. **`hmctsServiceID`** from the parent claim, which is a known defect independent of the rest
3. **`listingComments` and `hearingChannels`**, where the manual notice already has a source
4. **`caseSLAStartDate`, `facilitiesRequired`, `caseFlags`** only if HMC asks for them. None has
   blocked a request so far

## Notes

- **Currency:** 31 December 2026, against `DTSCCI-7333-ga-hearing-values`
- PR 8827 is a proof of concept and is not intended to merge. This mapping is for whatever
  supersedes it
