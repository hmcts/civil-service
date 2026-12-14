package uk.gov.hmcts.reform.civil.multiparty.state;

import java.util.EnumSet;
import java.util.Set;

/**
 * A party's position on one claim. Defendants and claimants run separate machines over this one enum, because the
 * two share a column and an ENDED state; {@link DefendantMachine} and {@link ClaimantMachine} say which states each
 * uses.
 */
public enum PositionState {
    /** Defendant: the claim form has not been served. The claimant acts; the service deadline runs (CPR 7.5). */
    NOT_SERVED("Not served"),
    /** Defendant, unspecified claims only: served without particulars. The claimant acts; CPR 7.4(1)(b) runs. */
    AWAITING_PARTICULARS("Awaiting particulars"),
    /** Defendant: served. The defendant acts; the response deadline runs (CPR 10.3, 15.4, 15.5). */
    AWAITING_RESPONSE("Response due"),
    /** Defendant: has responded. The claimants act; the deadline to decide runs. */
    AWAITING_CLAIMANT_DECISION("Claimant to decide"),
    /** Defendant: the dispute with this defendant goes on under the court's management. */
    PROCEEDING("Proceeding"),
    /** Claimant: pursuing the claim. */
    ACTIVE("Pursuing"),
    /**
     * Either: nothing left to do on this claim. The reason is data ({@code outcome}).
     */
    ENDED("Ended");

    /** Defendant states in which the statements of case are still being exchanged. */
    public static final Set<PositionState> PLEADING = EnumSet.of(
        NOT_SERVED, AWAITING_PARTICULARS, AWAITING_RESPONSE, AWAITING_CLAIMANT_DECISION);

    private final String label;

    PositionState(String label) {
        this.label = label;
    }

    /** How screens and the case tab name the step. */
    public String label() {
        return label;
    }

    public boolean isEnded() {
        return this == ENDED;
    }
}
