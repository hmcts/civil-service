package uk.gov.hmcts.reform.civil.multiparty.journey;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.ccd.sdk.api.CCDConfig;
import uk.gov.hmcts.ccd.sdk.api.DecentralisedConfigBuilder;
import uk.gov.hmcts.ccd.sdk.api.external.ExternalEventId;
import uk.gov.hmcts.ccd.sdk.api.external.ExternalRejection;
import uk.gov.hmcts.ccd.sdk.api.external.ExternalSubmitRequest;
import uk.gov.hmcts.ccd.sdk.api.external.ExternalSubmitResponse;
import uk.gov.hmcts.reform.civil.config.CivilJsonCcdConfig.PlaceholderRole;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.multiparty.access.AccessRefused;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUserResolver;
import uk.gov.hmcts.reform.civil.multiparty.state.TransitionRefused;

import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.CASE_TYPE;

/**
 * Registers the multiparty actions as external events. ExUI sends an {@code ext:} event to the service's own screens
 * ({@code DECENTRALISED_CASE_TYPE_CONFIG.webUrl}); the screen submits the payload through data-store, which calls
 * {@code /ccd-persistence} here; the handler checks the policy and the state machines, writes the tables and moves
 * the CCD state to the derived one. The blob is not touched: the case view projects the tables.
 *
 * <p>The events still need {@code CaseEvent} and {@code AuthorisationCaseEvent} rows in the JSON definition, granted to
 * the generic solicitor and citizen roles only (no per-slot case role).
 *
 * <p>Off unless {@code civil.multiparty-poc.external-events=true}: the events have no JSON definition rows yet, and
 * registering them changes the resolved CIVIL definition (see the PoC README).
 */
@Component
@ConditionalOnProperty(name = {"civil.decentralised.enabled", "civil.multiparty-poc.external-events"},
    havingValue = "true")
@RequiredArgsConstructor
public class MultipartyEvents implements CCDConfig<Map<String, Object>, CaseState, PlaceholderRole> {

    public static final ExternalEventId<Void, MultipartyActions.RespondRequest> RESPOND =
        ExternalEventId.of("ext:mpRespond", MultipartyActions.RespondRequest.class);
    public static final ExternalEventId<Void, MultipartyActions.DecideRequest> DECIDE =
        ExternalEventId.of("ext:mpDecide", MultipartyActions.DecideRequest.class);

    private final MultipartyActions actions;
    private final CaseUserResolver users;

    @Override
    public Set<String> caseTypeIds() {
        return Set.of(CASE_TYPE);
    }

    @Override
    public void configureDecentralised(DecentralisedConfigBuilder<Map<String, Object>, CaseState,
        PlaceholderRole> builder) {
        builder.externalEvent(RESPOND, request -> submit(request,
                (user, state) -> actions.respond(user, request.caseReference(), state, request.payload())))
            .forAllStates()
            .name("Respond for parties")
            .description("Defendants' responses, given for one or more parties at once");
        builder.externalEvent(DECIDE, request -> submit(request,
                (user, state) -> actions.decide(user, request.caseReference(), state, request.payload())))
            .forAllStates()
            .name("Decide on responses")
            .description("The claimants' decisions on defendants' responses");
    }

    private <I> ExternalSubmitResponse<CaseState> submit(
        ExternalSubmitRequest<I> request, BiFunction<CaseUser, CaseState, MultipartyActions.Outcome> action) {
        CaseUser user = users.fromToken(request.user().bearerToken());
        CaseState current = request.state() instanceof CaseState state ? state : null;
        try {
            MultipartyActions.Outcome outcome = action.apply(user, current);
            return ExternalSubmitResponse.<CaseState>accepted(outcome.summary(), outcome.summary())
                .movingTo(outcome.caseState());
        } catch (AccessRefused | TransitionRefused refused) {
            throw ExternalRejection.because(refused.getMessage());
        }
    }
}
