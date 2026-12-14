package uk.gov.hmcts.reform.civil.multiparty.state;

import uk.gov.hmcts.reform.civil.multiparty.model.BreathingSpace;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimKind;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimantDecision;
import uk.gov.hmcts.reform.civil.multiparty.model.Outcome;
import uk.gov.hmcts.reform.civil.multiparty.model.ResponseType;

import java.util.EnumSet;
import java.util.Set;

import static uk.gov.hmcts.reform.civil.multiparty.state.PositionState.AWAITING_CLAIMANT_DECISION;
import static uk.gov.hmcts.reform.civil.multiparty.state.PositionState.AWAITING_PARTICULARS;
import static uk.gov.hmcts.reform.civil.multiparty.state.PositionState.AWAITING_RESPONSE;
import static uk.gov.hmcts.reform.civil.multiparty.state.PositionState.ENDED;
import static uk.gov.hmcts.reform.civil.multiparty.state.PositionState.NOT_SERVED;
import static uk.gov.hmcts.reform.civil.multiparty.state.PositionState.PROCEEDING;

/**
 * A defendant's position on one claim.
 *
 * <p>Guards that check an action's input (the response given, the decision made, the outcome) pass when the input is
 * absent: that is the question "is this action available at all?", asked by screens. {@link ClaimEngine} always
 * supplies the input when it acts. Each defendant runs their own copy, so two defendants on the same claim can be
 * at different steps; that is all divergence is.
 */
public final class DefendantMachine {

    /** What can happen to a defendant's position. */
    public enum Trigger {
        SERVE_CLAIM_FORM,
        SERVE_PARTICULARS,
        ACKNOWLEDGE,
        AGREE_EXTENSION,
        RESPOND,
        REQUEST_DEFAULT_JUDGMENT,
        DECIDE,
        END
    }

    public static final Set<PositionState> STATES = EnumSet.of(
        NOT_SERVED, AWAITING_PARTICULARS, AWAITING_RESPONSE, AWAITING_CLAIMANT_DECISION, PROCEEDING, ENDED);

    private static final Set<PositionState> NOT_ENDED = EnumSet.of(
        NOT_SERVED, AWAITING_PARTICULARS, AWAITING_RESPONSE, AWAITING_CLAIMANT_DECISION, PROCEEDING);

    public static final Machine<PositionState, Trigger, PositionContext> MACHINE =
        Machine.<PositionState, Trigger, PositionContext>builder("Defendant position", STATES)
            .on(Trigger.SERVE_CLAIM_FORM, NOT_SERVED, AWAITING_PARTICULARS,
                c -> !c.specified() && !c.particularsServed() && !c.deadlinePassed(),
                "unspecified, particulars to follow, in time", "CPR 7.4(1)(b), 7.5(1)")
            .on(Trigger.SERVE_CLAIM_FORM, NOT_SERVED, AWAITING_RESPONSE,
                c -> (c.specified() || c.particularsServed()) && !c.deadlinePassed(),
                "particulars in or with the claim form, in time", "CPR 7.4(1)(a), 7.5(1)")
            .on(Trigger.SERVE_PARTICULARS, AWAITING_PARTICULARS, AWAITING_RESPONSE,
                c -> !c.deadlinePassed(), "in time", "CPR 7.4(1)(b), 7.4(2)")
            .on(Trigger.ACKNOWLEDGE, AWAITING_RESPONSE, AWAITING_RESPONSE,
                c -> c.position().getAcknowledged() == null && !c.deadlinePassed()
                    && c.claim().getKind() != ClaimKind.COUNTERCLAIM,
                "first time, in time, not on a counterclaim", "CPR 10.3(1), 15.4(1)(b), 20.4(3)")
            .on(Trigger.AGREE_EXTENSION, AWAITING_RESPONSE, AWAITING_RESPONSE,
                c -> c.position().getExtensionAgreed() == null && !c.deadlinePassed(),
                "first time, in time", "CPR 15.5(1)")
            .on(Trigger.RESPOND, AWAITING_RESPONSE, AWAITING_CLAIMANT_DECISION,
                c -> c.response() == null || c.response() != ResponseType.STATES_PAID || c.specified(),
                "a response allowed for the category", "CPR 9.2, 12.3(1), 14.2, 15.10(1)")
            .on(Trigger.REQUEST_DEFAULT_JUDGMENT, AWAITING_RESPONSE, ENDED,
                c -> canHaveDefaultJudgment(c) && c.specified(),
                "specified, time expired, no breathing space", "CPR 10.2, 12.3, 12.5(1), 12.9(1)")
            .on(Trigger.REQUEST_DEFAULT_JUDGMENT, AWAITING_RESPONSE, PROCEEDING,
                c -> canHaveDefaultJudgment(c) && !c.specified(),
                "unspecified, time expired, no breathing space", "CPR 10.2, 12.3, 12.5(3), 12.9(1)")
            .on(Trigger.DECIDE, AWAITING_CLAIMANT_DECISION, PROCEEDING, DefendantMachine::decisionGoesOn,
                "dispute remains, or liability admitted on an unspecified claim", "CPR 14.2(7), 14.4(2), 15.10(5)")
            .on(Trigger.DECIDE, AWAITING_CLAIMANT_DECISION, ENDED, DefendantMachine::decisionEnds,
                "not proceeding, or admission accepted with no breathing space", "CPR 14.2(4)-(6), 15.10")
            .on(Trigger.END, NOT_ENDED, ENDED, DefendantMachine::endAllowed,
                "an outcome allowed from this step", "CPR 7.5, 26.5, 38.2(1)")
            .build();

