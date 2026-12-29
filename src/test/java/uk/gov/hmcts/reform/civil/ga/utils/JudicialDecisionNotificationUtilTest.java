package uk.gov.hmcts.reform.civil.ga.utils;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.ga.enums.dq.GAJudgeMakeAnOrderOption;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GAJudicialMakeAnOrder;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.model.genapplication.GASolicitorDetailsGAspec;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.model.genapplication.GAInformOtherParty;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GeneralApplicationPbaDetails;
import uk.gov.hmcts.reform.civil.model.PaymentDetails;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.reform.civil.ga.utils.JudicialDecisionNotificationUtil.isCloakedFromRespondent;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.ga.utils.NotificationCriterion.JUDGE_DISMISSED_APPLICATION;
import static uk.gov.hmcts.reform.civil.utils.ElementUtils.element;

class JudicialDecisionNotificationUtilTest {

    @Test
    void shouldGetJudicialDismissalNotificationCriterion() {
        GeneralApplicationCaseData caseData = new GeneralApplicationCaseData()
            .judicialDecisionMakeOrder(new GAJudicialMakeAnOrder().setMakeAnOrder(GAJudgeMakeAnOrderOption.DISMISS_THE_APPLICATION))
            .businessProcess(BusinessProcess.ready(CaseEvent.MAKE_DECISION))
            .build();

        NotificationCriterion notificationCriterion = JudicialDecisionNotificationUtil.notificationCriterion(caseData);

        assertThat(notificationCriterion).isEqualTo(JUDGE_DISMISSED_APPLICATION);
    }

    @Test
    void shouldGetJudicialDismissalNotificationCriterionAfterTranslationUpload() {
        GeneralApplicationCaseData caseData = new GeneralApplicationCaseData()
            .judicialDecisionMakeOrder(new GAJudicialMakeAnOrder().setMakeAnOrder(GAJudgeMakeAnOrderOption.DISMISS_THE_APPLICATION))
            .businessProcess(BusinessProcess.ready(CaseEvent.UPLOAD_TRANSLATED_DOCUMENT_JUDGE_DECISION))
            .build();

        NotificationCriterion notificationCriterion = JudicialDecisionNotificationUtil.notificationCriterion(caseData);

        assertThat(notificationCriterion).isEqualTo(JUDGE_DISMISSED_APPLICATION);
    }

    @Test
    void areRespondentSolicitorsPresent_shouldNotThrowNPE_whenEmailIsNull() {
        GeneralApplicationCaseData caseData = new GeneralApplicationCaseData()
            .generalAppRespondentSolicitors(List.of(
                element(new GASolicitorDetailsGAspec().setEmail(null))
            ))
            .build();

        boolean result = JudicialDecisionNotificationUtil.areRespondentSolicitorsPresent(caseData);

        assertThat(result).isFalse();
    }

    @Test
    void areRespondentSolicitorsPresent_shouldReturnTrue_whenEmailIsPresent() {
        GeneralApplicationCaseData caseData = new GeneralApplicationCaseData()
            .generalAppRespondentSolicitors(List.of(
                element(new GASolicitorDetailsGAspec().setEmail("solicitor@example.com"))
            ))
            .build();

        boolean result = JudicialDecisionNotificationUtil.areRespondentSolicitorsPresent(caseData);

        assertThat(result).isTrue();
    }

    @Test
    void areRespondentSolicitorsPresent_shouldReturnFalse_whenEmailIsEmpty() {
        GeneralApplicationCaseData caseData = new GeneralApplicationCaseData()
            .generalAppRespondentSolicitors(List.of(
                element(new GASolicitorDetailsGAspec().setEmail("")),
                element(new GASolicitorDetailsGAspec().setEmail(" "))
            ))
            .build();

        boolean result = JudicialDecisionNotificationUtil.areRespondentSolicitorsPresent(caseData);

        assertThat(result).isFalse();
    }

    /**
     * A without notice application is secret from the respondent until something uncloaks it, and
     * getting this wrong is invisible: the respondent is simply emailed about an application they
     * cannot open. See DTSCCI-7412.
     */
    @Test
    void isCloakedFromRespondentWhenWithoutNoticeAndNothingHasUncloakedIt() {
        assertThat(isCloakedFromRespondent(withoutNotice().build())).isTrue();
    }

    @Test
    void isNotCloakedWhenTheApplicationWasAlwaysWithNotice() {
        assertThat(isCloakedFromRespondent(withoutNotice()
            .generalAppInformOtherParty(new GAInformOtherParty().setIsWithNotice(YES))
            .build())).isFalse();
    }

    @Test
    void isNotCloakedOnceTheJudgeHasUncloakedIt() {
        assertThat(isCloakedFromRespondent(withoutNotice()
            .applicationIsUncloakedOnce(YES)
            .build())).isFalse();
        assertThat(isCloakedFromRespondent(withoutNotice()
            .applicationIsCloaked(NO)
            .build())).isFalse();
    }

    @Test
    void isNotCloakedWhileTheApplicantOwesTheBalanceFee() {
        // APPLICATION_ADD_PAYMENT is the judge having directed service, so the respondent is told.
        assertThat(isCloakedFromRespondent(withoutNotice()
            .ccdState(CaseState.APPLICATION_ADD_PAYMENT)
            .build())).isFalse();
    }

    @Test
    void isNotCloakedOnceTheBalanceFeeHasBeenPaid() {
        assertThat(isCloakedFromRespondent(withoutNotice()
            .generalAppPBADetails(new GeneralApplicationPbaDetails()
                .setAdditionalPaymentDetails(new PaymentDetails()))
            .build())).isFalse();
    }

    @Test
    void isNotCloakedWhenNoNoticeDeclarationWasEverMade() {
        // Consent and agreed applications never answer the question, so absence is not secrecy.
        assertThat(isCloakedFromRespondent(withoutNotice()
            .generalAppInformOtherParty(null)
            .build())).isFalse();
    }

    private GeneralApplicationCaseData withoutNotice() {
        return new GeneralApplicationCaseData()
            .ccdCaseReference(2000L)
            .ccdState(CaseState.LISTING_FOR_A_HEARING)
            .generalAppInformOtherParty(new GAInformOtherParty().setIsWithNotice(NO))
            .generalAppPBADetails(new GeneralApplicationPbaDetails());
    }
}
