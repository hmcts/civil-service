package uk.gov.hmcts.reform.civil.handler.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.civil.config.PaymentsConfiguration;
import uk.gov.hmcts.reform.civil.config.SystemUpdateUserConfiguration;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.event.HearingNoticeSchedulerTaskEvent;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GAHearingNoticeApplication;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GAHearingNoticeDetail;
import uk.gov.hmcts.reform.civil.ga.service.hearings.GaHearingNoticeDetailMapper;
import uk.gov.hmcts.reform.civil.handler.tasks.variables.HearingNoticeMessageVars;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.reform.civil.service.camunda.CamundaRuntimeClient;
import uk.gov.hmcts.reform.civil.service.data.UserAuthContent;
import uk.gov.hmcts.reform.civil.utils.HmcDataUtils;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingGetResponse;
import uk.gov.hmcts.reform.hmc.model.hearing.ListAssistCaseStatus;
import uk.gov.hmcts.reform.hmc.model.unnotifiedhearings.PartiesNotified;
import uk.gov.hmcts.reform.hmc.model.unnotifiedhearings.PartiesNotifiedResponse;
import uk.gov.hmcts.reform.hmc.model.unnotifiedhearings.PartiesNotifiedResponses;
import uk.gov.hmcts.reform.hmc.model.unnotifiedhearings.PartiesNotifiedServiceData;
import uk.gov.hmcts.reform.hmc.service.HearingsService;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.GENERALAPPLICATION_CASE_TYPE;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.HEARING_SCHEDULED_GA;
import static uk.gov.hmcts.reform.civil.enums.CaseState.All_FINAL_ORDERS_ISSUED;
import static uk.gov.hmcts.reform.civil.enums.CaseState.CASE_DISCONTINUED;
import static uk.gov.hmcts.reform.civil.enums.CaseState.CASE_DISMISSED;
import static uk.gov.hmcts.reform.civil.enums.CaseState.CASE_SETTLED;
import static uk.gov.hmcts.reform.civil.enums.CaseState.CASE_STAYED;
import static uk.gov.hmcts.reform.civil.enums.CaseState.CLOSED;
import static uk.gov.hmcts.reform.civil.enums.CaseState.LISTING_FOR_A_HEARING;
import static uk.gov.hmcts.reform.civil.enums.CaseState.ORDER_MADE;
import static uk.gov.hmcts.reform.civil.enums.CaseState.PROCEEDS_IN_HERITAGE_SYSTEM;

@Slf4j
@Service
@RequiredArgsConstructor
public class HearingNoticeSchedulerEventHandler {

    private final UserService userService;
    private final SystemUpdateUserConfiguration userConfig;
    private final HearingsService hearingsService;
    private final CamundaRuntimeClient camundaRuntimeClient;
    private final ObjectMapper mapper;
    private final CoreCaseDataService coreCaseDataService;
    private final GaHearingNoticeDetailMapper gaHearingNoticeDetailMapper;
    private final CaseDetailsConverter caseDetailsConverter;
    private final PaymentsConfiguration paymentsConfiguration;
    /** The only states HEARING_SCHEDULED_GA accepts, per the GENERALAPPLICATION case definition. */
    static final List<String> GA_HEARING_NOTICE_STATES =
        List.of(LISTING_FOR_A_HEARING.name(), ORDER_MADE.name());

    static final CaseState[] DISALLOWED_CASE_STATES = {
        CASE_SETTLED,
        PROCEEDS_IN_HERITAGE_SYSTEM,
        CASE_STAYED,
        CASE_DISCONTINUED,
        CASE_DISMISSED,
        CLOSED,
        All_FINAL_ORDERS_ISSUED
    };

    @Async("asyncHandlerExecutor")
    @EventListener
    public void handle(HearingNoticeSchedulerTaskEvent event) {
        String hearingId = event.getHearingId();
        try {
            processHearing(hearingId);
        } catch (Exception e) {
            log.error("Processing hearingId [{}] failed due to error: {}", hearingId, e.getMessage(), e);
        }
    }

