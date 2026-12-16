# Screens (CFTD-112, CFTD-113, CFTD-116)

One page, `src/main/resources/multiparty-demo/index.html`, built only from what `MultipartyView` returns for the
signed-in user. It is not yet opened from Manage Cases.

## Solicitor (CFTD-112)

![Claimant solicitor on a 1 v 2 case](screens/claimant-llp.png)

- "You act for" lists every party the firm represents on the case, however many.
- "What you can do now" gathers every open action across all claims and parties, with deadlines.
- Each claim is a section: what it is, what it arose from, which side the firm is on, and a row per defendant with
  its own step, response, deadline and buttons.
- An action for a line with several claimants offers a tick list, so a firm can act for some and not others. That
  splits the line.
- A row the firm is not party to is shown in summary, greyed, with no buttons.

## Divergent 1 v 2 response (CFTD-116)

The screenshot above is the case after the two defendants answered differently: one defends, one admits in full.

| | Today | Here |
|---|---|---|
| Second defendant answers differently | `DIVERGENT_RESPOND_GO_OFFLINE`; the case leaves the service | Two rows at their own step; the case stays |
| What the claimant's solicitor sees | One response screen for the case, then nothing | A row per defendant with the choices that fit that response |
| What they can do | Nothing online | Request judgment on the admission against one, proceed against the other |
| What the other defence firm sees | The same case data as everyone | Their own line in full; the other in summary, without the amount |
| When a judge gets it | Offline | When every remaining defendant has defended or run out of time |

`MultipartyDemoIntegrationTest` drives this from the two responses to the case reaching a judge.

Not rebuilt: the response form itself. The existing 1v2 response event collects far more than a response type and
an amount (defence details, directions questionnaire, payment plans). The PoC shows that the outcome can be held
and acted on per defendant, not that the form has been re-done.

## Citizen (CFTD-113)

![An unrepresented defendant among twenty](screens/tenant-4.png)

The same page for an unrepresented defendant on a case with twenty. They see what they can do, their own row, and
the other nineteen folded away in summary. Nothing was written for the citizen beyond hiding other parties' rows:
the list of actions comes from the same state machine and the same policy.

That supports the claim that solving the state model makes the citizen side simpler. It is a thin slice: no
content design, no Welsh, and not in the citizen frontend.

## Court

![Court staff on four linked claims](screens/court.png)

Court users see every claim. The chain of claims is shown by "arising from claim N".

A judge also has their own page, opened from Manage Cases, that draws how the claims and parties relate. It is
described in [service-owned-screens.md](service-owned-screens.md#the-courts-view).

![The judge's view of four linked claims](screens/judge-claims-and-parties.png)
