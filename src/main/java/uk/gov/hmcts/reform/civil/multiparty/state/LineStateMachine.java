package uk.gov.hmcts.reform.civil.multiparty.state;

import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState;
import uk.gov.hmcts.reform.civil.multiparty.entity.Hold;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineOutcome;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineState;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import static uk.gov.hmcts.reform.civil.multiparty.entity.LineState.AWAITING_CLAIMANT;
import static uk.gov.hmcts.reform.civil.multiparty.entity.LineState.AWAITING_PARTICULARS;
import static uk.gov.hmcts.reform.civil.multiparty.entity.LineState.AWAITING_RESPONSE;
import static uk.gov.hmcts.reform.civil.multiparty.entity.LineState.AWAITING_SERVICE;
import static uk.gov.hmcts.reform.civil.multiparty.entity.LineState.ENDED;
import static uk.gov.hmcts.reform.civil.multiparty.entity.LineState.IN_CASE_MANAGEMENT;
import static uk.gov.hmcts.reform.civil.multiparty.entity.LineState.SETTLING;

/**
 * How one defendant's position on a claim moves, against the claimants treated alike.
 *
 * <p>Seven steps. A step exists only where who acts next, what they can do, or the deadline that is running differs
 * from every other step. Everything else is a guard on a transition or a fact on the line: the type of response,
 * whether service was acknowledged, an agreed extension, why the line ended. Party numbers and how many parties
 * there are never appear: two defendants who answer differently are two lines at different steps.
 */
public final class LineStateMachine {

    private static final Set<LineState> OPEN = EnumSet.of(
        AWAITING_SERVICE, AWAITING_PARTICULARS, AWAITING_RESPONSE, AWAITING_CLAIMANT, SETTLING,
        IN_CASE_MANAGEMENT);
    private static final Set<LineState> BEFORE_SERVICE = EnumSet.of(AWAITING_SERVICE, AWAITING_PARTICULARS);
    private static final Predicate<LineContext> ALWAYS = c -> true;
    private static final Function<LineContext, LineOutcome> NO_OUTCOME = c -> null;

