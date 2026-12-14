package uk.gov.hmcts.reform.civil.multiparty.model;

/**
 * A numbered party field in the case blob. Parties that fit the four shapes Civil supports today are projected into
 * these fields so that existing handlers, the CCD definition and search keep working while both models exist.
 */
public enum LegacySlot {
    APPLICANT_1("applicant1", Capacity.CLAIMANT),
    APPLICANT_2("applicant2", Capacity.CLAIMANT),
    RESPONDENT_1("respondent1", Capacity.DEFENDANT),
    RESPONDENT_2("respondent2", Capacity.DEFENDANT);

    private final String field;
    private final Capacity capacity;

    LegacySlot(String field, Capacity capacity) {
        this.field = field;
        this.capacity = capacity;
    }

    public String field() {
        return field;
    }

    public Capacity capacity() {
        return capacity;
    }
}
