package uk.gov.hmcts.reform.civil.ga.utils;

import org.apache.commons.lang3.StringUtils;
import org.springframework.util.CollectionUtils;
import uk.gov.hmcts.reform.civil.ga.enums.dq.GAJudgeDecisionOption;
import uk.gov.hmcts.reform.civil.ga.enums.dq.GAJudgeMakeAnOrderOption;
import uk.gov.hmcts.reform.civil.ga.enums.dq.GAJudgeWrittenRepresentationsOptions;
import uk.gov.hmcts.reform.civil.enums.dq.GeneralApplicationTypes;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GAJudicialDecision;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GAJudicialMakeAnOrder;
import uk.gov.hmcts.reform.civil.model.genapplication.GASolicitorDetailsGAspec;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import static uk.gov.hmcts.reform.civil.enums.CaseState.APPLICATION_ADD_PAYMENT;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;
import static uk.gov.hmcts.reform.civil.ga.enums.dq.GAJudgeDecisionOption.REQUEST_MORE_INFO;
import static uk.gov.hmcts.reform.civil.ga.utils.NotificationCriterion.CONCURRENT_WRITTEN_REP;
import static uk.gov.hmcts.reform.civil.ga.utils.NotificationCriterion.JUDGE_APPROVED_THE_ORDER;
import static uk.gov.hmcts.reform.civil.ga.utils.NotificationCriterion.JUDGE_DIRECTION_ORDER;
import static uk.gov.hmcts.reform.civil.ga.utils.NotificationCriterion.JUDGE_DISMISSED_APPLICATION;
import static uk.gov.hmcts.reform.civil.ga.utils.NotificationCriterion.JUDGE_FREE_FORM_ORDER;
import static uk.gov.hmcts.reform.civil.ga.utils.NotificationCriterion.LIST_FOR_HEARING;
import static uk.gov.hmcts.reform.civil.ga.utils.NotificationCriterion.NON_CRITERION;
import static uk.gov.hmcts.reform.civil.ga.utils.NotificationCriterion.REQUEST_FOR_INFORMATION;
import static uk.gov.hmcts.reform.civil.ga.utils.NotificationCriterion.SEQUENTIAL_WRITTEN_REP;

public class JudicialDecisionNotificationUtil {

    private JudicialDecisionNotificationUtil() {
        // Utilities class, no instance
    }

    private static final String JUDGES_DECISION = "MAKE_DECISION";
    private static final String UPLOAD_TRANSLATED_JUDGES_DECISION = "UPLOAD_TRANSLATED_DOCUMENT_JUDGE_DECISION";

    public static NotificationCriterion notificationCriterion(GeneralApplicationCaseData  caseData) {

        if (isApplicationForConcurrentWrittenRep(caseData)) {
            return CONCURRENT_WRITTEN_REP;
        }
        if (isApplicationForSequentialWrittenRep(caseData)) {
            return SEQUENTIAL_WRITTEN_REP;
        }
        if (isListForHearing(caseData)) {
            return LIST_FOR_HEARING;
        }
        if (isFreeFormOrder(caseData)) {
            return JUDGE_FREE_FORM_ORDER;
        }
        if (isJudicialDismissal(caseData)) {
            return JUDGE_DISMISSED_APPLICATION;
        }
        if (isJudicialApproval(caseData)) {
            return JUDGE_APPROVED_THE_ORDER;
        }
        if (isDirectionOrder(caseData)) {
            return JUDGE_DIRECTION_ORDER;
        }
        if (isRequestForInformation(caseData)) {
            return REQUEST_FOR_INFORMATION;
        }
        if (Objects.nonNull(caseData.getApproveConsentOrder())) {
            return JUDGE_APPROVED_THE_ORDER;
        }
        return NON_CRITERION;
    }

    public static String requiredGAType(GeneralApplicationCaseData  caseData) {
        List<GeneralApplicationTypes> types = caseData.getGeneralAppType().getTypes();
        return types.stream().map(GeneralApplicationTypes::getDisplayedValue)
            .collect(Collectors.joining(", "));
    }

    private static boolean isApplicationForConcurrentWrittenRep(GeneralApplicationCaseData  caseData) {
        boolean isApplicantPresent = isApplicantPresent(caseData.getGeneralAppApplnSolicitor());
        boolean isRespondentPresent = areRespondentSolicitorsPresent(caseData);
        boolean isAppConcurWrittenRep = isAppWrittenRepresentationOfGivenType(caseData,
                                                                              GAJudgeWrittenRepresentationsOptions
                                                                                 .CONCURRENT_REPRESENTATIONS);
        return
            isJudicialDecisionEvent(caseData)
            && isAppConcurWrittenRep
            && isApplicantPresent
            && isRespondentPresent;
    }

