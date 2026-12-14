package uk.gov.hmcts.reform.civil.multiparty.model;

/**
 * What brought a claim into the case. Counterclaims and additional claims are both CPR Part 20 claims.
 */
public enum ClaimKind {
    CLAIM, COUNTERCLAIM, ADDITIONAL_CLAIM
}
