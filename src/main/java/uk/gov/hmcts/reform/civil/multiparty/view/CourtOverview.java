package uk.gov.hmcts.reform.civil.multiparty.view;

import uk.gov.hmcts.reform.civil.multiparty.view.MultipartyView.ClaimView;

import java.util.List;
import java.util.UUID;

/**
 * A whole case as a judge or court staff see it: every claim and line in full, and every party with where they stand
 * on each claim. It is for reading how the claims and parties relate; it carries nothing to act with.
 *
 * @param parties every party on the case, in the order they joined
 * @param claims every claim, in the order they were brought, each with all of its lines
 */
public record CourtOverview(
    long caseReference,
    String caseState,
    Totals totals,
    List<PartyRow> parties,
    List<ClaimView> claims
) {

    /**
     * The case in numbers.
     *
     * @param deadlinesPassed open lines whose deadline has gone by
     */
    public record Totals(int parties, int claims, int openLines, int endedLines, int deadlinesPassed) {
    }

    public record PartyRow(UUID id, String name, String kind, List<Standing> standings) {
    }

    /**
     * One party's place on one claim.
     *
     * @param representedBy the firms acting for the party on this claim; a firm may act on some claims and not others
     */
    public record Standing(UUID claimId, int claimSequence, String capacity, List<String> representedBy) {
    }
}
