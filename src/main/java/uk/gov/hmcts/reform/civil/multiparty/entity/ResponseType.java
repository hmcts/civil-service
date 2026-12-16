package uk.gov.hmcts.reform.civil.multiparty.entity;

/**
 * What a defendant answered. A counterclaim is a defence together with a new claim, so it is not a response type.
 */
public enum ResponseType {
    FULL_DEFENCE, FULL_ADMISSION, PART_ADMISSION
}
