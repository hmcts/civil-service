package uk.gov.hmcts.reform.civil.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.civil.enums.FeeType;
import uk.gov.hmcts.reform.civil.enums.PaymentStatus;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.service.GaPaymentRequestUpdateCallbackService;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.CardPaymentStatusResponse;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.PaymentDetails;
import uk.gov.hmcts.reform.civil.model.ServiceRequestUpdateDto;
import uk.gov.hmcts.reform.payments.client.models.PaymentDto;

import java.util.Objects;
import java.util.Optional;

import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.GENERALAPPLICATION_CASE_TYPE;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentRequestUpdateCallbackService {

    private static final String PAID = "Paid";
    private final CaseDetailsConverter caseDetailsConverter;
    private final CoreCaseDataService coreCaseDataService;
    private final GaPaymentRequestUpdateCallbackService gaPaymentRequestUpdateCallbackService;
    private final ObjectMapper objectMapper;
    private final PaymentStatusRetryService retryService;

    public void processCallback(ServiceRequestUpdateDto dto, String feeTypeStr) {
        log.info("Processing callback for caseId {} with status {}",
                dto.getCcdCaseNumber(),
                dto.getServiceRequestStatus());

        if (!isPaid(dto)) {
            log.info("Service request status is not 'Paid'. No action required for case {}", dto.getCcdCaseNumber());
            return;
        }

        FeeType feeType = getFeeType(feeTypeStr);
        if (!isHandledFeeType(feeType) || feeType == null) {
            log.info("FeeType {} is not handled or invalid. No action required for case {}", feeType, dto.getCcdCaseNumber());
            return;
        }

        Long caseId = Long.valueOf(dto.getCcdCaseNumber());
        log.info("Fetching case details for caseId {}", caseId);
        log.debug("ServiceRequestUpdateDto: {}", dto);

        CaseDetails caseDetails = coreCaseDataService.getCase(caseId);

        if (Objects.equals(caseDetails.getCaseTypeId(), GENERALAPPLICATION_CASE_TYPE) && dto.getServiceRequestStatus().equalsIgnoreCase(PAID)) {
            log.info("Processing payment callback for General Application Case details for caseId {}", caseId);

            GeneralApplicationCaseData caseData = caseDetailsConverter.toGeneralApplicationCaseData(caseDetails);
            gaPaymentRequestUpdateCallbackService.processServiceRequest(dto, caseData, false);
        } else {
            log.info("Processing payment callback for Civil Case details for caseId {}", caseId);

            CaseData caseData = caseDetailsConverter.toCaseData(caseDetails);

            // Bulk/SDT: MAKE_BULK_CLAIM_PAYMENT already records SUCCESS; after-payment Camunda is started
            // by TRIGGER_BULK_CLAIM_SPEC_AFTER_PAYMENT. Skipping the Paid webhook avoids a duplicate start.
            if (isBulkClaimIssuePaymentAlreadyComplete(caseData, feeType)) {
                log.info(
                    "Skipping CLAIMISSUED payment webhook for SDT bulk case {} (sdtRequestId={}, payment already SUCCESS)",
                    caseId,
                    caseData.getSdtRequestIdFromSdt()
                );
                return;
            }

            if ((caseData.isLipvLipOneVOne() && isPaymentUpdateValid(
                feeType,
                caseData
            )) || !caseData.isLipvLipOneVOne()) {
                handlePaymentUpdate(dto, caseData, feeType);
            }
        }
    }

    private boolean isBulkClaimIssuePaymentAlreadyComplete(CaseData caseData, FeeType feeType) {
        if (feeType != FeeType.CLAIMISSUED || StringUtils.isBlank(caseData.getSdtRequestIdFromSdt())) {
            return false;
        }
        PaymentDetails claimIssuePayment = caseData.getClaimIssuedPaymentDetails();
        return claimIssuePayment != null && claimIssuePayment.getStatus() == PaymentStatus.SUCCESS;
    }

    private void handlePaymentUpdate(ServiceRequestUpdateDto dto, CaseData caseData, FeeType feeType) {
        CardPaymentStatusResponse paymentStatusResponse = buildPaymentStatusResponse(dto);
        String customerReference = getCustomerReference(dto, caseData, feeType);
        retryService.updatePaymentStatus(feeType, dto.getCcdCaseNumber(),
                                         retryService.updateCaseDataWithPaymentDetails(paymentStatusResponse, caseData, feeType, customerReference));
    }

    private boolean isPaid(ServiceRequestUpdateDto dto) {
        return PAID.equalsIgnoreCase(dto.getServiceRequestStatus());
    }

    private FeeType getFeeType(String feeTypeStr) {
        try {
            return FeeType.valueOf(feeTypeStr);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private boolean isHandledFeeType(FeeType feeType) {
        return feeType == FeeType.HEARING || feeType == FeeType.CLAIMISSUED;
    }

    private boolean isPaymentUpdateValid(FeeType feeType, CaseData caseData) {
        return (feeType == FeeType.HEARING && isHearingPaymentUnpaidOrFailed(caseData))
                || (feeType == FeeType.CLAIMISSUED && isClaimIssuePaymentUnpaidOrFailed(caseData));
    }

    private boolean isHearingPaymentUnpaidOrFailed(CaseData caseData) {
        PaymentDetails hearingPayment = caseData.getHearingFeePaymentDetails();
        return hearingPayment == null || hearingPayment.getStatus() == PaymentStatus.FAILED;
    }

    private boolean isClaimIssuePaymentUnpaidOrFailed(CaseData caseData) {
        PaymentDetails claimIssuePayment = caseData.getClaimIssuedPaymentDetails();
        return claimIssuePayment == null || claimIssuePayment.getStatus() == PaymentStatus.FAILED;
    }

    private CardPaymentStatusResponse buildPaymentStatusResponse(ServiceRequestUpdateDto dto) {
        return new CardPaymentStatusResponse()
                .setPaymentReference(dto.getPayment().getPaymentReference())
                .setStatus(PaymentStatus.SUCCESS.name());
    }

    private String getCustomerReference(ServiceRequestUpdateDto dto, CaseData caseData, FeeType feeType) {
        return Optional.ofNullable(dto.getPayment())
                .map(PaymentDto::getCustomerReference)
                .orElse(Optional.ofNullable(retryService.getPaymentDetails(feeType, caseData))
                        .map(PaymentDetails::getCustomerReference)
                        .orElse(null));
    }
}
