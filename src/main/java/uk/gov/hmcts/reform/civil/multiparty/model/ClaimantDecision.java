package uk.gov.hmcts.reform.civil.multiparty.model;

/**
 * The claimant's decision on one defendant's response, recorded on that defendant's position.
 *
 * <p>Claimants on the same claim decide together. A claimant who does not want to go on leaves the claim, which ends
 * their own position, and the rest decide. Claimants who need to decide differently about the same defendant are on
 * separate claims (CPR 7.3 allows one claim form to start several claims).
 */
public enum ClaimantDecision {
    /** Take the dispute with this defendant on to case management. */
    PROCEED,
    /** Do not go on against this defendant. */
    NOT_PROCEED,
    /** Accept the admission (and any payment terms offered). */
    ACCEPT_ADMISSION,
    /** Reject a part admission and go on for the whole claim. */
    REJECT_ADMISSION
}
