package uk.gov.hmcts.reform.civil.ga.service;

import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.civil.ga.handler.callback.camunda.notification.NotificationDataGA;
import uk.gov.hmcts.reform.civil.ga.handler.callback.user.JudicialFinalDecisionHandler;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GAJudicialRequestMoreInfo;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.helpers.DateFormatHelper;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.notify.NotificationException;
import uk.gov.hmcts.reform.civil.notify.NotificationService;
import uk.gov.hmcts.reform.civil.notify.NotificationsProperties;
import uk.gov.hmcts.reform.civil.notify.NotificationsSignatureConfiguration;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.civil.service.DeadlinesCalculator;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import static uk.gov.hmcts.reform.civil.enums.CaseState.APPLICATION_ADD_PAYMENT;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.ga.enums.dq.GAJudgeRequestMoreInfoOption.SEND_APP_TO_OTHER_PARTY;
import static uk.gov.hmcts.reform.civil.enums.dq.GeneralApplicationTypes.STRIKE_OUT;
import static uk.gov.hmcts.reform.civil.helpers.DateFormatHelper.DATE;
import static uk.gov.hmcts.reform.civil.ga.helpers.DateFormatHelper.JUDICIAL_FORMATTER;
import static uk.gov.hmcts.reform.civil.ga.utils.EmailFooterUtils.addAllFooterItems;
import static uk.gov.hmcts.reform.civil.ga.utils.EmailSubjectUtils.addLipClaimantVDefendant;
import static uk.gov.hmcts.reform.civil.ga.utils.EmailSubjectUtils.addSubjectReferences;
import static uk.gov.hmcts.reform.civil.ga.utils.JudicialDecisionNotificationUtil.isCloakedFromRespondent;
import static uk.gov.hmcts.reform.civil.ga.utils.NotificationCriterion.REQUEST_FOR_INFORMATION;
import static uk.gov.hmcts.reform.civil.ga.utils.JudicialDecisionNotificationUtil.areRespondentSolicitorsPresent;
import static uk.gov.hmcts.reform.civil.ga.utils.JudicialDecisionNotificationUtil.isGeneralAppConsentOrder;
import static uk.gov.hmcts.reform.civil.ga.utils.JudicialDecisionNotificationUtil.notificationCriterion;
import static uk.gov.hmcts.reform.civil.ga.utils.JudicialDecisionNotificationUtil.requiredGAType;
import static uk.gov.hmcts.reform.civil.handler.callback.camunda.notification.NotificationData.CLAIMANT_V_DEFENDANT;

@Service
@RequiredArgsConstructor
public class JudicialNotificationService implements NotificationDataGA {

    private static final String RESPONDENT = "respondent";
    private static final String APPLICANT = "applicant";
    private static final Logger log = LoggerFactory.getLogger(JudicialNotificationService.class);

    private final NotificationsProperties notificationProperties;
    private final NotificationService notificationService;
    private final Map<String, String> customProps = new HashMap<>();
    private static final String REFERENCE_TEMPLATE = "general-apps-judicial-notification-make-decision-%s";
    private static final String EMPTY_SOLICITOR_REFERENCES_1V1 = "Claimant Reference: Not provided - Defendant Reference: Not provided";

    private final DeadlinesCalculator deadlinesCalculator;
    private static final int NUMBER_OF_DEADLINE_DAYS = 5;
    private final CaseDetailsConverter caseDetailsConverter;
    private final CoreCaseDataService coreCaseDataService;
    private final GaForLipService gaForLipService;

    private final SolicitorEmailValidation solicitorEmailValidation;

    private final FeatureToggleService featureToggleService;
    private final NotificationsSignatureConfiguration configuration;

    public GeneralApplicationCaseData sendNotification(GeneralApplicationCaseData caseData, String solicitorType) throws NotificationException {
        return sendNotification(caseData, solicitorType, null);
    }