    /**
     * Run the notice path for a hearing response supplied by the caller rather than fetched from HMC.
     *
     * <p>Exists so the general application notice path can be exercised without List Assist listing a
     * hearing first, which is otherwise the only trigger. Reached only through the testing support
     * controller, which is disabled unless <code>hmc.support.enabled</code> is set. See DTSCCI-7333.</p>
     */
    public void processSuppliedHearing(String hearingId, HearingGetResponse hearing) {
        String caseReference = hearing.getCaseDetails().getCaseRef();
        log.info("Processing a supplied hearing response for case {} hearing {}, bypassing HMC.",
                 caseReference, hearingId);

        CaseDetails caseDetails = coreCaseDataService.getCase(Long.parseLong(caseReference));
        if (!GENERALAPPLICATION_CASE_TYPE.equals(caseDetails.getCaseTypeId())) {
            throw new IllegalArgumentException(
                "Case " + caseReference + " is " + caseDetails.getCaseTypeId()
                    + ", this path is only for a general application");
        }

        // The dedupe read and the acknowledgement both call HMC about this hearing id, which HMC
        // does not hold for a supplied response, so both are skipped. Deduping is meaningless for a
        // deliberate one-off run anyway.
        processGeneralApplicationHearing(
            hearingId, hearing, caseReference, caseDetails, new PartiesNotifiedServiceData(), false);
    }

    private void processHearing(String hearingId) {
        processHearing(hearingId, hearingsService.getHearingResponse(getSystemUpdateUser().getUserToken(), hearingId));
    }

    private void processHearing(String hearingId, HearingGetResponse hearing) {
        ListAssistCaseStatus hearingStatus = hearing.getHearingResponse().getLaCaseStatus();
        LocalDateTime hearingRxDateTime = hearing.getHearingResponse().getReceivedDateTime();

        int hearingVersion = hearing.getRequestDetails().getVersionNumber().intValue();
        log.info("Processing hearing id: [{}] status: [{}] and requested version: [{}], hearing response: [{}]",
                 hearingId, hearingStatus, hearingVersion, hearingRxDateTime);

        if (!ListAssistCaseStatus.LISTED.equals(hearingStatus)) {
            log.info("Hearing status not 'LISTED' [{}].", hearingId);
            PartiesNotifiedResponses partiesNotified = getPartiesNotifiedResponses(hearingId);
            if (HmcDataUtils.hasAlreadyNotifiedResponse(partiesNotified, hearingVersion, hearingRxDateTime)) {
                log.info("Skipping hearing id: [{}] already notified for this version [{}]",
                         hearingId, hearingVersion);
                return;
            }
            // Hearing has moved to a state where a notice should not be generated by the automated workflow
            notifyHmc(hearingId, hearing, new PartiesNotifiedServiceData());
            return;
        }

        PartiesNotifiedResponses partiesNotified = getPartiesNotifiedResponses(hearingId);
        PartiesNotifiedResponse notifiedResponse = HmcDataUtils.getLatestHearingNoticeDetails(partiesNotified);
        Integer notifiedVersion = notifiedResponse != null ? notifiedResponse.getRequestVersion() : null;
        LocalDateTime notifiedRxDateTime = notifiedResponse != null ? notifiedResponse.getResponseReceivedDateTime() : null;
        PartiesNotifiedServiceData notifiedServiceData = (notifiedResponse != null && notifiedResponse.getServiceData() != null)
            ? notifiedResponse.getServiceData() : new PartiesNotifiedServiceData();

        boolean requiresNewHearingNotice = HmcDataUtils.requiresNewHearingNotice(notifiedResponse, hearing);
        boolean alreadyNotified = HmcDataUtils.hasAlreadyNotifiedResponse(
            partiesNotified, hearingVersion, hearingRxDateTime);
        log.info(
            "Hearing [{}] requested Version [{}], response RxDate [{}], notified Version [{}], notified RxDate [{}], "
                + "requires new hearing notice [{}], already notified [{}].",
            hearingId,
            hearingVersion,
            hearingRxDateTime,
            notifiedVersion,
            notifiedRxDateTime,
            requiresNewHearingNotice,
            alreadyNotified
        );

        if (alreadyNotified) {
            log.info("Skipping hearing id: [{}] already notified for this version [{}]",
                     hearingId, hearingVersion);
            return;
        }

        if (!requiresNewHearingNotice) {
            acknowledgeUnchangedHearing(
                hearingId, hearing, hearingVersion, hearingRxDateTime, notifiedServiceData);
            return;
        }

        String caseReference = hearing.getCaseDetails().getCaseRef();
        CaseDetails caseDetails = coreCaseDataService.getCase(Long.parseLong(caseReference));

        // A general application shares its parent claim's service code, so its hearings come back
        // from HMC alongside main case ones, and the GA case states sit in the same CaseState enum.
        // Without this branch a GA would be sent down the main case notice workflow, which raises
        // events the GENERALAPPLICATION case type does not have. See DTSCCI-7333.
        if (GENERALAPPLICATION_CASE_TYPE.equals(caseDetails.getCaseTypeId())) {
            processGeneralApplicationHearing(
                hearingId, hearing, caseReference, caseDetails, notifiedServiceData);
            return;
        }

        if (isAllowedState(caseDetails.getState(), caseReference)) {
            log.info("Dispatching hearing notice task for hearing [{}].", hearingId);
            // Initiate the automated hearing notice generation and notification workflow when a valid, new,
            // or updated hearing is detected
            triggerHearingNoticeEvent(new HearingNoticeMessageVars()
                                          .setHearingId(hearingId)
                                          .setCaseId(caseReference)
                                          .setTriggeredViaScheduler(true));
            return;
        }

        log.info("Updating parties notified for changed hearing [{}].", hearingId);
        // Acknowledge and mark a hearing as "processed" in HMC without generating a notice
        notifyHmc(hearingId, hearing, notifiedServiceData);
    }

