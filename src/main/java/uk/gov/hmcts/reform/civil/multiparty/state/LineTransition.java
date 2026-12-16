package uk.gov.hmcts.reform.civil.multiparty.state;

import uk.gov.hmcts.reform.civil.multiparty.entity.LineOutcome;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineState;

import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * One rule: from these steps, this actor may take this action when the guard holds, and the line moves to the target.
 *
 * @param guardInWords the guard, for the rules table and the diagrams
 * @param source the rule in the Civil Procedure Rules, or the place in the current code, the transition rests on
 */
public record LineTransition(
    Set<LineState> from,
    LineAction action,
    Actor actor,
    Predicate<LineContext> guard,
    String guardInWords,
    Function<LineContext, LineState> target,
    Function<LineContext, LineOutcome> outcome,
    String source
) {

    public boolean appliesTo(LineContext context, LineAction requested) {
        return action == requested && from.contains(context.state()) && guard.test(context);
    }
}
