package uk.gov.hmcts.reform.civil.multiparty.model;

/**
 * Someone who acts for or supports parties without being a party. Only representatives get access to the case.
 */
public enum AgentKind {
    REPRESENTATIVE, WITNESS, EXPERT
}
