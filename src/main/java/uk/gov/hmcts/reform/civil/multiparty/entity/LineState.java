package uk.gov.hmcts.reform.civil.multiparty.entity;

/**
 * Where one defendant stands on a claim against the claimants treated alike.
 */
public enum LineState {
    AWAITING_SERVICE, AWAITING_PARTICULARS, AWAITING_RESPONSE, AWAITING_CLAIMANT, SETTLING, IN_CASE_MANAGEMENT, ENDED
}