    private GeneralApplicationCaseData sendNotification(GeneralApplicationCaseData caseData, String solicitorType,
                                                       GaNotificationSummary summary) throws NotificationException {
        GeneralApplicationCaseData civilCaseData = caseDetailsConverter
            .toGeneralApplicationCaseData(coreCaseDataService
                            .getCase(Long.parseLong(caseData.getGeneralAppParentCaseLink().getCaseReference())));

        caseData = solicitorEmailValidation.validateSolicitorEmail(civilCaseData, caseData);

        switch (notificationCriterion(caseData)) {
            case CONCURRENT_WRITTEN_REP:
                concurrentWrittenRepNotification(caseData, civilCaseData, solicitorType, summary);
                break;
            case SEQUENTIAL_WRITTEN_REP:
                sequentialWrittenRepNotification(caseData, civilCaseData, solicitorType, summary);
                break;
            case LIST_FOR_HEARING:
                applicationListForHearing(caseData, civilCaseData, solicitorType, summary);
                break;
            case JUDGE_FREE_FORM_ORDER:
                applicationFreeFormOrder(caseData, civilCaseData, solicitorType, summary);
                break;
            case JUDGE_APPROVED_THE_ORDER:
                applicationApprovedNotification(caseData, civilCaseData, solicitorType, summary);
                break;
            case JUDGE_DISMISSED_APPLICATION:
                applicationDismissedByJudge(caseData, civilCaseData, solicitorType, summary);
                break;
            case JUDGE_DIRECTION_ORDER:
                applicationDirectionOrder(caseData, civilCaseData, solicitorType, summary);
                break;
            case REQUEST_FOR_INFORMATION:
                caseData = applicationRequestForInformation(caseData, civilCaseData, solicitorType, summary);
                break;
            case NON_CRITERION:
            default:
        }
        return caseData;
    }

    public String sendNotificationAndGetSummary(GeneralApplicationCaseData caseData, String solicitorType) {
        var summary = new GaNotificationSummary(notificationService);
        try {
            sendNotification(caseData, solicitorType, summary);
        } catch (Exception exception) {
            summary.recordFailure(solicitorType, exception);
        }
        return summary.build();
    }

    @Override
    public Map<String, String> addProperties(GeneralApplicationCaseData caseData, GeneralApplicationCaseData mainCaseData) {
        customProps.remove(CLAIMANT_V_DEFENDANT);
        addBaseProperties(caseData);
        addSubjectReferences(mainCaseData, caseData.getGeneralAppParentCaseLink().getCaseReference(), customProps);
        updateLipProperties(caseData);
        addAllFooterItems(caseData, mainCaseData, customProps, configuration,
                           featureToggleService.isPublicQueryManagementEnabledGa(caseData));
        return customProps;
    }

    private void addBaseProperties(GeneralApplicationCaseData caseData) {
        customProps.put(
            GENAPP_REFERENCE,
            String.valueOf(Objects.requireNonNull(caseData.getCcdCaseReference()))
        );
        customProps.put(
            PARTY_REFERENCE,
            Objects.requireNonNull(getSolicitorReferences(caseData.getEmailPartyReference()))
        );
        customProps.put(
            CASE_REFERENCE,
            Objects.requireNonNull(caseData.getGeneralAppParentCaseLink().getCaseReference())
        );
        customProps.put(
            GA_APPLICATION_TYPE,
            Objects.requireNonNull(requiredGAType(caseData))
        );
    }

    private void updateLipProperties(GeneralApplicationCaseData caseData) {
        if (!gaForLipService.isGaForLip(caseData)) {
            clearLipProperties();
            return;
        }
        updateLipApplicantProperties(caseData);
        updateLipRespondentProperties(caseData);
        updateCaseTitle(caseData);
    }

    private void updateLipApplicantProperties(GeneralApplicationCaseData caseData) {
        if (gaForLipService.isLipApp(caseData)) {
            String isLipAppName = caseData.getApplicantPartyName();
            customProps.put(GA_LIP_APPLICANT_NAME, Objects.requireNonNull(isLipAppName));
            customProps.remove(GA_LIP_RESP_NAME);
            return;
        }
        customProps.remove(GA_LIP_APPLICANT_NAME);
    }

