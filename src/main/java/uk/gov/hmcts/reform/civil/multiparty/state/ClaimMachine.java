package uk.gov.hmcts.reform.civil.multiparty.state;

import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static uk.gov.hmcts.reform.civil.multiparty.state.ClaimState.CASE_MANAGEMENT;
import static uk.gov.hmcts.reform.civil.multiparty.state.ClaimState.ENDED;
import static uk.gov.hmcts.reform.civil.multiparty.state.ClaimState.IN_MEDIATION;
import static uk.gov.hmcts.reform.civil.multiparty.state.ClaimState.ISSUED;
import static uk.gov.hmcts.reform.civil.multiparty.state.ClaimState.PENDING_ISSUE;

/**
 * A claim as a whole. It moves only when something is true of all its defendants at once: the statements of case are
 * closed (so the court can manage the dispute), or nobody is left to pursue.
 */
public final class ClaimMachine {

    /** What can happen to a claim. */
    public enum Trigger {
        ISSUE,
        REFER_TO_MEDIATION,
        START_CASE_MANAGEMENT,
        END
    }

    /** Small claims track limit (CPR 26.9(4)), used for the mediation referral. */
    static final BigDecimal SMALL_CLAIMS_LIMIT = new BigDecimal("10000");

    /** What the claim guards read. */
    public record Context(CaseParticipation participation, ClaimEntity claim, LocalDateTime now, boolean courtEnds) {

        List<ClaimPartyEntity> defendants() {
            return participation.positionsOn(claim.getId()).stream().filter(ClaimPartyEntity::isDefendant).toList();
        }
    }

    public static final Set<ClaimState> STATES = EnumSet.of(PENDING_ISSUE, ISSUED, IN_MEDIATION, CASE_MANAGEMENT,
        ENDED);

    public static final Machine<ClaimState, Trigger, Context> MACHINE =
        Machine.<ClaimState, Trigger, Context>builder("Claim", STATES)
            .on(Trigger.ISSUE, PENDING_ISSUE, ISSUED, "CPR 7.2")
            .on(Trigger.REFER_TO_MEDIATION, ISSUED, IN_MEDIATION,
                c -> pleadingsClosed(c) && anyProceeding(c) && smallSpecifiedClaim(c),
                "statements of case closed, specified small claim", "CPR 26.4(3), 26.9(4); PD 51ZE")
            .on(Trigger.START_CASE_MANAGEMENT, EnumSet.of(ISSUED, IN_MEDIATION), CASE_MANAGEMENT,
                c -> pleadingsClosed(c) && anyProceeding(c),
                "statements of case closed, someone proceeding", "CPR 20.13, 26.4(3)")
            .on(Trigger.END, EnumSet.of(PENDING_ISSUE, ISSUED, IN_MEDIATION, CASE_MANAGEMENT), ENDED,
                c -> c.courtEnds() || allDefendantsEnded(c),
                "every defendant's position ended, or the court ends it", "CPR 3.1(2)(m), 38.2(1)")
            .build();

    private ClaimMachine() {
    }

    /**
     * CPR 26.4(3) adapted: with several defendants, case management starts when every defendant has defended (and the
     * claimant has decided on it) or ended, or their time for defending has expired, whichever is sooner.
     */
    static boolean pleadingsClosed(Context c) {
        return c.defendants().stream().allMatch(position -> switch (position.getState()) {
            case PROCEEDING, ENDED -> true;
            case AWAITING_RESPONSE -> position.getDeadline() != null && c.now().isAfter(position.getDeadline());
            default -> false;
        });
    }

    static boolean anyProceeding(Context c) {
        return c.defendants().stream().anyMatch(position -> position.getState() == PositionState.PROCEEDING);
    }

    static boolean allDefendantsEnded(Context c) {
        List<ClaimPartyEntity> defendants = c.defendants();
        return !defendants.isEmpty() && defendants.stream().allMatch(position -> position.getState().isEnded());
    }

    private static boolean smallSpecifiedClaim(Context c) {
        ClaimEntity claim = c.claim();
        return claim.getCategory() == ClaimCategory.SPECIFIED
            && claim.getAmountClaimed() != null
            && claim.getAmountClaimed().compareTo(SMALL_CLAIMS_LIMIT) <= 0;
    }
}
