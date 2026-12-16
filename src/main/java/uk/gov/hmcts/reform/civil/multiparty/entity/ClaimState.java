package uk.gov.hmcts.reform.civil.multiparty.entity;

/**
 * The steps a claim goes through as a whole. While a claim is in PLEADINGS its lines move separately.
 */
public enum ClaimState {
    PENDING_ISSUE, PLEADINGS, MEDIATION, DIRECTIONS, PREPARATION, LISTED, DECISION, CLOSED
}