    private void updateLipRespondentProperties(GeneralApplicationCaseData caseData) {
        if (gaForLipService.isLipResp(caseData) && isRespondentNotificationMakeDecisionEvent(caseData)) {
            String isLipRespondentName =
                caseData.getParentClaimantIsApplicant() == NO ? caseData.getClaimant1PartyName() :
                    caseData.getDefendant1PartyName();
            customProps.put(
                GA_LIP_RESP_NAME,
                Objects.requireNonNull(isLipRespondentName)
            );
            customProps.remove(GA_LIP_APPLICANT_NAME);
            return;
        }
        customProps.remove(GA_LIP_RESP_NAME);
    }

    private void updateCaseTitle(GeneralApplicationCaseData caseData) {
        String caseTitle = JudicialFinalDecisionHandler.getAllPartyNames(caseData);
        customProps.put(
            CASE_TITLE,
            Objects.requireNonNull(caseTitle));
    }

    private void clearLipProperties() {
        customProps.remove(GA_LIP_APPLICANT_NAME);
        customProps.remove(GA_LIP_RESP_NAME);
        customProps.remove(CASE_TITLE);
    }

    private void sendNotificationForJudicialDecision(
        GeneralApplicationCaseData caseData,
        GeneralApplicationCaseData mainCaseData,
        String recipient,
        String template,
        GaNotificationSummary summary)
        throws NotificationException {
        if (summary != null && StringUtils.isBlank(recipient)) {
            return;
        }
        log.info(
            "JudicialNotificationService.class::sendNotificationForJudicialDecision::templateId: {}",
            template
        );
        String reference = String.format(REFERENCE_TEMPLATE, caseData.getGeneralAppParentCaseLink().getCaseReference());
        Map<String, String> properties = addProperties(caseData, mainCaseData);
        if (isLipTemplate(template)) {
            addLipClaimantVDefendant(caseData, properties);
        }
        if (summary == null) {
            notificationService.sendMail(recipient, template, properties, reference);
        } else {
            summary.send(recipient, template, properties, reference);
        }
    }

    private void concurrentWrittenRepNotification(
        GeneralApplicationCaseData caseData,
        GeneralApplicationCaseData mainCaseData,
        String solicitorType,
        GaNotificationSummary summary) {
        var concurrentDateText = caseData
                                                         .getJudicialDecisionMakeAnOrderForWrittenRepresentations()
                                                         .getWrittenConcurrentRepresentationsBy();
        customProps.put(
            GA_JUDICIAL_CONCURRENT_DATE_TEXT,
            Objects.nonNull(concurrentDateText)
                ? DateFormatHelper
                .formatLocalDate(
                    LocalDate.parse(
                        concurrentDateText.toString(),
                        JUDICIAL_FORMATTER
                    ), DATE) : null
        );

        if (solicitorType.equals(RESPONDENT) && areRespondentSolicitorsPresent(caseData)) {
            sendEmailToRespondent(
                    caseData,
                    mainCaseData,
                    useGaForLipRespondentTemplate(caseData)
                        ? getLiPRespondentTemplate(caseData)
                        : notificationProperties.getWrittenRepConcurrentRepresentationRespondentEmailTemplate(),
                summary
            );
        }

        if (solicitorType.equals(APPLICANT)) {
            sendNotificationForJudicialDecision(
                caseData,
                mainCaseData,
                caseData.getGeneralAppApplnSolicitor().getEmail(),
                gaForLipService.isLipApp(caseData) ? getLiPApplicantTemplate(caseData)
                    : notificationProperties.getWrittenRepConcurrentRepresentationApplicantEmailTemplate(),
                summary
            );
        }

        customProps.remove(GA_JUDICIAL_CONCURRENT_DATE_TEXT);
    }

