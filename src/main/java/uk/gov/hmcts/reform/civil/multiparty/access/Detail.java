package uk.gov.hmcts.reform.civil.multiparty.access;

/**
 * How much a user may see of a party on a claim, or of a claim.
 */
public enum Detail {
    /** Nothing: the item is left out. */
    NONE,
    /** Name and capacity only. For a claim: that it exists, who is on it and its state, but no responses. */
    OUTLINE,
    /**
     * What every party to the claim is entitled to: name, capacity, the party's step, the response filed (a defence is
     * served on every other party, CPR 15.6) and who represents them. No contact details or admitted amounts.
     */
    SUMMARY,
    /** Everything, including contact details, address and the detail of the response. */
    FULL;

    public boolean atLeast(Detail other) {
        return compareTo(other) >= 0;
    }
}
