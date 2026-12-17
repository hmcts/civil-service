package uk.gov.hmcts.reform.civil.handler.callback.user;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jackson2.autoconfigure.Jackson2AutoConfiguration;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.SubmittedCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.callback.CallbackType;
import uk.gov.hmcts.reform.civil.config.ExitSurveyConfiguration;
import uk.gov.hmcts.reform.civil.enums.ResponseIntention;
import uk.gov.hmcts.reform.civil.handler.callback.BaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.SolicitorReferences;
import uk.gov.hmcts.reform.civil.sampledata.AddressBuilder;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.sampledata.PartyBuilder;
import uk.gov.hmcts.reform.civil.service.CoreCaseUserService;
import uk.gov.hmcts.reform.civil.service.DeadlinesCalculator;
import uk.gov.hmcts.reform.civil.service.ExitSurveyContentService;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.civil.service.Time;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.reform.civil.service.flowstate.SimpleStateFlowEngine;
import uk.gov.hmcts.reform.civil.service.flowstate.TransitionsTestConfiguration;
import uk.gov.hmcts.reform.civil.stateflow.simplegrammar.SimpleStateFlowBuilder;
import uk.gov.hmcts.reform.civil.utils.AssignCategoryId;
import uk.gov.hmcts.reform.civil.validation.DateOfBirthValidator;
import uk.gov.hmcts.reform.idam.client.models.UserInfo;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static java.lang.String.format;
import static java.time.format.DateTimeFormatter.ISO_DATE_TIME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_START;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.MID;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.ACKNOWLEDGE_CLAIM;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.RESPONDENTSOLICITORONE;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.RESPONDENTSOLICITORTWO;
import static uk.gov.hmcts.reform.civil.enums.ResponseIntention.FULL_DEFENCE;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;
import static uk.gov.hmcts.reform.civil.helpers.DateFormatHelper.DATE_TIME_AT;
import static uk.gov.hmcts.reform.civil.helpers.DateFormatHelper.formatLocalDateTime;
import static uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder.RESPONSE_DEADLINE;

@ExtendWith(SpringExtension.class)
@SpringBootTest(classes = {
    AcknowledgeClaimCallbackHandler.class,
    ExitSurveyConfiguration.class,
    ExitSurveyContentService.class,
    Jackson2AutoConfiguration.class,
    ValidationAutoConfiguration.class,
    DateOfBirthValidator.class,
    CaseDetailsConverter.class,
    SimpleStateFlowEngine.class,
    SimpleStateFlowBuilder.class,
    TransitionsTestConfiguration.class,
    FeatureToggleService.class,
    AssignCategoryId.class
})
class AcknowledgeClaimCallbackHandlerTest extends BaseCallbackHandlerTest {

    @MockitoBean
    private DeadlinesCalculator deadlinesCalculator;

    @MockitoBean
    private Time time;

    @Autowired
    private AcknowledgeClaimCallbackHandler handler;

    @Autowired
    private ExitSurveyContentService exitSurveyContentService;

    @Autowired
    private UserService userService;

    @MockitoBean
    private FeatureToggleService featureToggleService;

    @MockitoBean
    private CoreCaseUserService coreCaseUserService;

    @Nested
    class AboutToStartCallback {

        private void stubUserRoles(boolean respondentSolicitorOne, boolean respondentSolicitorTwo) {
            when(userService.getUserInfo(anyString())).thenReturn(UserInfo.builder().uid("uid").build());
            when(coreCaseUserService.userHasCaseRole(any(), any(), eq(RESPONDENTSOLICITORONE)))
                .thenReturn(respondentSolicitorOne);
            when(coreCaseUserService.userHasCaseRole(any(), any(), eq(RESPONDENTSOLICITORTWO)))
                .thenReturn(respondentSolicitorTwo);
        }

        @Test
        void shouldPopulateRespondentCopies_WhenAboutToStartIsInvoked() {
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimDetailsNotified()
                .respondent2(new PartyBuilder().individual().build())
                .build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);

            assertThat(response.getErrors()).isNull();
            assertThat(response.getData())
                .containsEntry("respondent1Copy", response.getData().get("respondent1"));
            assertThat(response.getData())
                .containsEntry("respondent2Copy", response.getData().get("respondent2"));
        }