    private boolean isLipTemplate(String template) {
        return template != null && Stream.of(
            notificationProperties.getLipGeneralAppApplicantEmailTemplate(),
            notificationProperties.getLipGeneralAppApplicantEmailTemplateInWelsh(),
            notificationProperties.getLipGeneralAppRespondentEmailTemplate(),
            notificationProperties.getLipGeneralAppRespondentEmailTemplateInWelsh()
        ).anyMatch(template::equals);
    }

    private String getLiPApplicantTemplate(GeneralApplicationCaseData caseData) {
        return caseData.isApplicantBilingual()
            ? notificationProperties.getLipGeneralAppApplicantEmailTemplateInWelsh()
            : notificationProperties.getLipGeneralAppApplicantEmailTemplate();
    }

    private String getLiPRespondentTemplate(GeneralApplicationCaseData caseData) {
        return caseData.isRespondentBilingual()
            ? notificationProperties.getLipGeneralAppRespondentEmailTemplateInWelsh()
            : notificationProperties.getLipGeneralAppRespondentEmailTemplate();
    }

    private void sequentialWrittenRepNotification(
        GeneralApplicationCaseData caseData,
        GeneralApplicationCaseData mainCaseData,
        String solicitorType,
        GaNotificationSummary summary) {

        var sequentialDateTextRespondent = caseData.getJudicialDecisionMakeAnOrderForWrittenRepresentations()
                        .getSequentialApplicantMustRespondWithin();

        customProps.put(
            GA_JUDICIAL_SEQUENTIAL_DATE_TEXT_RESPONDENT,
            Objects.nonNull(sequentialDateTextRespondent)
                ? DateFormatHelper
                .formatLocalDate(
                    LocalDate.parse(
                        sequentialDateTextRespondent.toString(),
                        JUDICIAL_FORMATTER
                    ), DATE) : null
        );

        if (solicitorType.equals(RESPONDENT)
            && areRespondentSolicitorsPresent(caseData)) {
            sendEmailToRespondent(
                    caseData,
                    mainCaseData,
                    useGaForLipRespondentTemplate(caseData)
                        ? getLiPRespondentTemplate(caseData)
                        : notificationProperties.getWrittenRepSequentialRepresentationRespondentEmailTemplate(),
                summary
            );
        }

        if (solicitorType.equals(APPLICANT)) {
            sendNotificationForJudicialDecision(
                caseData,
                mainCaseData,
                caseData.getGeneralAppApplnSolicitor().getEmail(),
                gaForLipService.isLipApp(caseData) ? getLiPApplicantTemplate(caseData)
                    : notificationProperties.getWrittenRepSequentialRepresentationApplicantEmailTemplate(),
                summary
            );
        }

        customProps.remove(GA_JUDICIAL_SEQUENTIAL_DATE_TEXT_RESPONDENT);
    }

    private GeneralApplicationCaseData applicationRequestForInformation(
        GeneralApplicationCaseData caseData,
        GeneralApplicationCaseData mainCaseData,
        String solicitorType,
        GaNotificationSummary summary) {
        if (isRespondentAdditionalPaymentNotification(caseData, solicitorType)) {
            return sendRespondentAdditionalPaymentNotification(caseData, mainCaseData, summary);
        }

        if (shouldNotifyApplicantOnly(caseData)) {
            sendApplicantUncloakNotification(caseData, mainCaseData, solicitorType, summary);
            return caseData;
        }

        sendToBoth(caseData, mainCaseData, solicitorType, summary);
        return caseData;
    }

    private boolean isRespondentAdditionalPaymentNotification(GeneralApplicationCaseData caseData, String solicitorType) {
        return RESPONDENT.equals(solicitorType) && caseData.getCcdState().equals(APPLICATION_ADD_PAYMENT);
    }

