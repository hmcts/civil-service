package uk.gov.hmcts.reform.civil.multiparty.state;

import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState;
import uk.gov.hmcts.reform.civil.multiparty.entity.Hold;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import static uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState.CLOSED;
import static uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState.DECISION;
import static uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState.DIRECTIONS;
import static uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState.LISTED;
import static uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState.MEDIATION;
import static uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState.PENDING_ISSUE;
import static uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState.PLEADINGS;
import static uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState.PREPARATION;

/**
 * How a claim moves as a whole. During pleadings the claim itself does nothing: its lines move, each at its own
 * pace. The lines come back together when pleadings are complete, and from then on the claim's contested lines are
 * managed, heard and decided together.
 */
public final class ClaimStateMachine {

    private static final Set<ClaimState> OPEN = EnumSet.of(
        PLEADINGS, MEDIATION, DIRECTIONS, PREPARATION, LISTED, DECISION);
    private static final Predicate<ClaimContext> ALWAYS = c -> true;

    public static final List<ClaimTransition> TRANSITIONS = List.of(
        new ClaimTransition(Set.of(PENDING_ISSUE), ClaimAction.ISSUE, Actor.COURT,
                            ClaimContext::feePaid, "the issue fee is paid",
                            c -> PLEADINGS, "CPR 7.2"),
        new ClaimTransition(Set.of(PENDING_ISSUE), ClaimAction.CANCEL_UNISSUED, Actor.CLAIMANT,
                            ALWAYS, "none; nothing has been issued",
                            c -> CLOSED, "CANCEL_UNISSUED_CLAIM"),
        new ClaimTransition(Set.of(PLEADINGS), ClaimAction.START_CASE_MANAGEMENT, Actor.SYSTEM,
                            ClaimContext::pleadingsComplete,
                            "every defendant has defended, or the last defence period has ended",
                            c -> c.mediationApplies() ? MEDIATION : DIRECTIONS, "CPR 26.4(3), 26.6"),
        new ClaimTransition(Set.of(MEDIATION), ClaimAction.END_MEDIATION, Actor.COURT,
                            ClaimContext::anyOpenLine, "mediation did not settle every line",
                            c -> DIRECTIONS, "CPR 26.7(3)"),
        new ClaimTransition(Set.of(DIRECTIONS, PREPARATION), ClaimAction.GIVE_DIRECTIONS, Actor.COURT,
                            ALWAYS, "none; directions may be given again, after reconsideration or a review",
                            c -> PREPARATION, "CPR 27.4(1), 28.2, 29.2; PD 51R para 6C"),
        new ClaimTransition(Set.of(DIRECTIONS, PREPARATION), ClaimAction.LIST_HEARING, Actor.COURT,
                            ALWAYS, "none; a small claim may be listed with its directions",
                            c -> LISTED, "CPR 27.4(1)(a), 28.5, 29.2(2)"),
        new ClaimTransition(Set.of(LISTED), ClaimAction.VACATE_HEARING, Actor.COURT,
                            ALWAYS, "none; only the court moves a hearing or trial date",
                            c -> PREPARATION, "CPR 28.3, 29.5"),
        new ClaimTransition(Set.of(LISTED), ClaimAction.HOLD_HEARING, Actor.COURT,
                            ALWAYS, "none",
                            c -> DECISION, "CPR 27.8, 39.3"),
        new ClaimTransition(Set.of(DECISION), ClaimAction.ORDER_FURTHER_STEPS, Actor.COURT,
                            ClaimContext::anyOpenLine, "the hearing did not finally decide the claim",
                            c -> PREPARATION, "CPR 28.12, 29.2(1)(b); a case management or preliminary hearing"),
        new ClaimTransition(Set.of(LISTED), ClaimAction.DISMISS_FEE_UNPAID, Actor.SYSTEM,
                            ClaimContext::hearingFeeOverdue, "the hearing fee is unpaid past its due date",
                            c -> CLOSED, "CPR 3.7, 3.7A1"),
        new ClaimTransition(Set.of(DIRECTIONS, PREPARATION, DECISION), ClaimAction.DECIDE, Actor.COURT,
                            ALWAYS, "none; without a hearing only if every party agrees",
                            c -> CLOSED, "CPR 27.10, Part 40"),
        new ClaimTransition(OPEN, ClaimAction.CLOSE, Actor.SYSTEM,
                            ClaimContext::noOpenLines, "no line is still open",
                            c -> CLOSED, "follows from the lines"),
        new ClaimTransition(Set.of(CLOSED), ClaimAction.REOPEN, Actor.SYSTEM,
                            ClaimContext::anyOpenLine, "a judgment was set aside and its line is open again",
                            c -> PLEADINGS, "CPR 13.2, 13.3")
    );

    private ClaimStateMachine() {
    }

    public static Optional<ClaimTransition> find(ClaimContext context, ClaimAction action) {
        boolean followsFromLines = action == ClaimAction.CLOSE || action == ClaimAction.REOPEN;
        if (context.hold() == Hold.OFFLINE || context.held() && !followsFromLines) {
            return Optional.empty();
        }
        return TRANSITIONS.stream().filter(t -> t.appliesTo(context, action)).findFirst();
    }
}
