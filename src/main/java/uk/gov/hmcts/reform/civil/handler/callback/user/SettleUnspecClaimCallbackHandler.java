package uk.gov.hmcts.reform.civil.handler.callback.user;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.ImmutableMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.CallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.SubmittedCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.Callback;
import uk.gov.hmcts.reform.civil.callback.CallbackHandler;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.civil.service.UserService;

import java.util.List;
import java.util.Map;

import static uk.gov.hmcts.reform.civil.callback.CallbackParams.Params.BEARER_TOKEN;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_START;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.SUBMITTED;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.UNSPEC_CLAIM_SETTLED_NOTIFICATION;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.SETTLE_CLAIM_UNSPEC;
import static uk.gov.hmcts.reform.civil.enums.CaseState.CASE_SETTLED;
import static uk.gov.hmcts.reform.civil.enums.CaseState.CASE_STAYED;

@Slf4j
@Service
@RequiredArgsConstructor
public class SettleUnspecClaimCallbackHandler extends CallbackHandler {

    private static final List<CaseEvent> EVENTS = List.of(SETTLE_CLAIM_UNSPEC);
    private static final List<String> CASEWORKER_ROLES = List.of("caseworker-civil-admin", "caseworker-civil-staff");
    static final String EVENT_NOT_ALLOWED = "Event Not Allowed";
    public static final String CONFIRMATION_HEADER = "### This claim has been marked as settled";

    private final ObjectMapper objectMapper;
    private final UserService userService;
    private final FeatureToggleService featureToggleService;

    @Override
    protected Map<String, Callback> callbacks() {
        return new ImmutableMap.Builder<String, Callback>()
            .put(callbackKey(ABOUT_TO_START), this::validateFeatureEnabled)
            .put(callbackKey(ABOUT_TO_SUBMIT), this::submitChanges)
            .put(callbackKey(SUBMITTED), this::buildConfirmation)
            .build();
    }

    @Override
    public List<CaseEvent> handledEvents() {
        return EVENTS;
    }

    private CallbackResponse validateFeatureEnabled(CallbackParams callbackParams) {
        if (!featureToggleService.isEarlyClaimTerminationEnabled()) {
            return AboutToStartOrSubmitCallbackResponse.builder()
                .errors(List.of(EVENT_NOT_ALLOWED))
                .build();
        }
        return emptyCallbackResponse(callbackParams);
    }

    private CallbackResponse submitChanges(CallbackParams callbackParams) {
        CaseData caseData = callbackParams.getCaseData();
        if (!featureToggleService.isEarlyClaimTerminationEnabled()) {
            return AboutToStartOrSubmitCallbackResponse.builder()
                .errors(List.of(EVENT_NOT_ALLOWED))
                .build();
        }

        AboutToStartOrSubmitCallbackResponse.AboutToStartOrSubmitCallbackResponseBuilder responseBuilder =
            AboutToStartOrSubmitCallbackResponse.builder();

        if (isCaseworker(callbackParams)) {
            log.info("Unspec claim settled by caseworker for caseId {}, no notifications triggered",
                     caseData.getCcdCaseReference());
            responseBuilder.state(CASE_SETTLED.name());
        } else {
            // Intended: when the claimant's LR settles, the case is stayed (not moved to CASE_SETTLED) and
            // preStayState is kept, so a caseworker can lift the stay and the claim goes back to where it was.
            // The settled notifications (Defendant LiP letter / Defendant LR email) run from this process.
            caseData.setPreStayState(caseData.getCcdState().toString());
            caseData.setBusinessProcess(BusinessProcess.ready(UNSPEC_CLAIM_SETTLED_NOTIFICATION));
            log.info("Unspec claim settled by claimant for caseId {}, preStayState {}, starting {}",
                     caseData.getCcdCaseReference(), caseData.getPreStayState(), UNSPEC_CLAIM_SETTLED_NOTIFICATION);
            responseBuilder.state(CASE_STAYED.name());
        }

        return responseBuilder.data(caseData.toMap(objectMapper)).build();
    }

    private SubmittedCallbackResponse buildConfirmation(CallbackParams callbackParams) {
        return SubmittedCallbackResponse.builder()
            .confirmationHeader(CONFIRMATION_HEADER)
            .confirmationBody("<br />")
            .build();
    }

    private boolean isCaseworker(CallbackParams callbackParams) {
        String authToken = callbackParams.getParams().get(BEARER_TOKEN).toString();
        return userService.getUserInfo(authToken).getRoles().stream().anyMatch(CASEWORKER_ROLES::contains);
    }
}