    private GeneralApplicationCaseData sendRespondentAdditionalPaymentNotification(GeneralApplicationCaseData caseData,
                                                                                   GeneralApplicationCaseData mainCaseData, GaNotificationSummary summary) {
        caseData = addDeadlineForMoreInformationUncloakedApplication(caseData);
        LocalDateTime requestForInformationDeadline = caseData.getGeneralAppNotificationDeadlineDate();
        customProps.put(
            GA_NOTIFICATION_DEADLINE,
            Objects.nonNull(requestForInformationDeadline)
                ? DateFormatHelper.formatLocalDateTime(requestForInformationDeadline, DATE) : null
        );

        if (areRespondentSolicitorsPresent(caseData)) {
            sendEmailToRespondent(caseData, mainCaseData, getAdditionalPaymentRespondentTemplate(caseData), summary);
        }
        customProps.remove(GA_NOTIFICATION_DEADLINE);
        return caseData;
    }

    private String getAdditionalPaymentRespondentTemplate(GeneralApplicationCaseData caseData) {
        return useGaForLipRespondentTemplate(caseData)
            ? getLiPRespondentTemplate(caseData)
            : notificationProperties.getGeneralApplicationRespondentEmailTemplate();
    }

    private boolean shouldNotifyApplicantOnly(GeneralApplicationCaseData caseData) {
        return (isSendUncloakAdditionalFeeEmailForWithoutNotice(caseData)
            || isSendUncloakAdditionalFeeEmailConsentOrder(caseData))
            && caseData.getJudicialDecisionRequestMoreInfo().getRequestMoreInfoOption() == SEND_APP_TO_OTHER_PARTY;
    }

    private void sendApplicantUncloakNotification(GeneralApplicationCaseData caseData,
                                                  GeneralApplicationCaseData mainCaseData,
                                                  String solicitorType, GaNotificationSummary summary) {
        if (!APPLICANT.equals(solicitorType)) {
            return;
        }

        sendNotificationForJudicialDecision(
            caseData,
            mainCaseData,
            caseData.getGeneralAppApplnSolicitor().getEmail(),
            useGaForLipApplicantTemplate(caseData)
                ? getLiPApplicantTemplate(caseData)
                : notificationProperties.getJudgeUncloakApplicationEmailTemplate(),
            summary
        );
    }

    private void sendToBoth(GeneralApplicationCaseData caseData, GeneralApplicationCaseData mainCaseData, String solicitorType, GaNotificationSummary summary) {
        addCustomPropsForRespondDeadline(caseData.getJudicialDecisionRequestMoreInfo()
                .getJudgeRequestMoreInfoByDate());

        if (solicitorType.equals(RESPONDENT) && areRespondentSolicitorsPresent(caseData)) {
            sendEmailToRespondent(
                    caseData,
                    mainCaseData,
                    useGaForLipRespondentTemplate(caseData)
                        ? getLiPRespondentTemplate(caseData)
                        : notificationProperties.getJudgeRequestForInformationRespondentEmailTemplate(),
                summary
            );
        }

        if (solicitorType.equals(APPLICANT)) {
            sendNotificationForJudicialDecision(
                    caseData,
                    mainCaseData,
                    caseData.getGeneralAppApplnSolicitor().getEmail(),
                    useGaForLipApplicantTemplate(caseData)
                        ? getLiPApplicantTemplate(caseData)
                        : notificationProperties.getJudgeRequestForInformationApplicantEmailTemplate(),
                summary
            );
        }
        customProps.remove(GA_REQUEST_FOR_INFORMATION_DEADLINE);
    }

    private void applicationApprovedNotification(
        GeneralApplicationCaseData caseData,
        GeneralApplicationCaseData mainCaseData,
        String solicitorType,
        GaNotificationSummary summary) {
        sendApprovedNotificationToRespondent(caseData, mainCaseData, solicitorType, summary);
        sendApprovedNotificationToApplicant(caseData, mainCaseData, solicitorType, summary);
    }

    private void sendApprovedNotificationToRespondent(GeneralApplicationCaseData caseData,
                                                      GeneralApplicationCaseData mainCaseData,
                                                      String solicitorType, GaNotificationSummary summary) {
        if (!RESPONDENT.equals(solicitorType) || !areRespondentSolicitorsPresent(caseData)) {
            return;
        }

        sendEmailToRespondent(caseData, mainCaseData, getApprovedRespondentTemplate(caseData), summary);
    }

