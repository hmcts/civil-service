package uk.gov.hmcts.reform.civil.handler.callback.camunda.caseevents;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.CallbackResponse;
import uk.gov.hmcts.reform.civil.callback.Callback;
import uk.gov.hmcts.reform.civil.callback.CallbackHandler;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.enums.PaymentStatus;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.PaymentDetails;

import java.util.List;
import java.util.Map;

import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.SUBMITTED;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.CREATE_CLAIM_SPEC_AFTER_PAYMENT;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.TRIGGER_BULK_CLAIM_SPEC_AFTER_PAYMENT;

@Slf4j
@Service
@RequiredArgsConstructor
public class TriggerBulkClaimSpecAfterPaymentCallbackHandler extends CallbackHandler {

    private static final List<CaseEvent> EVENTS = List.of(TRIGGER_BULK_CLAIM_SPEC_AFTER_PAYMENT);

    private final ObjectMapper objectMapper;

    @Override
    protected Map<String, Callback> callbacks() {
        return Map.of(
            callbackKey(ABOUT_TO_SUBMIT), this::prepareCreateClaimSpecAfterPayment,
            callbackKey(SUBMITTED), this::emptySubmittedCallbackResponse
        );
    }

    @Override
    public List<CaseEvent> handledEvents() {
        return EVENTS;
    }

    private CallbackResponse prepareCreateClaimSpecAfterPayment(CallbackParams callbackParams) {
        CaseData caseData = callbackParams.getCaseData();
        if (!shouldTriggerAfterPayment(caseData)) {
            log.info(
                "Skipping CREATE_CLAIM_SPEC_AFTER_PAYMENT for case {} (sdtRequestId={}, paymentStatus={})",
                caseData.getCcdCaseReference(),
                caseData.getSdtRequestIdFromSdt(),
                paymentStatus(caseData)
            );
            return emptyCallbackResponse(callbackParams);
        }

        log.info(
            "Starting CREATE_CLAIM_SPEC_AFTER_PAYMENT business process for bulk/SDT case {}",
            caseData.getCcdCaseReference()
        );
        caseData.setBusinessProcess(BusinessProcess.ready(CREATE_CLAIM_SPEC_AFTER_PAYMENT));
        return AboutToStartOrSubmitCallbackResponse.builder()
            .data(caseData.toMap(objectMapper))
            .build();
    }

    private boolean shouldTriggerAfterPayment(CaseData caseData) {
        if (StringUtils.isBlank(caseData.getSdtRequestIdFromSdt())) {
            return false;
        }
        PaymentDetails claimIssuePayment = caseData.getClaimIssuedPaymentDetails();
        return claimIssuePayment != null && claimIssuePayment.getStatus() == PaymentStatus.SUCCESS;
    }

    private String paymentStatus(CaseData caseData) {
        PaymentDetails claimIssuePayment = caseData.getClaimIssuedPaymentDetails();
        return claimIssuePayment == null || claimIssuePayment.getStatus() == null
            ? "null"
            : claimIssuePayment.getStatus().name();
    }
}