        @Test
        void shouldReturnError_whenRespondentRespondsAgain1v2SameLegalRep() {
            CaseData caseData = CaseDataBuilder.builder()
                .atStateNotificationAcknowledged()
                .respondent2(new PartyBuilder().individual().build())
                .addRespondent2(YES)
                .respondent2SameLegalRepresentative(YES)
                .build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);

            assertThat(response.getErrors()).containsExactly("Defendant acknowledgement has already been recorded");
        }

        @Test
        void shouldReturnError_whenRespondentRespondsAgain1v2DifferentLegalRep() {
            stubUserRoles(true, false);
            CaseData caseData = CaseDataBuilder.builder()
                .atStateNotificationAcknowledged()
                .respondent2(new PartyBuilder().individual().build())
                .addRespondent2(YES)
                .respondent2SameLegalRepresentative(NO)
                .respondent2Represented(YES)
                .respondent2OrgRegistered(YES)
                .build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);

            assertThat(response.getErrors()).containsExactly("Defendant acknowledgement has already been recorded");
        }

        @Test
        void shouldNotError_WhenNoRespondent2() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);

            assertThat(response.getErrors()).isNull();
            assertThat(response.getData())
                .containsEntry("respondent1Copy", response.getData().get("respondent1"));
            assertThat(response.getData().get("respondent2Copy")).isNull();
        }

        @Test
        void shouldReturnError_whenRespondent2RespondsAgain1v2DifferentLegalRep() {
            stubUserRoles(false, true);
            CaseData caseData = CaseDataBuilder.builder()
                .atStateNotificationAcknowledgedRespondent2()
                .respondent2OrgRegistered(YES)
                .respondent2Represented(YES)
                .respondent2SameLegalRepresentative(NO)
                .build();

            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);

            assertThat(response.getErrors()).containsExactly("Defendant acknowledgement has already been recorded");
        }

        @Test
        void shouldSetIsRespondent1ToNo_whenSolicitorRepresentsRespondent2Only() {
            stubUserRoles(false, true);
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimDetailsNotified_1v2_andNotifyBothSolicitors()
                .respondent2OrgRegistered(YES)
                .respondent2Represented(YES)
                .respondent2SameLegalRepresentative(NO)
                .build();

            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);

            assertThat(response.getErrors()).isNull();
            assertThat(response.getData()).containsEntry("isRespondent1", "No");
        }

        @Test
        void shouldSetIsRespondent1ToNo_whenRespondent1IsLipAndSolicitorRepresentsRespondent2Only() {
            stubUserRoles(false, true);
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimDetailsNotified_1v2_1Lip_1Lr()
                .respondent1Represented(NO)
                .respondent2Represented(YES)
                .respondent2OrgRegistered(YES)
                .respondent2SameLegalRepresentative(NO)
                .build();

            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);

            assertThat(response.getErrors()).isNull();
            assertThat(response.getData()).containsEntry("isRespondent1", "No");
        }

        @Test
        void shouldNotReturnError_whenRespondent1AcknowledgeDateIsMissing() {
            stubUserRoles(true, false);
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimDetailsNotified_1v2_andNotifyBothSolicitors()
                .respondent2OrgRegistered(YES)
                .respondent2Represented(YES)
                .respondent2SameLegalRepresentative(NO)
                .build();

            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);

            assertThat(response.getErrors()).isNull();
            assertThat(response.getData()).containsEntry("isRespondent1", "Yes");
        }

        @Test
        void shouldNotReturnError_whenMultiPartyScenarioIsTwoVOneAndNoAcknowledgementExists() {
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimDetailsNotified()
                .addApplicant2(YES)
                .applicant2(new PartyBuilder().individual().build())
                .addRespondent2(NO)
                .build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);

            assertThat(response.getErrors()).isNull();
            assertThat(response.getData()).containsEntry("isRespondent1", "Yes");
        }

    }

    @Nested
    class MidEventConfirmDetailsCallback {

        private static final String PAGE_ID = "confirm-details";

        @Test
        void shouldReturnError_whenIndividualDateOfBirthIsInTheFuture() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .respondent1(new PartyBuilder().individual()
                    .individualDateOfBirth(LocalDate.now().plusDays(1))
                    .build())
                .build();
            CallbackParams params = callbackParamsOf(caseData, MID, PAGE_ID);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).containsExactly("The date entered cannot be in the future");
        }

        @Test
        void shouldReturnNoErrorsWhenRespondentsAreNull() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .respondent1(new PartyBuilder().individual()
                                 .build())
                .respondent2(new PartyBuilder().individual()
                                 .build())
                .build();
            CallbackParams params = callbackParamsOf(caseData, MID, PAGE_ID);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            assertThat(response.getErrors()).isEmpty();
        }

        @Test
        void shouldReturnError_whenSoleTraderDateOfBirthIsInTheFuture() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .respondent1(new PartyBuilder().soleTrader()
                    .soleTraderDateOfBirth(LocalDate.now().plusDays(1))
                    .build())
                .build();
            CallbackParams params = callbackParamsOf(caseData, MID, PAGE_ID);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).containsExactly("The date entered cannot be in the future");
        }

        @Test
        void shouldReturnNoError_whenIndividualDateOfBirthIsInThePast() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .respondent1(new PartyBuilder().individual()
                    .individualDateOfBirth(LocalDate.now().minusYears(1))
                    .build())
                .build();
            CallbackParams params = callbackParamsOf(caseData, MID, PAGE_ID);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).isEmpty();
        }

        @Test
        void shouldReturnNoError_whenSoleTraderDateOfBirthIsInThePast() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .respondent1(new PartyBuilder().soleTrader()
                    .soleTraderDateOfBirth(LocalDate.now().minusYears(1))
                    .build())
                .build();
            CallbackParams params = callbackParamsOf(caseData, MID, PAGE_ID);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).isEmpty();
        }
    }

    @Nested
    class MidEventSolicitorReferenceCallback {

        private static final String PAGE_ID = "solicitor-reference";

        @Test
        void shouldPopulateSolicitorReferenceCopy_whenMidSolicitorReferenceIsInvoked() {
            SolicitorReferences solicitorReferences = new SolicitorReferences()
                .setApplicantSolicitor1Reference("app-ref")
                .setRespondentSolicitor1Reference("resp1-ref")
                .setRespondentSolicitor2Reference("resp2-ref");
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimDetailsNotified()
                .build();
            caseData.setSolicitorReferences(solicitorReferences);
            CallbackParams params = callbackParamsOf(caseData, MID, PAGE_ID);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).isNull();
            assertThat(response.getData())
                .containsEntry("solicitorReferencesCopy", response.getData().get("solicitorReferences"));
        }
    }

    @Nested
    class AboutToSubmitCallback {
        private LocalDateTime newDeadline;
        private LocalDateTime nextDeadline;
        private LocalDateTime acknowledgementDate;

        private void stubCaseRoles(boolean respondentSolicitorOne, boolean respondentSolicitorTwo) {
            when(coreCaseUserService.userHasCaseRole(any(), any(), eq(RESPONDENTSOLICITORONE)))
                .thenReturn(respondentSolicitorOne);
            when(coreCaseUserService.userHasCaseRole(any(), any(), eq(RESPONDENTSOLICITORTWO)))
                .thenReturn(respondentSolicitorTwo);
        }

        @BeforeEach
        void setup() {
            newDeadline = LocalDateTime.now().plusDays(14);
            nextDeadline = LocalDateTime.now().plusDays(7);
            when(deadlinesCalculator.plus14DaysDeadline(any())).thenReturn(newDeadline);
            when(deadlinesCalculator.nextDeadline(any())).thenReturn(nextDeadline);
            acknowledgementDate = LocalDateTime.now();
            when(time.now()).thenReturn(acknowledgementDate);
            when(userService.getUserInfo(anyString())).thenReturn(UserInfo.builder().uid("uid").build());

        }

        @Test
        void shouldNotThrowNPE_whenRespondent2DeadlineIsNull() {
            CaseData caseData = CaseDataBuilder.builder()
                .atStateNotificationAcknowledged()
                .build();
            caseData.setRespondent2ResponseDeadline(null);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            Assertions.assertDoesNotThrow(() -> handler.handle(params));
        }

        @Test
        void shouldNotThrowNPE_whenBothDeadlinesAreNull() {
            CaseData caseData = CaseDataBuilder.builder()
                .atStateNotificationAcknowledged()
                .build();
            caseData.setRespondent1ResponseDeadline(null);
            caseData.setRespondent2ResponseDeadline(null);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            Assertions.assertDoesNotThrow(() -> handler.handle(params));
        }

        @Test
        void shouldNotThrowNPE_whenRespondent1DeadlineIsNull_1v2TwoLegalRep() {
            CaseData caseData = CaseDataBuilder.builder()
                .atStateNotificationAcknowledged()
                .multiPartyClaimTwoDefendantSolicitors()
                .build();
            caseData.setRespondent1ResponseDeadline(null);
            caseData.setRespondent2ResponseDeadline(LocalDateTime.now());
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            Assertions.assertDoesNotThrow(() -> handler.handle(params));
        }

        @Test
        void shouldPopulateRespondent2Flag_WhenInvoked() {
            stubCaseRoles(false, true);
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimDetailsNotified()
                .respondent2ClaimResponseIntentionType(FULL_DEFENCE)
                .respondent2(new PartyBuilder().individual().build())
                .addRespondent2(YES)
                .respondent1Copy(new PartyBuilder().individual().build())
                .build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);
            assertThat(response.getData()).containsEntry("respondent2DocumentGeneration", "userRespondent2");
        }

        @Test
        void shouldNotPopulateRespondent2Flag_WhenInvoked() {
            stubCaseRoles(true, true);
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimDetailsNotified()
                .respondent1ClaimResponseIntentionType(FULL_DEFENCE)
                .respondent2ClaimResponseIntentionType(FULL_DEFENCE)
                .respondent2(new PartyBuilder().individual().build())
                .addRespondent2(YES)
                .respondent2SameLegalRepresentative(YES)
                .respondent1Copy(new PartyBuilder().individual().build())
                .respondent2Copy(new PartyBuilder().individual().build())
                .build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);
            assertThat(response.getData().get("respondent2DocumentGeneration")).isNull();
        }

        @Test
        void shouldNotPopulateRespondent2Flag_WhenInvokedNoUser() {
            stubCaseRoles(false, false);
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimDetailsNotified()
                .respondent1ClaimResponseIntentionType(FULL_DEFENCE)
                .respondent1Copy(new PartyBuilder().individual().build())
                .build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);
            assertThat(response.getData().get("respondent2DocumentGeneration")).isNull();
        }

        @Test
        void shouldCopyRespondentPrimaryAddresses_whenInvoked() {
            CaseData caseData = CaseDataBuilder.builder()
                .atStateRespondentFullDefenceAfterNotificationAcknowledgement()
                .respondent1ClaimResponseIntentionType(FULL_DEFENCE)
                .respondent2ClaimResponseIntentionType(FULL_DEFENCE)
                .respondent2(new PartyBuilder().individual().build())
                .addRespondent2(YES)
                .build();
            String address = "test address";
            var expectedAddress = AddressBuilder.defaults().addressLine1(address).build();
            caseData.getRespondent1().setPrimaryAddress(expectedAddress);
            caseData.setRespondent1Copy(caseData.getRespondent1());
            caseData.getRespondent2().setPrimaryAddress(expectedAddress);
            caseData.setRespondent2Copy(caseData.getRespondent2());
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getData()).doesNotContainKey("respondent1Copy");
            assertThat(response.getData())
                .extracting("respondent1").extracting("primaryAddress").extracting("AddressLine1").isEqualTo(address);
            assertThat(response.getData())
                .extracting("respondent2").extracting("primaryAddress").extracting("AddressLine1").isEqualTo(address);
        }

        @Test
        void shouldSetNewResponseDeadlineAndUpdateBusinessProcess_whenInvokedFor1v1() {

            CaseData caseData = CaseDataBuilder.builder().atStateNotificationAcknowledged().build();
            caseData.setRespondent1Copy(new PartyBuilder().individual().build());
            caseData.setAddApplicant2(NO);
            caseData.setAddRespondent2(NO);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getData())
                .extracting("businessProcess")
                .extracting("camundaEvent")
                .isEqualTo(ACKNOWLEDGE_CLAIM.name());

            assertThat(response.getData())
                .extracting("businessProcess")
                .extracting("status")
                .isEqualTo("READY");

            assertThat(response.getData())
                .containsEntry("respondent1ResponseDeadline", newDeadline.format(ISO_DATE_TIME))
                .containsEntry("respondent1AcknowledgeNotificationDate", acknowledgementDate.format(ISO_DATE_TIME));

            assertThat(response.getData())
                .extracting("nextDeadline").isEqualTo(newDeadline.toLocalDate().toString());
        }

        @Test
        void shouldSetNewResponseDeadlineAndUpdateBusinessProcess_whenInvokedFor2v1() {
            CaseData caseData = CaseDataBuilder.builder().atStateNotificationAcknowledged().build();
            caseData.setRespondent1Copy(new PartyBuilder().individual().build());
            caseData.setAddApplicant2(YES);
            caseData.setApplicant2(new PartyBuilder().individual().build());
            caseData.setRespondent1ClaimResponseIntentionTypeApplicant2(FULL_DEFENCE);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getData())
                .extracting("businessProcess")
                .extracting("camundaEvent")
                .isEqualTo(ACKNOWLEDGE_CLAIM.name());

            assertThat(response.getData())
                .extracting("businessProcess")
                .extracting("status")
                .isEqualTo("READY");

            assertThat(response.getData())
                .containsEntry("respondent1ResponseDeadline", newDeadline.format(ISO_DATE_TIME))
                .containsEntry("respondent1AcknowledgeNotificationDate", acknowledgementDate.format(ISO_DATE_TIME));

            assertThat(response.getData())
                .extracting("nextDeadline").isEqualTo(newDeadline.toLocalDate().toString());
        }

        @Test
        void shouldSetNewResponseDeadlineAndUpdateBusinessProcess_whenInvokedFor1V2DiffSolicitor1() {
            when(coreCaseUserService.userHasCaseRole(any(), any(), eq(RESPONDENTSOLICITORONE))).thenReturn(true);
            CaseData caseData = CaseDataBuilder.builder()
                .atStateNotificationAcknowledged()
                .respondent1Copy(new PartyBuilder().individual().build())
                .respondent2Copy(new PartyBuilder().individual().build())
                .multiPartyClaimTwoDefendantSolicitors().build();

            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getData())
                .extracting("businessProcess")
                .extracting("camundaEvent")
                .isEqualTo(ACKNOWLEDGE_CLAIM.name());

            assertThat(response.getData())
                .extracting("businessProcess")
                .extracting("status")
                .isEqualTo("READY");

            assertThat(response.getData())
                .containsEntry("respondent1ResponseDeadline", newDeadline.format(ISO_DATE_TIME))
                .containsEntry("respondent1AcknowledgeNotificationDate", acknowledgementDate.format(ISO_DATE_TIME));

            assertThat(response.getData())
                .extracting("nextDeadline").isEqualTo(nextDeadline.toLocalDate().toString());
        }

        @Test
        void shouldSetNewResponseDeadlineAndUpdateBusinessProcess_whenInvokedFor1V2SameSolicitor() {
            when(coreCaseUserService.userHasCaseRole(any(), any(), eq(RESPONDENTSOLICITORONE))).thenReturn(true);
            CaseData caseData = CaseDataBuilder.builder()
                .atStateNotificationAcknowledged1v2SameSolicitor()
                .addRespondent2(YES)
                .respondent2(new PartyBuilder().individual().build())
                .respondent1Copy(new PartyBuilder().individual().build())
                .respondent2Copy(new PartyBuilder().individual().build())
                .respondent2SameLegalRepresentative(YES)
                .build();

            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getData())
                .extracting("businessProcess")
                .extracting("camundaEvent")
                .isEqualTo(ACKNOWLEDGE_CLAIM.name());

            assertThat(response.getData())
                .extracting("businessProcess")
                .extracting("status")
                .isEqualTo("READY");

            assertThat(response.getData())
                .containsEntry("respondent1ResponseDeadline", newDeadline.format(ISO_DATE_TIME))
                .containsEntry("respondent2ResponseDeadline", newDeadline.format(ISO_DATE_TIME))
                .containsEntry("respondent1AcknowledgeNotificationDate", acknowledgementDate.format(ISO_DATE_TIME))
                .containsEntry("respondent2AcknowledgeNotificationDate", acknowledgementDate.format(ISO_DATE_TIME));

            assertThat(response.getData())
                .extracting("nextDeadline").isEqualTo(newDeadline.toLocalDate().toString());
        }

        @Test
        void shouldSetNewResponseDeadlineAndUpdateBusinessProcess_whenInvokedFor1V2DiffSolicitor2() {
            when(coreCaseUserService.userHasCaseRole(any(), any(), eq(RESPONDENTSOLICITORTWO))).thenReturn(true);
            CaseData caseData = CaseDataBuilder.builder()
                .atStateNotificationAcknowledgedRespondent2()
                .addRespondent2(YES)
                .respondent2SameLegalRepresentative(NO)
                .respondent2Represented(YES)
                .respondent2(new PartyBuilder().individual().build())
                .respondent1Copy(new PartyBuilder().individual().build())
                .respondent2Copy(new PartyBuilder().individual().build())
                .build();

            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getData())
                .extracting("businessProcess")
                .extracting("camundaEvent")
                .isEqualTo(ACKNOWLEDGE_CLAIM.name());

            assertThat(response.getData())
                .extracting("businessProcess")
                .extracting("status")
                .isEqualTo("READY");

            assertThat(response.getData())
                .containsEntry("respondent2ResponseDeadline", newDeadline.format(ISO_DATE_TIME))
                .containsEntry("respondent2AcknowledgeNotificationDate", acknowledgementDate.format(ISO_DATE_TIME));

            assertThat(response.getData())
                .extracting("nextDeadline").isEqualTo(nextDeadline.toLocalDate().toString());
        }

        @Test
        void shouldSetRespondent2AcknowledgementDetails_whenRespondent1IsLipAndSolicitorRepresentsRespondent2Only() {
            stubCaseRoles(false, true);
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimDetailsNotified_1v2_1Lip_1Lr()
                .respondent2ClaimResponseIntentionType(FULL_DEFENCE)
                .respondent1Represented(NO)
                .respondent2Represented(YES)
                .respondent2OrgRegistered(YES)
                .respondent2SameLegalRepresentative(NO)
                .respondent1Copy(new PartyBuilder().individual().build())
                .respondent2Copy(new PartyBuilder().individual().build())
                .respondent2ResponseDeadline(LocalDateTime.now())
                .build();

            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getData())
                .containsEntry("respondent2DocumentGeneration", "userRespondent2")
                .containsEntry("respondent2ResponseDeadline", newDeadline.format(ISO_DATE_TIME))
                .containsEntry("respondent2AcknowledgeNotificationDate", acknowledgementDate.format(ISO_DATE_TIME));
            assertThat(response.getData()).doesNotContainKey("respondent1AcknowledgeNotificationDate");
        }

        @Test
        void shouldSetNewResponseDeadlineForRespondent2WithoutCopy_whenInvokedFor1V2DiffSolicitor2() {
            when(coreCaseUserService.userHasCaseRole(any(), any(), eq(RESPONDENTSOLICITORTWO))).thenReturn(true);
            CaseData caseData = CaseDataBuilder.builder()
                .atStateNotificationAcknowledgedRespondent2()
                .addRespondent2(YES)
                .respondent2SameLegalRepresentative(NO)
                .respondent2Represented(YES)
                .respondent2(new PartyBuilder().individual().build())
                .respondent1Copy(new PartyBuilder().individual().build())
                .build();

            String respondent2Address = "respondent2 address";
            caseData.getRespondent2().setPrimaryAddress(AddressBuilder.defaults().addressLine1(respondent2Address).build());
            SolicitorReferences solicitorReferencesCopy = new SolicitorReferences();
            solicitorReferencesCopy.setRespondentSolicitor1Reference("abc");
            caseData.setSolicitorReferencesCopy(solicitorReferencesCopy);

            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getData())
                .containsEntry("respondent2ResponseDeadline", newDeadline.format(ISO_DATE_TIME))
                .containsEntry("respondent2AcknowledgeNotificationDate", acknowledgementDate.format(ISO_DATE_TIME));
            assertThat(response.getData())
                .extracting("respondent2").extracting("primaryAddress").extracting("AddressLine1")
                .isEqualTo(respondent2Address);
            assertThat(response.getData())
                .extracting("caseListDisplayDefendantSolicitorReferences").isEqualTo("abc, 01234");
        }

        @Test
        void shouldSetCaseListDisplayDefendantSolicitorReferences() {
            CaseData caseData = CaseDataBuilder.builder()
                .atStateNotificationAcknowledged()
                .respondent1Copy(new PartyBuilder().individual().build())
                .respondent2Copy(new PartyBuilder().individual().build())
                .multiPartyClaimTwoDefendantSolicitors().build();
            SolicitorReferences solicitorReferencesCopy = new SolicitorReferences();
            solicitorReferencesCopy.setRespondentSolicitor1Reference("abc");
            caseData.setSolicitorReferencesCopy(solicitorReferencesCopy);

            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getData())
                .extracting("caseListDisplayDefendantSolicitorReferences").isEqualTo("abc, 01234");

        }

        @Nested
        class ResponseIntentionValidation {

            private static final String DEFENDANT_ERROR = "Select how the defendant intends to respond to the claim";

            private AboutToStartOrSubmitCallbackResponse submit(CaseData caseData) {
                return (AboutToStartOrSubmitCallbackResponse) handler.handle(callbackParamsOf(caseData, ABOUT_TO_SUBMIT));
            }

            private void assertRejected(AboutToStartOrSubmitCallbackResponse response, String... errors) {
                assertThat(response.getErrors()).containsExactly(errors);
                assertThat(response.getData()).isNull();
            }

            private CaseData oneVTwoDifferentSolicitors(ResponseIntention respondent1, ResponseIntention respondent2) {
                CaseData caseData = CaseDataBuilder.builder()
                    .atStateNotificationAcknowledged()
                    .respondent1Copy(new PartyBuilder().individual().build())
                    .respondent2Copy(new PartyBuilder().individual().build())
                    .multiPartyClaimTwoDefendantSolicitors()
                    .build();
                caseData.setRespondent1ClaimResponseIntentionType(respondent1);
                caseData.setRespondent2ClaimResponseIntentionType(respondent2);
                return caseData;
            }

            @Test
            void shouldReturnError_whenIntentionMissingFor1v1() {
                CaseData caseData = CaseDataBuilder.builder().atStateNotificationAcknowledged().build();
                caseData.setRespondent1ClaimResponseIntentionType(null);

                assertRejected(submit(caseData), DEFENDANT_ERROR);
            }

            @Test
            void shouldReturnError_whenIntentionAgainstClaimant2MissingFor2v1() {
                CaseData caseData = CaseDataBuilder.builder().atStateNotificationAcknowledged().build();
                caseData.setAddApplicant2(YES);
                caseData.setApplicant2(new PartyBuilder().individual().build());

                assertRejected(submit(caseData), DEFENDANT_ERROR + " against Claimant 2");
            }

            @Test
            void shouldReturnErrorForEachMissingIntention_whenBothMissingFor2v1() {
                CaseData caseData = CaseDataBuilder.builder().atStateNotificationAcknowledged().build();
                caseData.setAddApplicant2(YES);
                caseData.setApplicant2(new PartyBuilder().individual().build());
                caseData.setRespondent1ClaimResponseIntentionType(null);

                assertRejected(submit(caseData),
                               DEFENDANT_ERROR + " against Claimant 1",
                               DEFENDANT_ERROR + " against Claimant 2");
            }

            @Test
            void shouldReturnError_whenDefendant2IntentionMissingFor1v2SameSolicitor() {
                stubCaseRoles(true, false);
                CaseData caseData = CaseDataBuilder.builder()
                    .atStateNotificationAcknowledged1v2SameSolicitor()
                    .addRespondent2(YES)
                    .respondent2(new PartyBuilder().individual().build())
                    .respondent2SameLegalRepresentative(YES)
                    .build();
                caseData.setRespondent2ClaimResponseIntentionType(null);

                assertRejected(submit(caseData), "Select how Defendant 2 intends to respond to the claim");
            }

            @Test
            void shouldReturnError_whenRespondent1SolicitorIntentionMissingFor1v2DifferentSolicitors() {
                stubCaseRoles(true, false);

                assertRejected(submit(oneVTwoDifferentSolicitors(null, ResponseIntention.FULL_DEFENCE)),
                               DEFENDANT_ERROR);
            }

            @Test
            void shouldReturnError_whenRespondent2SolicitorIntentionMissingFor1v2DifferentSolicitors() {
                stubCaseRoles(false, true);

                assertRejected(submit(oneVTwoDifferentSolicitors(ResponseIntention.FULL_DEFENCE, null)),
                               DEFENDANT_ERROR);
            }

            @Test
            void shouldNotRequireOtherDefendantsIntention_whenRespondent2SolicitorSubmitsFor1v2DifferentSolicitors() {
                stubCaseRoles(false, true);

                AboutToStartOrSubmitCallbackResponse response =
                    submit(oneVTwoDifferentSolicitors(null, ResponseIntention.FULL_DEFENCE));

                assertThat(response.getErrors()).isNullOrEmpty();
                assertThat(response.getData())
                    .containsEntry("respondent2AcknowledgeNotificationDate", acknowledgementDate.format(ISO_DATE_TIME));
            }

            @Test
            void shouldNotRequireOtherDefendantsIntention_whenRespondent1SolicitorSubmitsFor1v2DifferentSolicitors() {
                stubCaseRoles(true, false);

                AboutToStartOrSubmitCallbackResponse response =
                    submit(oneVTwoDifferentSolicitors(ResponseIntention.FULL_DEFENCE, null));

                assertThat(response.getErrors()).isNullOrEmpty();
                assertThat(response.getData())
                    .containsEntry("respondent1AcknowledgeNotificationDate", acknowledgementDate.format(ISO_DATE_TIME));
            }
        }
    }

    @Nested
    class SubmittedCallback {

        @Test
        void shouldReturnExpectedResponse_whenInvoked() {
            CaseData caseData = CaseDataBuilder.builder().atStateNotificationAcknowledged().build();
            CallbackParams params = callbackParamsOf(caseData, CallbackType.SUBMITTED);

            SubmittedCallbackResponse response = (SubmittedCallbackResponse) handler.handle(params);

            assertThat(response).usingRecursiveComparison().isEqualTo(
                SubmittedCallbackResponse.builder()
                    .confirmationHeader(format("# You have acknowledged the claim%n## Claim number: 000DC001"))
                    .confirmationBody(format(
                        "<br />You need to respond to the claim before %s."
                            + "%n%n[Download the Acknowledgement of Claim form]"
                            + "(/cases/case-details/%s#CaseDocuments)",

                        formatLocalDateTime(RESPONSE_DEADLINE, DATE_TIME_AT), caseData.getCcdCaseReference())
                        + exitSurveyContentService.respondentSurvey())
                    .build());
        }

        @Test
        void shouldReturnExpectedResponse_whenInvokedWithNullDeadline() {
            CaseData caseData = CaseDataBuilder.builder().atStateNotificationAcknowledged().build();
            caseData.setRespondent1ResponseDeadline(null);
            CallbackParams params = callbackParamsOf(caseData, CallbackType.SUBMITTED);

            SubmittedCallbackResponse response = (SubmittedCallbackResponse) handler.handle(params);

            assertThat(response).usingRecursiveComparison().isEqualTo(
                SubmittedCallbackResponse.builder()
                    .confirmationHeader(format("# You have acknowledged the claim%n## Claim number: 000DC001"))
                    .confirmationBody(format(
                        "<br />You need to respond to the claim before %s."
                            + "%n%n[Download the Acknowledgement of Claim form]"
                            + "(/cases/case-details/%s#CaseDocuments)",

                        "N/A", caseData.getCcdCaseReference())
                        + exitSurveyContentService.respondentSurvey())
                    .build());
        }
    }
}