    private void sendApprovedNotificationToApplicant(GeneralApplicationCaseData caseData,
                                                     GeneralApplicationCaseData mainCaseData,
                                                     String solicitorType, GaNotificationSummary summary) {
        if (!APPLICANT.equals(solicitorType)) {
            return;
        }

        sendNotificationForJudicialDecision(
            caseData,
            mainCaseData,
            caseData.getGeneralAppApplnSolicitor().getEmail(),
            getApprovedApplicantTemplate(caseData),
            summary
        );
    }

    private String getApprovedRespondentTemplate(GeneralApplicationCaseData caseData) {
        if (useDamageTemplate(caseData)) {
            return notificationProperties.getJudgeApproveOrderToStrikeOutDamages();
        }
        if (useOcmcTemplate(caseData)) {
            return notificationProperties.getJudgeApproveOrderToStrikeOutOCMC();
        }
        if (useGaForLipRespondentTemplate(caseData)) {
            return getLiPRespondentTemplate(caseData);
        }
        return notificationProperties.getJudgeForApproveRespondentEmailTemplate();
    }

    private String getApprovedApplicantTemplate(GeneralApplicationCaseData caseData) {
        if (useDamageTemplate(caseData)) {
            return notificationProperties.getJudgeApproveOrderToStrikeOutDamages();
        }
        if (useOcmcTemplate(caseData)) {
            return notificationProperties.getJudgeApproveOrderToStrikeOutOCMC();
        }
        if (useGaForLipApplicantTemplate(caseData)) {
            return getLiPApplicantTemplate(caseData);
        }
        return notificationProperties.getJudgeForApprovedCaseApplicantEmailTemplate();
    }

    private void applicationListForHearing(GeneralApplicationCaseData caseData, GeneralApplicationCaseData mainCaseData, String solicitorType, GaNotificationSummary summary) {

        if (solicitorType.equals(RESPONDENT)) {
            /*
            * Respondent should receive notification only if it's with notice application
            *  */
            if (areRespondentSolicitorsPresent(caseData)) {

                sendEmailToRespondent(
                    caseData,
                    mainCaseData,
                    gaForLipService.isLipResp(caseData)
                        ? getLiPRespondentTemplate(caseData)
                        : notificationProperties.getJudgeListsForHearingRespondentEmailTemplate(),
                    summary
                );
            }
        }

        if (solicitorType.equals(APPLICANT)) {
            sendNotificationForJudicialDecision(
                caseData,
                mainCaseData,
                caseData.getGeneralAppApplnSolicitor().getEmail(),
                gaForLipService.isLipApp(caseData) ? getLiPApplicantTemplate(caseData)
                    : notificationProperties.getJudgeListsForHearingApplicantEmailTemplate(),
                summary
            );
        }
    }

    private void applicationFreeFormOrder(GeneralApplicationCaseData caseData, GeneralApplicationCaseData mainCaseData, String solicitorType, GaNotificationSummary summary) {

        if (solicitorType.equals(RESPONDENT)) {
            if (areRespondentSolicitorsPresent(caseData)) {
                sendEmailToRespondent(
                    caseData,
                    mainCaseData,
                    gaForLipService.isLipResp(caseData)
                        ? getLiPRespondentTemplate(caseData)
                        : notificationProperties.getJudgeFreeFormOrderRespondentEmailTemplate(),
                    summary
                );
            }
        }

        if (solicitorType.equals(APPLICANT)) {
            sendNotificationForJudicialDecision(
                caseData,
                mainCaseData,
                caseData.getGeneralAppApplnSolicitor().getEmail(),
                gaForLipService.isLipApp(caseData)
                    ? getLiPApplicantTemplate(caseData)
                    : notificationProperties.getJudgeFreeFormOrderApplicantEmailTemplate(),
                summary
            );
        }
    }