    /**
     * Raise the general application hearing scheduled event, which starts GA_HEARING_SCHEDULED_PROCESS_ID:
     * generate the hearing notice, link it to the parent claim, notify the parties and raise the
     * dashboard notification. The notice template reads the hearing values from gaHearingNoticeDetail,
     * so those are mapped off the HMC response first; on the manual route a Listing Officer types them.
     */
    private void processGeneralApplicationHearing(String hearingId,
                                                  HearingGetResponse hearing,
                                                  String caseReference,
                                                  CaseDetails caseDetails,
                                                  PartiesNotifiedServiceData notifiedServiceData) {
        processGeneralApplicationHearing(
            hearingId, hearing, caseReference, caseDetails, notifiedServiceData, true);
    }

    private void processGeneralApplicationHearing(String hearingId,
                                                  HearingGetResponse hearing,
                                                  String caseReference,
                                                  CaseDetails caseDetails,
                                                  PartiesNotifiedServiceData notifiedServiceData,
                                                  boolean acknowledgeToHmc) {
        String caseState = caseDetails.getState();
        // HEARING_SCHEDULED_GA only fires from LISTING_FOR_A_HEARING or ORDER_MADE. Raising it from
        // any other state is rejected by CCD, and because a rejection leaves parties notified unsent
        // HMC would resend the same hearing indefinitely. Acknowledge instead, as the main case path
        // does for its own disallowed states.
        if (!GA_HEARING_NOTICE_STATES.contains(caseState)) {
            log.info("General application {} is in state {}, which cannot raise {}. "
                         + "Acknowledging hearing {} without a notice.",
                     caseReference, caseState, HEARING_SCHEDULED_GA, hearingId);
            if (acknowledgeToHmc) {
                notifyHmc(hearingId, hearing, notifiedServiceData);
            }
            return;
        }

        try {
            GAHearingNoticeDetail detail = gaHearingNoticeDetailMapper.mapToHearingNoticeDetail(
                hearing,
                getSystemUpdateUser().getUserToken(),
                paymentsConfiguration.getSiteId());

            // The notice template also reads the application part, which a Listing Officer types in
            // on the manual route. Nobody opens that form when List Assist lists the hearing, so it
            // is derived from the application itself. See DTSCCI-7333.
            GAHearingNoticeApplication application = gaHearingNoticeDetailMapper
                .mapToHearingNoticeApplication(caseDetailsConverter.toGeneralApplicationCaseData(caseDetails));

            log.info("Raising {} for general application {} from hearing {}.",
                     HEARING_SCHEDULED_GA, caseReference, hearingId);
            coreCaseDataService.triggerGeneralApplicationEvent(
                Long.parseLong(caseReference),
                HEARING_SCHEDULED_GA,
                Map.of("gaHearingNoticeDetail", detail,
                       "gaHearingNoticeApplication", application));
        } catch (Exception e) {
            // Leave parties notified untouched so HMC resends and the next poll can retry, rather
            // than acknowledging a hearing whose notice was never produced.
            log.error("Failed to schedule the general application hearing notice for case {} hearing {}: {}",
                      caseReference, hearingId, e.getMessage(), e);
            throw e;
        }

        if (acknowledgeToHmc) {
            notifyHmc(hearingId, hearing, notifiedServiceData);
        }
    }

