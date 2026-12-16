package uk.gov.hmcts.reform.civil.multiparty.entity;

/**
 * A hold that can apply at any step. It pauses a claim or a line without changing the step it is at.
 */
public enum Hold {
    NONE, STAYED, BREATHING_SPACE, OFFLINE
}
