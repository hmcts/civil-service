package uk.gov.hmcts.reform.civil.multiparty.external;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.ccd.sdk.api.CCDConfig;
import uk.gov.hmcts.ccd.sdk.api.DecentralisedConfigBuilder;
import uk.gov.hmcts.ccd.sdk.api.external.ExternalEventId;
import uk.gov.hmcts.ccd.sdk.api.external.ExternalStartRequest;
import uk.gov.hmcts.ccd.sdk.api.external.ExternalStartResponse;
import uk.gov.hmcts.ccd.sdk.api.external.ExternalSubmitRequest;
import uk.gov.hmcts.ccd.sdk.api.external.ExternalSubmitResponse;
import uk.gov.hmcts.reform.civil.config.CivilJsonCcdConfig.PlaceholderRole;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.multiparty.access.AccessDeniedOnCaseException;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUserResolver;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineOutcome;
import uk.gov.hmcts.reform.civil.multiparty.entity.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.service.ActionNotAllowedException;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger.LineRequest;
import uk.gov.hmcts.reform.civil.multiparty.service.MultipartyCaseService;
import uk.gov.hmcts.reform.civil.multiparty.state.LineAction;
import uk.gov.hmcts.reform.civil.multiparty.view.MultipartyView;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.CASE_TYPE;

/**
 * The event a service-owned screen uses to act on one claim line. Manage Cases lists it like any other event and
 * sends the user to the screen; the screen starts it to get the case as that user may see it, and submits one action.
 * The action is saved inside the CCD event, so it holds the case lock and has an entry in the case history.
 *
 * <p>The event's row, its payload field and who may use it are in the JSON definition, as for every CIVIL event. This
 * gives the runtime its handlers.
 */
@Component
@Profile("!contract-test")
@ConditionalOnProperty(name = {"civil.decentralised.enabled", "multiparty.enabled"}, havingValue = "true")
@RequiredArgsConstructor
public class ActOnClaim implements CCDConfig<Map<String, Object>, CaseState, PlaceholderRole> {

    public static final ExternalEventId<MultipartyView, Request> ACT_ON_CLAIM =
        ExternalEventId.of("ext:actOnClaim", MultipartyView.class, Request.class);

    /** One action on one line, as the screen submits it. */
    public record Request(
        UUID lineId,
        LineAction action,
        Set<UUID> claimantPartyIds,
        ResponseType responseType,
        BigDecimal amountAdmitted,
        Integer extensionDays,
        Boolean otherClaimantsConsent,
        LineOutcome outcome
    ) {
    }

    private final MultipartyCaseService service;
    private final CaseUserResolver users;

    @Override
    public Set<String> caseTypeIds() {
        return Set.of(CASE_TYPE);
    }

    @Override
    public void configureDecentralised(DecentralisedConfigBuilder<Map<String, Object>, CaseState, PlaceholderRole> builder) {
        builder.externalEvent(ACT_ON_CLAIM, this::submit)
            .forAllStates()
            .name("Act on your claims")
            .onStart(this::start);
    }

    private ExternalStartResponse<MultipartyView> start(ExternalStartRequest start) {
        try {
            return ExternalStartResponse.started(service.view(
                start.caseReference(), users.resolve(start.user().bearerToken()), LocalDateTime.now()));
        } catch (AccessDeniedOnCaseException e) {
            return ExternalStartResponse.rejected("You have no claims to act on in this case");
        }
    }

    private ExternalSubmitResponse<CaseState> submit(ExternalSubmitRequest<Request> submit) {
        Request body = submit.payload();
        if (body.lineId() == null || body.action() == null) {
            return ExternalSubmitResponse.rejected("Say which line to act on and what to do");
        }
        LineRequest request = new LineRequest(
            body.action(),
            body.claimantPartyIds() == null ? Set.of() : body.claimantPartyIds(),
            body.responseType(), body.amountAdmitted(),
            body.extensionDays() == null ? 0 : body.extensionDays(),
            Boolean.TRUE.equals(body.otherClaimantsConsent()), body.outcome(), LocalDateTime.now());
        MultipartyView after;
        try {
            after = service.act(submit.caseReference(), body.lineId(), request,
                                users.resolve(submit.user().bearerToken()));
        } catch (AccessDeniedOnCaseException e) {
            return ExternalSubmitResponse.rejected("You cannot take this step on this line");
        } catch (ActionNotAllowedException e) {
            return ExternalSubmitResponse.rejected(e.getMessage());
        } catch (ObjectOptimisticLockingFailureException e) {
            return ExternalSubmitResponse.rejected("This line was changed by someone else. Reload and try again.");
        }
        ExternalSubmitResponse.Accepted<CaseState> accepted = ExternalSubmitResponse.accepted(
            body.action().name(), "Line " + body.lineId());
        // The one state Manage Cases shows follows the lines.
        return state(after.caseState()).map(accepted::movingTo).orElse(accepted);
    }

    private static Optional<CaseState> state(String name) {
        return Arrays.stream(CaseState.values()).filter(s -> s.name().equals(name)).findFirst();
    }
}
