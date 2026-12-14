package uk.gov.hmcts.reform.civil.multiparty.model;

/**
 * Whether a claim is stayed. A cross-cutting machine: a stay can fall at almost any step, and the claim resumes at the
 * same step when it is lifted.
 */
public enum Stay {
    NONE,
    STAYED
}
