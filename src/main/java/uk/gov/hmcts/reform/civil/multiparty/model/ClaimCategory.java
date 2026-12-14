package uk.gov.hmcts.reform.civil.multiparty.model;

/**
 * The two claim categories Civil runs today, specified (a fixed sum) and unspecified (damages). The journey branches on
 * the category only for the steps that really differ.
 */
public enum ClaimCategory {
    SPECIFIED,
    UNSPECIFIED
}
