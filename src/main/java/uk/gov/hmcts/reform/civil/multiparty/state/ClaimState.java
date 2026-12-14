package uk.gov.hmcts.reform.civil.multiparty.state;

/**
 * The state of a claim as a whole. Most of the journey happens on the parties' positions; the claim only moves when
 * something applies to all of them at once.
 */
public enum ClaimState {
    /** Waiting for the fee or for issue. The claimant or the court acts. */
    PENDING_ISSUE,
    /** Issued. The statements of case are being exchanged, position by position. */
    ISSUED,
    /** Referred to mediation. The mediation service acts and its deadline runs. */
    IN_MEDIATION,
    /** The court manages the dispute between everyone still in it: allocation, directions, hearing. */
    CASE_MANAGEMENT,
    /**
     * Nothing left to decide. The reason is data ({@code outcome}).
     */
    ENDED
}
