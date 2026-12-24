package uk.gov.hmcts.reform.civil.handler;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.config.PaymentsConfiguration;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.hmc.model.messaging.HmcMessage;
import uk.gov.hmcts.reform.hmc.model.messaging.HmcStatus;

import java.util.List;

import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.GENERALAPPLICATION_CASE_TYPE;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.REVIEW_HEARING_EXCEPTION;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.UPDATE_NEXT_HEARING_DETAILS;
import static uk.gov.hmcts.reform.hmc.model.messaging.HmcStatus.ADJOURNED;
import static uk.gov.hmcts.reform.hmc.model.messaging.HmcStatus.AWAITING_ACTUALS;
import static uk.gov.hmcts.reform.hmc.model.messaging.HmcStatus.CANCELLED;
import static uk.gov.hmcts.reform.hmc.model.messaging.HmcStatus.COMPLETED;
import static uk.gov.hmcts.reform.hmc.model.messaging.HmcStatus.EXCEPTION;
import static uk.gov.hmcts.reform.hmc.model.messaging.HmcStatus.LISTED;

@Service
@Slf4j
@RequiredArgsConstructor
public class HmcMessageHandler {

    private static final List<HmcStatus> NEXT_HEARING_DETAILS_UPDATE_STATUSES =
        List.of(LISTED, AWAITING_ACTUALS, COMPLETED, CANCELLED, ADJOURNED);

    private final CoreCaseDataService coreCaseDataService;
    private final PaymentsConfiguration paymentsConfiguration;

    public void handleMessage(HmcMessage hmcMessage) {
        if (!isMessageRelevantForService(hmcMessage)) {
            log.info("HMC message not relevant for service - Service code: {}", hmcMessage.getHmctsServiceCode());
            return;
        }

        HmcStatus status = hmcMessage.getHearingUpdate().getHmcStatus();
        boolean updatesNextHearing = NEXT_HEARING_DETAILS_UPDATE_STATUSES.contains(status);

        if (!updatesNextHearing && !EXCEPTION.equals(status)) {
            log.info("HMC message status {} is not supported by handler.", status);
            return;
        }

        // Resolve the case type only once there is something to raise: a general application
        // shares its parent claim's service code, so these messages are indistinguishable from
        // main case ones until the case is read. See DTSCCI-7333.
        if (isGeneralApplicationCase(hmcMessage.getCaseId())) {
            handleGeneralApplicationMessage(hmcMessage);
            return;
        }

        if (updatesNextHearing) {
            triggerCaseEvent(UPDATE_NEXT_HEARING_DETAILS, hmcMessage.getCaseId(), hmcMessage.getHearingId());
        } else {
            triggerCaseEvent(REVIEW_HEARING_EXCEPTION, hmcMessage.getCaseId(), hmcMessage.getHearingId());
        }
    }

    /**
     * Handle an HMC message for a general application.
     *
     * <p>A GA shares its parent claim's HMCTS service code, so these messages arrive here
     * indistinguishable from main case ones. They cannot be handled the main case way: the
     * GENERALAPPLICATION case type has no <code>nextHearingDetails</code> field and neither the
     * <code>UPDATE_NEXT_HEARING_DETAILS</code> nor the <code>REVIEW_HEARING_EXCEPTION</code> event,
     * so routing those to it fails.</p>
     *
     * <p>Nothing is triggered yet. What a GA should do on each status is still to be agreed, and
     * doing nothing deliberately is safer than raising an event that does not exist. The message
     * is logged so the traffic is visible. See DTSCCI-7333.</p>
     */
    private void handleGeneralApplicationMessage(HmcMessage hmcMessage) {
        log.info("HMC message for general application case {} hearing {} with status {}. "
                     + "No action is defined for general applications yet, see DTSCCI-7333.",
                 hmcMessage.getCaseId(),
                 hmcMessage.getHearingId(),
                 hmcMessage.getHearingUpdate().getHmcStatus());
    }

    private void triggerCaseEvent(CaseEvent event, Long caseId, String hearingId) {
        // trigger event for WA
        try {
            log.info("Triggering {} event for Case ID {} and Hearing ID {}.", event.name(), caseId, hearingId);
            coreCaseDataService.triggerEvent(caseId, event);
        } catch (Exception e) {
            log.error("Error triggering {} event: {}", event, e.getMessage());
            throw e;
        }
    }

    /**
     * A general application shares its parent claim's HMCTS service code, so an inbound HMC
     * message cannot be told apart from a main case one by anything on the message itself.
     * The case type is resolved by looking the case up. See DTSCCI-7333.
     *
     * <p>A failure here is deliberately not fatal: the message is still handled as a main case
     * one, which is the behaviour before this check existed.</p>
     */
    private boolean isGeneralApplicationCase(Long caseId) {
        try {
            CaseDetails caseDetails = coreCaseDataService.getCase(caseId);
            return caseDetails != null && GENERALAPPLICATION_CASE_TYPE.equals(caseDetails.getCaseTypeId());
        } catch (Exception e) {
            log.error("Could not resolve the case type for Case ID {}, treating it as a main case: {}",
                      caseId, e.getMessage());
            return false;
        }
    }

    private boolean isMessageRelevantForService(HmcMessage hmcMessage) {
        return paymentsConfiguration.getSpecSiteId().equals(hmcMessage.getHmctsServiceCode())
            || paymentsConfiguration.getSiteId().equals(hmcMessage.getHmctsServiceCode());
    }
}