    private void applicationDismissedByJudge(GeneralApplicationCaseData caseData, GeneralApplicationCaseData mainCaseData, String solicitorType, GaNotificationSummary summary) {

        if (solicitorType.equals(RESPONDENT)
            && areRespondentSolicitorsPresent(caseData)) {
            String template  = notificationProperties.getJudgeDismissesOrderRespondentEmailTemplate();
            if (useGaForLipRespondentTemplate(caseData)) {
                template = getLiPRespondentTemplate(caseData);
            }
            sendEmailToRespondent(
                    caseData,
                    mainCaseData,
                    template,
                    summary
            );
        }

        if (solicitorType.equals(APPLICANT)) {
            String appSolicitorEmail = caseData.getGeneralAppApplnSolicitor().getEmail();

            sendNotificationForJudicialDecision(
                caseData,
                mainCaseData,
                appSolicitorEmail,
                useGaForLipApplicantTemplate(caseData) ? getLiPApplicantTemplate(caseData)
                    : notificationProperties.getJudgeDismissesOrderApplicantEmailTemplate(),
                summary
            );
        }
    }

    private void applicationDirectionOrder(GeneralApplicationCaseData caseData, GeneralApplicationCaseData mainCaseData, String solicitorType, GaNotificationSummary summary) {
        if (solicitorType.equals(RESPONDENT)
            && areRespondentSolicitorsPresent(caseData)) {
            String template = notificationProperties.getJudgeForDirectionOrderRespondentEmailTemplate();
            if (useGaForLipRespondentTemplate(caseData)) {
                template = getLiPRespondentTemplate(caseData);
            }
            sendEmailToRespondent(
                    caseData,
                    mainCaseData,
                    template,
                    summary
            );
        }

        if (solicitorType.equals(APPLICANT)) {
            String appSolicitorEmail = caseData.getGeneralAppApplnSolicitor().getEmail();

            sendNotificationForJudicialDecision(
                caseData,
                mainCaseData,
                appSolicitorEmail,
                useGaForLipApplicantTemplate(caseData) ? getLiPApplicantTemplate(caseData)
                    : notificationProperties.getJudgeForDirectionOrderApplicantEmailTemplate(),
                summary
            );
        }
    }

    private void sendEmailToRespondent(GeneralApplicationCaseData caseData, GeneralApplicationCaseData mainCaseData, String notificationProperties, GaNotificationSummary summary) {
        // Nine call sites reach this method and a without notice application that nothing has
        // uncloaked must not reach the respondent from any of them, so the check belongs here
        // rather than at each one. The paid balance fee and the APPLICATION_ADD_PAYMENT state
        // are both uncloaking, and isCloakedFromRespondent allows those through. DTSCCI-7412.
        // REQUEST_FOR_INFORMATION is excluded: it already has bespoke without notice handling in
        // shouldNotifyApplicantOnly and its respondent routing is entangled with the uncloak and
        // additional fee flows, so it needs its own analysis rather than this blanket guard.
        if (notificationCriterion(caseData) != REQUEST_FOR_INFORMATION
            && isCloakedFromRespondent(caseData)) {
            log.info("Not emailing the respondent, the application is without notice and not "
                         + "uncloaked, for Case ID: {}", caseData.getCcdCaseReference());
            return;
        }
        caseData.getGeneralAppRespondentSolicitors().forEach(
            respondentSolicitor -> sendNotificationForJudicialDecision(caseData,
                                                                       mainCaseData,
                                                                       respondentSolicitor.getValue().getEmail(),
                                                                       notificationProperties,
                                                                       summary
            ));
    }

    private boolean isSendUncloakAdditionalFeeEmailForWithoutNotice(GeneralApplicationCaseData caseData) {
        return caseData.getGeneralAppRespondentAgreement().getHasAgreed().equals(NO)
            && caseData.getGeneralAppInformOtherParty() != null
            && NO.equals(caseData.getGeneralAppInformOtherParty().getIsWithNotice())
            && caseData.getGeneralAppPBADetails().getAdditionalPaymentDetails() == null;
    }

