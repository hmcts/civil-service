package uk.gov.hmcts.reform.civil.multiparty.state;

import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState;

import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

public record ClaimTransition(
    Set<ClaimState> from,
    ClaimAction action,
    Actor actor,
    Predicate<ClaimContext> guard,
    String guardInWords,
    Function<ClaimContext, ClaimState> target,
    String source
) {

    public boolean appliesTo(ClaimContext context, ClaimAction requested) {
        return action == requested && from.contains(context.state()) && guard.test(context);
    }
}
