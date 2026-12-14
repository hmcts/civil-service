package uk.gov.hmcts.reform.civil.multiparty.model;

/**
 * Why a position or a claim ended. Data, not state: every ended position has the same answers to the state test
 * (nobody is expected to act, nothing can be done, no deadline runs), so the reason is recorded beside one ENDED state.
 */
public enum Outcome {
    DEFAULT_JUDGMENT,
    JUDGMENT_BY_ADMISSION,
    JUDGMENT,
    SETTLED,
    DISCONTINUED,
    NOT_PURSUED,
    DISMISSED,
    CLAIM_FORM_EXPIRED
}