    private static boolean isApplicationForSequentialWrittenRep(GeneralApplicationCaseData  caseData) {
        boolean isApplicantPresent = isApplicantPresent(caseData.getGeneralAppApplnSolicitor());
        boolean isRespondentPresent = areRespondentSolicitorsPresent(caseData);
        boolean isAppSeqWrittenRep = isAppWrittenRepresentationOfGivenType(caseData,
                                                                          GAJudgeWrittenRepresentationsOptions
                                                                              .SEQUENTIAL_REPRESENTATIONS);
        return
            isJudicialDecisionEvent(caseData)
            && isAppSeqWrittenRep
            && isApplicantPresent
            && isRespondentPresent;
    }

    public static boolean areRespondentSolicitorsPresent(GeneralApplicationCaseData  caseData) {
        var respondents  = Optional
            .ofNullable(
                caseData
                    .getGeneralAppRespondentSolicitors())
            .stream().flatMap(
                List::stream
            ).filter(e -> StringUtils.isNotBlank(e.getValue().getEmail())).findFirst().orElse(null);
        return respondents != null;
    }

    public static boolean isApplicationCloaked(GeneralApplicationCaseData  caseData) {
        var decision = Optional.ofNullable(caseData.getJudicialDecision())
            .map(GAJudicialDecision::getDecision).orElse(null);
        return isJudicialDecisionEvent(caseData)
            && Objects.nonNull(decision)
            && (Objects.isNull(caseData.getApplicationIsCloaked()) || caseData.getApplicationIsCloaked().equals(YES));
    }

    public static boolean isGeneralAppConsentOrder(GeneralApplicationCaseData  caseData) {
        return Objects.nonNull(caseData.getGeneralAppConsentOrder());
    }

    private static boolean isListForHearing(GeneralApplicationCaseData  caseData) {
        var decision = Optional.ofNullable(caseData.getJudicialDecision())
            .map(GAJudicialDecision::getDecision).orElse(null);
        return
            isJudicialDecisionEvent(caseData)
            && (decision != null)
            && caseData.getJudicialDecision().getDecision()
                .equals(GAJudgeDecisionOption.LIST_FOR_A_HEARING);
    }

    private static boolean isFreeFormOrder(GeneralApplicationCaseData  caseData) {
        var decision = Optional.ofNullable(caseData.getJudicialDecision())
            .map(GAJudicialDecision::getDecision).orElse(null);
        return
            isJudicialDecisionEvent(caseData)
                && (decision != null)
                && caseData.getJudicialDecision().getDecision()
                .equals(GAJudgeDecisionOption.FREE_FORM_ORDER);
    }

    private static boolean isJudicialDismissal(GeneralApplicationCaseData  caseData) {
        var judicialDecision = Optional.ofNullable(caseData.getJudicialDecisionMakeOrder())
            .map(GAJudicialMakeAnOrder::getMakeAnOrder).orElse(null);
        return
            isJudicialDecisionEvent(caseData)
            && Objects.nonNull(judicialDecision)
            && caseData.getJudicialDecisionMakeOrder().getMakeAnOrder()
            .equals(GAJudgeMakeAnOrderOption.DISMISS_THE_APPLICATION);
    }

    private static boolean isJudicialApproval(GeneralApplicationCaseData  caseData) {
        var judicialDecision = Optional.ofNullable(caseData.getJudicialDecisionMakeOrder())
            .map(GAJudicialMakeAnOrder::getMakeAnOrder).orElse(null);
        return
            isJudicialDecisionEvent(caseData)
                && Objects.nonNull(judicialDecision)
                && caseData.getJudicialDecisionMakeOrder().getMakeAnOrder()
                .equals(GAJudgeMakeAnOrderOption.APPROVE_OR_EDIT);
    }

    private static boolean isDirectionOrder(GeneralApplicationCaseData  caseData) {
        var judicialDecision = Optional.ofNullable(caseData.getJudicialDecisionMakeOrder())
            .map(GAJudicialMakeAnOrder::getMakeAnOrder).orElse(null);
        return
            isJudicialDecisionEvent(caseData)
            && Objects.nonNull(judicialDecision)
            && caseData.getJudicialDecisionMakeOrder().getMakeAnOrder()
                .equals(GAJudgeMakeAnOrderOption.GIVE_DIRECTIONS_WITHOUT_HEARING);
    }

    private static boolean isRequestForInformation(GeneralApplicationCaseData  caseData) {
        return
            isJudicialDecisionEvent(caseData)
                && caseData.getJudicialDecision()
                .getDecision().equals(REQUEST_MORE_INFO);
    }

    private static boolean isJudicialDecisionEvent(GeneralApplicationCaseData  caseData) {
        var judicialDecision = Optional.ofNullable(caseData.getBusinessProcess())
            .map(BusinessProcess::getCamundaEvent).orElse(null);
        return
            Objects.nonNull(judicialDecision)
            && (caseData.getBusinessProcess().getCamundaEvent().equals(JUDGES_DECISION)
                || caseData.getBusinessProcess().getCamundaEvent().equals(UPLOAD_TRANSLATED_JUDGES_DECISION));
    }