    private void acknowledgeUnchangedHearing(String hearingId, HearingGetResponse hearing, int hearingVersion,
                                             LocalDateTime hearingRxDateTime,
                                             PartiesNotifiedServiceData notifiedServiceData) {
        try {
            log.info(
                "Updating parties notified for unchanged hearing [{}], version [{}], response RxDate [{}].",
                hearingId,
                hearingVersion,
                hearingRxDateTime
            );
            // Acknowledge and mark the current HMC hearing response as "processed".
            notifyHmc(hearingId, hearing, notifiedServiceData);
        } catch (Exception ex) {
            log.warn(
                "HMC update failed for unchanged hearing [{}], version [{}], response RxDate [{}]. Reason: {}",
                hearingId,
                hearingVersion,
                hearingRxDateTime,
                ex.getMessage()
            );
        }
    }

    private static boolean isAllowedState(String state, String caseReference) {
        try {
            CaseState caseState = CaseState.valueOf(state);
            return !Arrays.asList(DISALLOWED_CASE_STATES).contains(caseState);
        } catch (IllegalArgumentException e) {
            log.info("Case state is not a valid one {} ", caseReference);
            return false;
        }
    }

    private void triggerHearingNoticeEvent(HearingNoticeMessageVars messageVars) {
        String hearingNoticeMessage = "NOTIFY_HEARING_PARTIES";
        camundaRuntimeClient.correlateStartMessage(
            hearingNoticeMessage, null, messageVars.toMap(mapper));
    }

    private UserAuthContent getSystemUpdateUser() {
        String userToken = userService.getAccessToken(userConfig.getUserName(), userConfig.getPassword());
        String userId = userService.getUserInfo(userToken).getUid();
        return new UserAuthContent().setUserToken(userToken).setUserId(userId);
    }

    private void notifyHmc(String hearingId, HearingGetResponse hearing, PartiesNotifiedServiceData serviceData) {
        var partiesNotifiedPayload = new PartiesNotified()
            .setServiceData(serviceData);
        hearingsService.updatePartiesNotifiedResponse(
            getSystemUpdateUser().getUserToken(),
            hearingId,
            hearing.getRequestDetails().getVersionNumber().intValue(),
            hearing.getHearingResponse().getReceivedDateTime(),
            partiesNotifiedPayload
        );
    }

    private PartiesNotifiedResponses getPartiesNotifiedResponses(String hearingId) {
        return hearingsService.getPartiesNotifiedResponses(
            getSystemUpdateUser().getUserToken(), hearingId);
    }
}
