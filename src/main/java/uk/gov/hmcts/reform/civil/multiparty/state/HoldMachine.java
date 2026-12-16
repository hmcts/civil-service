package uk.gov.hmcts.reform.civil.multiparty.state;

import uk.gov.hmcts.reform.civil.multiparty.entity.Hold;

import java.util.List;
import java.util.Optional;

import static uk.gov.hmcts.reform.civil.multiparty.entity.Hold.BREATHING_SPACE;
import static uk.gov.hmcts.reform.civil.multiparty.entity.Hold.NONE;
import static uk.gov.hmcts.reform.civil.multiparty.entity.Hold.OFFLINE;
import static uk.gov.hmcts.reform.civil.multiparty.entity.Hold.STAYED;

/**
 * Holds cut across the journey: a claim or a line can be stayed, in breathing space or taken offline at almost any
 * step. Modelling them once here, beside the step, avoids a held copy of every step. A hold on a claim covers all its
 * lines; a hold on a line covers that line only.
 */
public final class HoldMachine {

    public enum HoldAction {
        STAY, LIFT_STAY, ENTER_BREATHING_SPACE, LIFT_BREATHING_SPACE, TAKE_OFFLINE
    }

    public record HoldTransition(Hold from, HoldAction action, Hold to, Actor actor, String source) {
    }

    public static final List<HoldTransition> TRANSITIONS = List.of(
        new HoldTransition(NONE, HoldAction.STAY, STAYED, Actor.COURT, "CPR 3.1(2)(f), 15.10(3), 15.11, 26.5"),
        new HoldTransition(STAYED, HoldAction.LIFT_STAY, NONE, Actor.COURT, "CPR 15.11(2), 26.5(6)"),
        new HoldTransition(NONE, HoldAction.ENTER_BREATHING_SPACE, BREATHING_SPACE, Actor.CLAIMANT,
                           "ENTER_BREATHING_SPACE_SPEC; Debt Respite Scheme"),
        new HoldTransition(BREATHING_SPACE, HoldAction.LIFT_BREATHING_SPACE, NONE, Actor.CLAIMANT,
                           "LIFT_BREATHING_SPACE_SPEC"),
        new HoldTransition(NONE, HoldAction.TAKE_OFFLINE, OFFLINE, Actor.COURT, "CASE_PROCEEDS_IN_CASEMAN"),
        new HoldTransition(STAYED, HoldAction.TAKE_OFFLINE, OFFLINE, Actor.COURT, "CASE_PROCEEDS_IN_CASEMAN"),
        new HoldTransition(BREATHING_SPACE, HoldAction.TAKE_OFFLINE, OFFLINE, Actor.COURT,
                           "CASE_PROCEEDS_IN_CASEMAN")
    );

    private HoldMachine() {
    }

    public static Optional<Hold> apply(Hold current, HoldAction action) {
        Hold from = current == null ? NONE : current;
        return TRANSITIONS.stream()
            .filter(t -> t.from() == from && t.action() == action)
            .map(HoldTransition::to)
            .findFirst();
    }
}