    private static boolean isApplicantPresent(GASolicitorDetailsGAspec gaSolicitorDetailsGAspec) {
        if (gaSolicitorDetailsGAspec != null && gaSolicitorDetailsGAspec.getEmail() != null) {
            return StringUtils.isNotEmpty(gaSolicitorDetailsGAspec.getEmail());
        }
        return false;
    }

    private static boolean isAppWrittenRepresentationOfGivenType(GeneralApplicationCaseData  caseData,
                                                                 GAJudgeWrittenRepresentationsOptions
                                                                             gaJudgeWrittenRepresentationsOptions) {

        return caseData.getJudicialDecisionMakeAnOrderForWrittenRepresentations() != null
            && caseData.getJudicialDecisionMakeAnOrderForWrittenRepresentations()
            .getWrittenOption().equals(gaJudgeWrittenRepresentationsOptions);
    }

    public static boolean isNotificationCriteriaSatisfied(GeneralApplicationCaseData  caseData) {

        if (!CollectionUtils.isEmpty(caseData.getGeneralAppRespondentSolicitors())) {

            var recipient = caseData.getGeneralAppRespondentSolicitors().get(0).getValue().getEmail();
            return isWithNotice(caseData)
                && isNonUrgent(caseData)
                && !(StringUtils.isEmpty(recipient));
        }
        return false;
    }

    public static boolean isUrgentApplnNotificationCriteriaSatisfied(GeneralApplicationCaseData  caseData) {

        if (!CollectionUtils.isEmpty(caseData.getGeneralAppRespondentSolicitors())) {

            var recipient = caseData.getGeneralAppRespondentSolicitors().get(0).getValue().getEmail();
            return isWithNotice(caseData)
                && !isNonUrgent(caseData)
                && !(StringUtils.isEmpty(recipient));
        }
        return false;
    }

    public static boolean isWithNotice(GeneralApplicationCaseData  caseData) {
        // Check if the judge uncloaks the application, in addition
        return (caseData.getApplicationIsUncloakedOnce() != null
            && caseData.getApplicationIsUncloakedOnce().equals(YES))
            || (caseData.getApplicationIsCloaked() != null
            && caseData.getApplicationIsCloaked().equals(NO))
            || (caseData.getGeneralAppInformOtherParty() != null
                && YES.equals(caseData.getGeneralAppInformOtherParty().getIsWithNotice()));
    }

    /**
     * Whether the respondent must not be told the application exists.
     *
     * <p>A without notice application is secret from the respondent until something uncloaks it.
     * Three routes out of that state were found by reading the existing code, and each must be
     * honoured or a party is either told about an application they should not know about, or not
     * told about one they should. Whether these are all of them has not been confirmed with the
     * business:</p>
     *
     * <ul>
     *   <li>the judge uncloaks it, which {@link #isWithNotice} reads from
     *       {@code applicationIsUncloakedOnce} and {@code applicationIsCloaked}</li>
     *   <li>the judge directs it be served and the applicant owes the balance fee, which is the
     *       {@code APPLICATION_ADD_PAYMENT} state. The respondent is notified at this point, with
     *       the uncloak template</li>
     *   <li>that balance fee has been paid, leaving {@code additionalPaymentDetails} populated</li>
     * </ul>
     *
     * <p>See DTSCCI-7412. Before that, the respondent was emailed about cloaked applications,
     * including the notice of hearing, while being unable to open the application itself.</p>
     */
    public static boolean isCloakedFromRespondent(GeneralApplicationCaseData caseData) {
        // An absent declaration is not a without notice application. Consent and agreed
        // applications never answer the question, and applicantOnly requires the field to be
        // present for the same reason, so absence must not be read as secrecy.
        boolean declaredWithoutNotice = caseData.getGeneralAppInformOtherParty() != null
            && caseData.getGeneralAppInformOtherParty().getIsWithNotice() == NO;

        return declaredWithoutNotice
            && !isWithNotice(caseData)
            && caseData.getCcdState() != APPLICATION_ADD_PAYMENT
            && (caseData.getGeneralAppPBADetails() == null
                || caseData.getGeneralAppPBADetails().getAdditionalPaymentDetails() == null);
    }

    public static boolean isNonUrgent(GeneralApplicationCaseData  caseData) {
        return caseData.getGeneralAppUrgencyRequirement() != null
            && caseData.getGeneralAppUrgencyRequirement()
                .getGeneralAppUrgency() == NO;
    }

    public static boolean isUrgent(GeneralApplicationCaseData caseData) {
        return caseData.getGeneralAppUrgencyRequirement() != null
            && caseData.getGeneralAppUrgencyRequirement()
            .getGeneralAppUrgency() == YES;
    }
}
