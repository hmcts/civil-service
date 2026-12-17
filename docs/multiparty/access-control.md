# Access control (CFTD-115)

CCD decides whether a user can open a case. The service decides what they see and do in it.

`AccessPolicy` is built for one user on one case and answers every question: which claims, which lines and in how
much detail, which parties and in how much detail, and whether the user may take a given step on a given line.
`MultipartyViewBuilder` asks it for every read. `MultipartyCaseService.act` asks it before every write. There is
no other path to the tables for a user.

## How a user is matched to parties

| The user is | Matched by | Acts for |
|---|---|---|
| A party in person | `party.idam_id` | That party, on every claim they are on |
| A representative or litigation friend | `engagement.organisation_id` (the user's organisation, from reference data) or `engagement.idam_id` | The party of each current engagement, on that engagement's claim or on all claims |
| A witness or expert | — | Nobody. Recorded, no access |
| Court staff or a judge | IDAM role | Sees everything; takes court steps only |

No CCD case role names a party. Nothing runs out at two.

## What is visible

| | Not on the claim | On the claim, not on the line | On the line |
|---|---|---|---|
| Claim | Hidden | Shown | Shown |
| Line: defendant, step, response type, deadline | Hidden | Shown | Shown |
| Line: amount admitted, liability | Hidden | Hidden | Shown |
| Party contact details | Hidden | Name only | Own parties in full, others by name |

A user with no standing gets "not found", the same as for a case that does not exist.

Two points here are guesses that need a decision. Parties to a claim see the type of every other party's response,
on the basis that statements of case are served on all parties. And a party to one claim sees nothing of the other
claims on the case, although CPR 20.12 gives a new additional-claim defendant the earlier statements of case.

## Tests

`AccessPolicyTest` (9) and `MultipartyCaseIntegrationTest`: two defence firms on one case see different detail and
neither can respond for the other's client; the claimant firm acts on every line; an unrepresented defendant among
twenty sees one line in full; one firm acts for fifty claimants with an engagement for each; an engagement limited to two
claims gives nothing on the third; an expert has no access; an ended engagement gives none and the new firm takes
over.

## Routes by which case data leaves the service

| Route | Goes through the policy? |
|---|---|
| `/multiparty/cases/...` (read and act) | Yes |
| `/testing-support/multiparty/...` | Yes, but the caller chooses who to be. Off unless two properties are set |
| `/ccd-persistence/cases` (CCD reading the case) | **No.** It returns the stored case with numbered fields rebuilt, the same for every user. The request carries no user |
| CCD search and Elasticsearch | **No.** Not looked at. Anything indexed is visible to whoever CCD lets search |
| Documents through CDAM | **No.** Not looked at. Document access follows CCD's rules, not these |
| Notifications, robotics, Caseman mapper, dashboards | **No.** They read the case blob as today |

So the policy governs the new screens only, and that is where per-user rules have to stay. Filtering the CCD view
per user is not an option, even if the runtime passed the user to `CaseView`: the runtime snapshots the view into
`ccd.case_event.data` in the submitting request, and both the search index and event history are built from that
row. A view filtered for the current user would leave search and history holding whatever the last submitter could
see. PCS's citizen redaction in `PartiesView` has this property.

The rule for the CCD view is therefore: it is the same for every user, and anything in it is readable by every role
the definition grants the field to, including through search. The open design question is what multiparty data goes
into that view at all. For a case that fits two-by-two it is the numbered fields, as today. For a case that does
not, the PoC puts nothing party-specific there.

## Not done

- `CaseUserResolver` treats a fixed list of IDAM roles as court users. It does not use role assignment.
- Nothing audits who looked at what.
- Organisation-level matching means every user in a firm has the same access to a case.
