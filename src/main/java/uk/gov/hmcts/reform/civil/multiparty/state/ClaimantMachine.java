package uk.gov.hmcts.reform.civil.multiparty.state;

import uk.gov.hmcts.reform.civil.multiparty.model.Outcome;

import java.util.EnumSet;
import java.util.Set;

import static uk.gov.hmcts.reform.civil.multiparty.state.PositionState.ACTIVE;
import static uk.gov.hmcts.reform.civil.multiparty.state.PositionState.ENDED;

/**
 * A claimant's position on one claim. It is deliberately tiny: what a claimant does next is decided by the defendants'
 * positions (serve this defendant, decide on that one's response), so the claimant's own state only says whether they
 * are still pursuing the claim.
 */
public final class ClaimantMachine {

    /** What can happen to a claimant's position. */
    public enum Trigger {
        END
    }

    public static final Set<PositionState> STATES = EnumSet.of(ACTIVE, ENDED);

    public static final Machine<PositionState, Trigger, PositionContext> MACHINE =
        Machine.<PositionState, Trigger, PositionContext>builder("Claimant position", STATES)
            .on(Trigger.END, ACTIVE, ENDED, ClaimantMachine::endAllowed,
                "other claimants consent to a discontinuance, or the court permits", "CPR 38.2(2)(c)")
            .build();

    private ClaimantMachine() {
    }

    private static boolean endAllowed(PositionContext c) {
        Outcome outcome = c.outcome();
        if (outcome == null) {
            return true;
        }
        if (outcome != Outcome.DISCONTINUED) {
            return true;
        }
        boolean otherClaimantsActive = c.participation().positionsOn(c.claim().getId()).stream()
            .anyMatch(other -> other.isClaimant() && other.getState() == ACTIVE
                && !other.getId().equals(c.position().getId()));
        return !otherClaimantsActive || c.othersConsent();
    }
}
