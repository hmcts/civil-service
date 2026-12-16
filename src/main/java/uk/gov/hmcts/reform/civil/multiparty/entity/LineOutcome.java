package uk.gov.hmcts.reform.civil.multiparty.entity;

/**
 * Why a line ended. A fact about the line, not a step.
 */
public enum LineOutcome {
    DEFAULT_JUDGMENT, JUDGMENT_ON_ADMISSION, JUDGMENT_AFTER_HEARING, SETTLED, DISCONTINUED, NOT_PROCEEDED, DISMISSED, STRUCK_OUT
}