    private DefendantMachine() {
    }

    private static boolean canHaveDefaultJudgment(PositionContext c) {
        return c.deadlinePassed()
            && !inBreathingSpace(c)
            // Part 12 applies to a counterclaim but not to other additional claims (CPR 20.3(3), 20.11)
            && c.claim().getKind() != ClaimKind.ADDITIONAL_CLAIM;
    }

    private static boolean decisionGoesOn(PositionContext c) {
        ResponseType response = c.position().getResponseType();
        ClaimantDecision decision = c.decision();
        if (decision == null) {
            return true; // asked whether a decision is available at all
        }
        if (response == null) {
            return false;
        }
        return switch (decision) {
            case PROCEED -> response.disputes();
            case REJECT_ADMISSION -> response == ResponseType.PART_ADMISSION;
            case ACCEPT_ADMISSION -> response == ResponseType.FULL_ADMISSION && !c.specified();
            case NOT_PROCEED -> false;
        };
    }

    private static boolean decisionEnds(PositionContext c) {
        ResponseType response = c.position().getResponseType();
        ClaimantDecision decision = c.decision();
        if (decision == null) {
            return true;
        }
        if (response == null) {
            return false;
        }
        return switch (decision) {
            case NOT_PROCEED -> true;
            case ACCEPT_ADMISSION -> !inBreathingSpace(c)
                && (response == ResponseType.PART_ADMISSION
                || response == ResponseType.FULL_ADMISSION && c.specified());
            case PROCEED, REJECT_ADMISSION -> false;
        };
    }

    private static boolean endAllowed(PositionContext c) {
        Outcome outcome = c.outcome();
        if (outcome == null) {
            return true; // asked whether the position can end at all
        }
        PositionState state = c.position().getState();
        return switch (outcome) {
            case SETTLED, DISCONTINUED, DISMISSED -> true;
            case CLAIM_FORM_EXPIRED -> (state == NOT_SERVED || state == AWAITING_PARTICULARS) && c.deadlinePassed();
            case JUDGMENT -> state == PROCEEDING;
            // these have their own triggers, which carry their guards
            case DEFAULT_JUDGMENT, JUDGMENT_BY_ADMISSION, NOT_PURSUED -> false;
        };
    }

    static boolean inBreathingSpace(PositionContext c) {
        return c.participation().party(c.position().getPartyId()).getBreathingSpace()
            == BreathingSpace.IN_BREATHING_SPACE;
    }
}