    private boolean isSendUncloakAdditionalFeeEmailConsentOrder(GeneralApplicationCaseData caseData) {
        return isGeneralAppConsentOrder(caseData)
            && SEND_APP_TO_OTHER_PARTY.equals(caseData.getJudicialDecisionRequestMoreInfo().getRequestMoreInfoOption())
            && caseData.getGeneralAppPBADetails().getAdditionalPaymentDetails() == null;
    }

    private String getSolicitorReferences(String emailPartyReference) {
        return Objects.requireNonNullElse(emailPartyReference, EMPTY_SOLICITOR_REFERENCES_1V1);
    }

    private  void addCustomPropsForRespondDeadline(LocalDate requestForInformationDeadline) {
        customProps.put(
            GA_REQUEST_FOR_INFORMATION_DEADLINE,
            Objects.nonNull(requestForInformationDeadline)
                ? DateFormatHelper
                .formatLocalDate(
                    LocalDate.parse(
                        requestForInformationDeadline.toString(),
                        JUDICIAL_FORMATTER
                    ), DATE) : null
        );
    }

    private GeneralApplicationCaseData addDeadlineForMoreInformationUncloakedApplication(GeneralApplicationCaseData caseData) {

        GAJudicialRequestMoreInfo judicialRequestMoreInfo = caseData.getJudicialDecisionRequestMoreInfo();

        if (SEND_APP_TO_OTHER_PARTY.equals(judicialRequestMoreInfo.getRequestMoreInfoOption())) {

            LocalDateTime deadlineForMoreInfoSubmission = deadlinesCalculator
                .calculateApplicantResponseDeadline(
                    LocalDateTime.now(), NUMBER_OF_DEADLINE_DAYS);

            caseData = caseData.copy()
                .generalAppNotificationDeadlineDate(deadlineForMoreInfoSubmission)
                .build();
        }

        return caseData;
    }

    public static boolean useDamageTemplate(GeneralApplicationCaseData caseData) {
        return caseData.getGeneralAppType().getTypes().contains(STRIKE_OUT)
            && caseData.getGeneralAppSuperClaimType().equals("UNSPEC_CLAIM");
    }

    public static boolean useOcmcTemplate(GeneralApplicationCaseData caseData) {
        return caseData.getGeneralAppType().getTypes().contains(STRIKE_OUT)
            && caseData.getGeneralAppSuperClaimType().equals("SPEC_CLAIM");
    }

    public boolean useGaForLipRespondentTemplate(GeneralApplicationCaseData caseData) {
        return gaForLipService.isLipResp(caseData);
    }

    public boolean useGaForLipApplicantTemplate(GeneralApplicationCaseData caseData) {
        return gaForLipService.isLipApp(caseData);
    }

    private static boolean isRespondentNotificationMakeDecisionEvent(GeneralApplicationCaseData caseData) {

        // Case Event should be START_RESPONDENT_NOTIFICATION_PROCESS_MAKE_DECISION (OR)
        // CCD state is APPLICATION ADDLN Payment
        log.info("--- JudicialNotificationService::isRespondentNotificationMakeDecisionEvent::camundaEvent: {} ---",
                 caseData.getBusinessProcess().getCamundaEvent());
        log.info("--- JudicialNotificationService::isRespondentNotificationMakeDecisionEvent::ActivityID: {} ---",
                 caseData.getBusinessProcess().getActivityId());
        log.info("--- JudicialNotificationService::isRespondentNotificationMakeDecisionEvent::Ccdstate: {} ---",
                 caseData.getCcdState());
        var judicialDecision = Optional.ofNullable(caseData.getBusinessProcess())
            .map(BusinessProcess::getCamundaEvent).orElse(null);
        return caseData.getCcdState().equals(APPLICATION_ADD_PAYMENT)
            || (Objects.nonNull(judicialDecision)
                && (caseData.getBusinessProcess().getCamundaEvent().equals("MAKE_DECISION")
                    || caseData.getBusinessProcess().getCamundaEvent().equals("UPLOAD_TRANSLATED_DOCUMENT_JUDGE_DECISION"))
                && caseData.getBusinessProcess().getActivityId()
                .equals("StartRespondentNotificationProcessMakeDecision"));
    }

}
