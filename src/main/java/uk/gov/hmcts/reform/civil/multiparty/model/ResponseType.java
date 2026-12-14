package uk.gov.hmcts.reform.civil.multiparty.model;

/**
 * A defendant's response to a claim, recorded on their position as data. It decides which of the claimant's
 * decisions are allowed next (a guard), not which state the position is in.
 *
 * <p>A counterclaim is not a response type here, unlike {@code RespondentResponseType.COUNTER_CLAIM}: the defendant
 * defends the claim and the counterclaim becomes a claim of its own, with the parties' capacities reversed.
 */
public enum ResponseType {
    /** Denies the claim (CPR 15). */
    FULL_DEFENCE(true),
    /** Defends on the ground that the money claimed has already been paid (CPR 15.10). */
    STATES_PAID(true),
    /** Admits part of a specified claim and defends the rest (CPR 14). */
    PART_ADMISSION(true),
    /** Admits the whole of a specified claim, or liability for an unspecified one (CPR 14). */
    FULL_ADMISSION(false);

    private final boolean disputes;

    ResponseType(boolean disputes) {
        this.disputes = disputes;
    }

    /** Whether some part of the claim is still in dispute, so that the claimant can take it on to case management. */
    public boolean disputes() {
        return disputes;
    }

    public boolean admits() {
        return this == PART_ADMISSION || this == FULL_ADMISSION;
    }
}
