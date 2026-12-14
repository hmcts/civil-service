package uk.gov.hmcts.reform.civil.multiparty.model;

/**
 * Debt respite for a party. It applies to them as a debtor across every claim, so it is a cross-cutting machine on the
 * party rather than extra copies of the journey states. Standard and mental-health respite differ only in how long the
 * deadline is, which is data, so they share one state.
 */
public enum BreathingSpace {
    NONE,
    IN_BREATHING_SPACE
}
