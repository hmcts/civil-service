package uk.gov.hmcts.reform.civil.multiparty.state;

/**
 * What can be done to a claim line. Several actions leave the line at the same step and only record a fact.
 */
public enum LineAction {
    NOTIFY_CLAIM,
    SERVE,
    DISMISS_NO_RESPONSE,
    DISMISS_NOT_SERVED,
    ACKNOWLEDGE_SERVICE,
    EXTEND_TIME,
    RESPOND,
    REQUEST_DEFAULT_JUDGMENT,
    SET_ASIDE_JUDGMENT,
    PROCEED,
    ACCEPT,
    DO_NOT_PROCEED,
    REQUEST_JUDGMENT_ON_ADMISSION,
    RECORD_PAID,
    SETTLE,
    DISCONTINUE,
    CONCLUDE
}