    public static final List<LineTransition> TRANSITIONS = List.of(
        rule(Set.of(AWAITING_SERVICE), LineAction.NOTIFY_CLAIM, Actor.CLAIMANT,
             c -> !c.specified() && !c.stepOverdue(),
             "an unspecified claim, within four months of issue; the details are then due in 14 days",
             AWAITING_PARTICULARS, "PD 51ZB paras 3.4, 4.1; CPR 7.5"),
        rule(BEFORE_SERVICE, LineAction.SERVE, Actor.CLAIMANT,
             c -> !c.stepOverdue(), "within the period for service; the details may go with the claim form",
             AWAITING_RESPONSE, "CPR 7.4, 7.5; PD 51ZB paras 3.9, 4.3"),
        ends(BEFORE_SERVICE, LineAction.DISMISS_NOT_SERVED, Actor.SYSTEM,
             LineContext::stepOverdue, "the period for service, or for the details, has passed",
             LineOutcome.DISMISSED, "CPR 7.5; PD 51ZB paras 3.4, 3.9"),
        ends(Set.of(AWAITING_RESPONSE), LineAction.DISMISS_NO_RESPONSE, Actor.SYSTEM,
             c -> !c.specified() && c.unansweredForSixMonths(),
             "an unspecified claim with no response six months after its details were notified",
             LineOutcome.DISMISSED, "PD 51ZB para 6.7"),

        rule(Set.of(AWAITING_RESPONSE), LineAction.ACKNOWLEDGE_SERVICE, Actor.DEFENDANT,
             ALWAYS, "none; extends the response deadline to 28 days",
             AWAITING_RESPONSE, "CPR 10.3, 15.4(1)(b)"),
        rule(Set.of(AWAITING_RESPONSE), LineAction.EXTEND_TIME, Actor.DEFENDANT,
             ALWAYS, "agreed with the claimants, up to 28 more days",
             AWAITING_RESPONSE, "CPR 15.5"),
        rule(Set.of(AWAITING_RESPONSE), LineAction.RESPOND, Actor.DEFENDANT,
             ALWAYS, "none; a late response is accepted until judgment is entered",
             AWAITING_CLAIMANT, "CPR 9.2, 14.2, 15.2"),
        new LineTransition(
            Set.of(AWAITING_RESPONSE), LineAction.REQUEST_DEFAULT_JUDGMENT, Actor.CLAIMANT,
            LineContext::responseOverdue, "the response deadline has passed and nothing bars judgment",
            c -> c.specified() ? ENDED : IN_CASE_MANAGEMENT,
            c -> c.specified() ? LineOutcome.DEFAULT_JUDGMENT : null,
            "CPR 12.3, 12.5, 12.9(1)"),
        rule(Set.of(ENDED), LineAction.SET_ASIDE_JUDGMENT, Actor.COURT,
             c -> c.outcome() == LineOutcome.DEFAULT_JUDGMENT, "the line ended in default judgment",
             AWAITING_RESPONSE, "CPR 13.2, 13.3"),

        rule(Set.of(AWAITING_CLAIMANT), LineAction.PROCEED, Actor.CLAIMANT,
             ALWAYS, "none; after a part admission the claim continues for the balance",
             IN_CASE_MANAGEMENT, "CPR 14.4(2), 26.4"),
        rule(Set.of(AWAITING_CLAIMANT), LineAction.ACCEPT, Actor.CLAIMANT,
             LineContext::admitted, "the defendant admitted all or part of the claim",
             SETTLING, "CPR 14.2(4), 14.6"),
        ends(Set.of(AWAITING_CLAIMANT), LineAction.DO_NOT_PROCEED, Actor.CLAIMANT,
             ALWAYS, "none",
             LineOutcome.NOT_PROCEEDED, "CPR 15.10; FullDefenceTransitionBuilder (fullDefenceNotProceed)"),
        new LineTransition(
            Set.of(AWAITING_CLAIMANT, SETTLING), LineAction.REQUEST_JUDGMENT_ON_ADMISSION, Actor.CLAIMANT,
            LineContext::admitted, "the defendant admitted all or part of the claim",
            c -> c.specified() ? ENDED : IN_CASE_MANAGEMENT,
            c -> c.specified() ? LineOutcome.JUDGMENT_ON_ADMISSION : null,
            "CPR 14.2(4)-(9)"),

        ends(Set.of(SETTLING), LineAction.RECORD_PAID, Actor.CLAIMANT,
             ALWAYS, "none",
             LineOutcome.SETTLED, "CPR 14.2(6); settlement agreement events"),

        ends(OPEN, LineAction.SETTLE, Actor.CLAIMANT,
             ALWAYS, "none",
             LineOutcome.SETTLED, "SETTLE_CLAIM events; not in the current flow engine"),
        ends(OPEN, LineAction.DISCONTINUE, Actor.CLAIMANT,
             c -> c.claimantsOnClaim() <= 1 || c.otherClaimantsConsent(),
             "the only claimant, or the other claimants consent, or the court gives permission",
             LineOutcome.DISCONTINUED, "CPR 38.2(1), 38.2(2)(c)"),
        new LineTransition(
            Set.of(IN_CASE_MANAGEMENT), LineAction.CONCLUDE, Actor.COURT,
            c -> c.outcomeOnConclusion() != null, "the court has decided the line, or struck it out",
            c -> ENDED, LineContext::outcomeOnConclusion,
            "CPR 26.4(9), Part 40")
    );

    private LineStateMachine() {
    }

    /** The transition an action would follow from where the line is now, if any rule allows it. */
    public static Optional<LineTransition> find(LineContext context, LineAction action) {
        if (blockedByHold(context, action)) {
            return Optional.empty();
        }
        return TRANSITIONS.stream().filter(t -> t.appliesTo(context, action)).findFirst();
    }

    /** Every action open on the line now, with who may take it. */
    public static List<LineTransition> available(LineContext context) {
        return TRANSITIONS.stream()
            .filter(t -> !blockedByHold(context, t.action()))
            .filter(t -> t.appliesTo(context, t.action()))
            .toList();
    }

    /**
     * A hold pauses a line without changing its step. Ending the line by agreement is still possible, and so is
     * whatever the court does. A line does not move before its claim is issued or after the claim has closed.
     */
    private static boolean blockedByHold(LineContext context, LineAction action) {
        boolean endsByAgreementOrCourt = action == LineAction.SETTLE || action == LineAction.DISCONTINUE
            || action == LineAction.CONCLUDE || action == LineAction.SET_ASIDE_JUDGMENT;
        if (endsByAgreementOrCourt) {
            return context.hold() == Hold.OFFLINE;
        }
        return context.held() || context.claimState() == ClaimState.PENDING_ISSUE
            || context.claimState() == ClaimState.CLOSED;
    }

    private static LineTransition rule(Set<LineState> from, LineAction action, Actor actor,
                                       Predicate<LineContext> guard, String guardInWords,
                                       LineState target, String source) {
        return new LineTransition(from, action, actor, guard, guardInWords, c -> target, NO_OUTCOME, source);
    }

    private static LineTransition ends(Set<LineState> from, LineAction action, Actor actor,
                                       Predicate<LineContext> guard, String guardInWords,
                                       LineOutcome outcome, String source) {
        return new LineTransition(from, action, actor, guard, guardInWords, c -> ENDED, c -> outcome, source);
    }
}
