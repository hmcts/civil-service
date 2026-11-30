package uk.gov.hmcts.reform.civil.handler.callback.user;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.ObjectMapper;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import uk.gov.hmcts.reform.authorisation.generators.AuthTokenGenerator;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.ccd.model.Organisation;
import uk.gov.hmcts.reform.ccd.model.OrganisationPolicy;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.callback.CallbackException;
import uk.gov.hmcts.reform.civil.cas.client.CaseAssignmentApi;
import uk.gov.hmcts.reform.civil.cas.model.DecisionRequest;
import uk.gov.hmcts.reform.civil.enums.CaseRole;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.handler.callback.BaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.ChangeOfRepresentation;
import uk.gov.hmcts.reform.civil.model.common.DynamicList;
import uk.gov.hmcts.reform.civil.model.common.DynamicListElement;
import uk.gov.hmcts.reform.civil.model.IdamUserDetails;
import uk.gov.hmcts.reform.civil.model.noc.ChangeOrganisationRequest;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;

import java.util.HashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CallbackParams.Params.BEARER_TOKEN;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.cfg.DateTimeFeature;

@ExtendWith(MockitoExtension.class)
class ApplyNoticeOfChangeDecisionCallbackHandlerTest extends BaseCallbackHandlerTest {

    @InjectMocks
    private ApplyNoticeOfChangeDecisionCallbackHandler handler;

    @Mock
    private FeatureToggleService featureToggleService;

    @Mock
    private CaseAssignmentApi caseAssignmentApi;

    @Mock
    private AuthTokenGenerator authTokenGenerator;

    private final ObjectMapper mapper = createObjectMapper();

    private static final String CHANGE_ORGANISATION_REQUEST_FIELD = "changeOrganisationRequestField";
    private static final String ORG_ID_FOR_AUTO_APPROVAL = "org id to persist updated change organisation request field";
    private static final String RESPONDENT_ONE_ORG_POLICY = "respondent1OrganisationPolicy";
    private static final String RESPONDENT_TWO_ORG_POLICY = "respondent2OrganisationPolicy";
    private static final String APPLICANT_ONE_ORG_POLICY = "applicant1OrganisationPolicy";
    private static final String NEW_ORG_ID = "new org id";
    private static final String REQUESTER_EMAIL = "requester.email@example.com";

    @BeforeEach
    public void setup() {
        ReflectionTestUtils.setField(handler, "objectMapper", mapper);
    }

    @Nested
    class AboutToSubmitCallback {

        @Nested
        class OneVOne {

            @Test
            void shouldApplyNoticeOfChange_whenInvokedByRespondent1For1v1Represented() {
                executeTest(
                    CaseDataBuilder.builder().atStateClaimIssued()
                        .changeOrganisationRequestField(false, false, "1234", "QWERTY R", REQUESTER_EMAIL)
                        .build(),
                    RESPONDENT_ONE_ORG_POLICY
                );
            }

            @Test
            void shouldApplyNoticeOfChange_whenInvokedByRespondent1For1v1RepresentedOldOrgNullCopyExists() {
                executeTest(
                    CaseDataBuilder.builder().atStateClaimIssued()
                        .changeOrganisationRequestField(false, false, "1234", null, REQUESTER_EMAIL)
                        .build(),
                    RESPONDENT_ONE_ORG_POLICY
                );
            }

            @Test
            void shouldApplyNoticeOfChange_whenInvokedByRespondent1For1v1LiP() {
                CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued1v1LiP()
                    .changeOrganisationRequestField(false, false, "1234", null, REQUESTER_EMAIL)
                    .build().toBuilder().respondent1OrganisationIDCopy(null).build();

                executeTest(caseData, RESPONDENT_ONE_ORG_POLICY, "APPLY_NOC_DECISION_DEFENDANT_LIP");
            }

            @Test
            void shouldApplyNoticeOfChange_whenInvokedByApplicant1() {
                executeTest(
                    CaseDataBuilder.builder().atStateClaimIssued()
                        .changeOrganisationRequestField(true, false, "1234", "QWERTY A", REQUESTER_EMAIL)
                        .build(),
                    APPLICANT_ONE_ORG_POLICY
                );
            }
        }

        @Nested
        class OneVTwo {

            @Test
            void shouldApplyNoticeOfChange_whenInvokedByApplicant1For1v2() {
                executeTest(
                    CaseDataBuilder.builder().atStateClaimIssued()
                        .multiPartyClaimTwoDefendantSolicitors()
                        .changeOrganisationRequestField(true, false, "1234", "QWERTY A", REQUESTER_EMAIL)
                        .build(),
                    APPLICANT_ONE_ORG_POLICY
                );
            }

            @Test
            void shouldApplyNoticeOfChange_whenInvokedByRespondent1For1v2DSRepresented() {
                executeTest(
                    CaseDataBuilder.builder().atStateClaimIssued()
                        .multiPartyClaimTwoDefendantSolicitors()
                        .changeOrganisationRequestField(false, false, "1234", "QWERTY R", REQUESTER_EMAIL)
                        .build(),
                    RESPONDENT_ONE_ORG_POLICY
                );
            }

            @Test
            void shouldApplyNoticeOfChange_whenInvokedByRespondent2For1v2DSRepresented() {
                executeTest(
                    CaseDataBuilder.builder().atStateClaimIssued()
                        .multiPartyClaimTwoDefendantSolicitors()
                        .changeOrganisationRequestField(false, true, "1234", "QWERTY R2", REQUESTER_EMAIL)
                        .build(),
                    RESPONDENT_TWO_ORG_POLICY
                );
            }

            @Test
            void shouldApplyNoticeOfChange_whenInvokedByRespondent1For1v2SSRepresented() {
                executeTest(
                    CaseDataBuilder.builder().atStateClaimIssued()
                        .multiPartyClaimOneDefendantSolicitor()
                        .changeOrganisationRequestField(false, false, "1234", "QWERTY R", REQUESTER_EMAIL)
                        .build(),
                    RESPONDENT_ONE_ORG_POLICY
                );
            }

            @Test
            void shouldApplyNoticeOfChange_whenInvokedByRespondent2For1v2SSRepresented() {
                executeTest(
                    CaseDataBuilder.builder().atStateClaimIssued()
                        .multiPartyClaimOneDefendantSolicitor()
                        .changeOrganisationRequestField(false, true, "1234", "QWERTY R2", REQUESTER_EMAIL)
                        .build(),
                    RESPONDENT_TWO_ORG_POLICY
                );
            }

            @Test
            void shouldApplyNoticeOfChange_whenInvokedByRespondent2For1v2DSOldOrgNullCopyExists() {
                executeTest(
                    CaseDataBuilder.builder().atStateClaimIssued()
                        .multiPartyClaimTwoDefendantSolicitors()
                        .changeOrganisationRequestField(false, true, "1234", null, REQUESTER_EMAIL)
                        .build(),
                    RESPONDENT_TWO_ORG_POLICY
                );
            }

            @Test
            void shouldApplyNoticeOfChange_whenInvokedByRespondent2For1v2DSLiP() {
                CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued1v2Respondent2LiP()
                    .changeOrganisationRequestField(false, true, "1234", null, REQUESTER_EMAIL)
                    .build().toBuilder().respondent2OrganisationIDCopy(null).build();

                executeTest(caseData, RESPONDENT_TWO_ORG_POLICY);
            }
        }

        @Test
        void shouldApplyNoticeOfChange_whenInvokedByApplicant1ForClaimantLip() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued()
                .changeOrganisationRequestField(true, false, "1234", null, REQUESTER_EMAIL)
                .applicant1Represented(YesOrNo.NO)
                .build();

            executeTest(caseData, APPLICANT_ONE_ORG_POLICY, "APPLY_NOC_DECISION_LIP");
        }

        @Test
        void shouldApplyNoticeOfChange_whenInvokedByDefendant1ForDefendantLip() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued()
                .changeOrganisationRequestField(false, false, "1234", null, REQUESTER_EMAIL)
                .applicant1Represented(YesOrNo.NO)
                .respondent1Represented(YesOrNo.NO)
                .build();
            executeTest(caseData, RESPONDENT_ONE_ORG_POLICY, "APPLY_NOC_DECISION_DEFENDANT_LIP");
        }

        @Test
        void shouldThrowCallbackException_whenChangeOrganisationRequestFieldAlreadyRemoved() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued()
                .changeOfRepresentation(false, false, "1234", null, REQUESTER_EMAIL)
                .build();

            CallbackParams params = callbackParamsOf(
                caseData,
                CaseDetails.builder().data(caseData.toMap(mapper)).build(),
                ABOUT_TO_SUBMIT
            );

            assertThatThrownBy(() -> handler.handle(params))
                .isInstanceOf(CallbackException.class)
                .hasMessageContaining("ChangeOrganisationRequest is missing or invalid")
                .hasMessageContaining(String.valueOf(caseData.getCcdCaseReference()));
            verifyNoInteractions(caseAssignmentApi, authTokenGenerator);
        }

        @Test
        void shouldThrowCallbackException_whenChangeOrganisationRequestCaseRoleIsMissing() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued()
                .changeOrganisationRequestField(false, false, "1234", "QWERTY R", REQUESTER_EMAIL)
                .build();
            caseData.getChangeOrganisationRequestField().setCaseRoleId(null);

            CallbackParams params = callbackParamsOf(
                caseData,
                CaseDetails.builder().data(caseData.toMap(mapper)).build(),
                ABOUT_TO_SUBMIT
            );

            assertThatThrownBy(() -> handler.handle(params))
                .isInstanceOf(CallbackException.class)
                .hasMessageContaining("ChangeOrganisationRequest is missing or invalid");
            verifyNoInteractions(caseAssignmentApi, authTokenGenerator);
        }

        @Test
        void shouldThrowCallbackException_whenApplyDecisionReturnsNoCaseData() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued()
                .changeOrganisationRequestField(false, false, "1234", "QWERTY R", REQUESTER_EMAIL)
                .build();
            CallbackParams params = callbackParamsOf(
                caseData,
                CaseDetails.builder().data(caseData.toMap(mapper)).build(),
                ABOUT_TO_SUBMIT
            );
            when(caseAssignmentApi.applyDecision(
                params.getParams().get(BEARER_TOKEN).toString(),
                authTokenGenerator.generate(),
                DecisionRequest.decisionRequest(params.getRequest().getCaseDetails())
            )).thenReturn(AboutToStartOrSubmitCallbackResponse.builder().build());

            assertThatThrownBy(() -> handler.handle(params))
                .isInstanceOf(CallbackException.class)
                .hasMessage("No case data returned when applying the NoC decision");
        }

        @NotNull
        private CaseDetails caseDetailsAfterNoCApplied(CaseDetails caseDetails, String applicantOrRespondentOrgPolicy) {
            ChangeOrganisationRequest changeOrganisationRequest = new ChangeOrganisationRequest();
            changeOrganisationRequest.setCreatedBy(REQUESTER_EMAIL);
            caseDetails.getData().put(CHANGE_ORGANISATION_REQUEST_FIELD, changeOrganisationRequest);
            Organisation organisation = new Organisation();
            organisation.setOrganisationID(NEW_ORG_ID);
            OrganisationPolicy organisationPolicy = new OrganisationPolicy();
            organisationPolicy.setOrganisation(organisation);
            caseDetails.getData().put(applicantOrRespondentOrgPolicy, organisationPolicy);
            return caseDetails;
        }

        @Test
        void shouldCaptureFormerRepresentationReference_whenInvokedByRespondent1() {
            AboutToStartOrSubmitCallbackResponse response = executeTest(
                CaseDataBuilder.builder().atStateClaimIssued()
                    .changeOrganisationRequestField(false, false, "1234", "QWERTY R", REQUESTER_EMAIL)
                    .build(),
                RESPONDENT_ONE_ORG_POLICY
            );

            assertThat(getChangeOfRepresentation(response).getFormerRepresentationReference()).isEqualTo("6789");
        }

        @Test
        void shouldCaptureFormerRepresentationReference_whenInvokedByApplicant1() {
            AboutToStartOrSubmitCallbackResponse response = executeTest(
                CaseDataBuilder.builder().atStateClaimIssued()
                    .changeOrganisationRequestField(true, false, "1234", "QWERTY A", REQUESTER_EMAIL)
                    .build(),
                APPLICANT_ONE_ORG_POLICY
            );

            assertThat(getChangeOfRepresentation(response).getFormerRepresentationReference()).isEqualTo("12345");
        }

        @Test
        void shouldCaptureFormerRepresentationReference_whenInvokedByRespondent2For1v2DS() {
            AboutToStartOrSubmitCallbackResponse response = executeTest(
                CaseDataBuilder.builder().atStateClaimIssued()
                    .multiPartyClaimTwoDefendantSolicitors()
                    .changeOrganisationRequestField(false, true, "1234", "QWERTY R2", REQUESTER_EMAIL)
                    .build(),
                RESPONDENT_TWO_ORG_POLICY
            );

            assertThat(getChangeOfRepresentation(response).getFormerRepresentationReference()).isEqualTo("01234");
        }

        @Test
        void shouldNotCaptureFormerRepresentationReference_whenNoReferenceProvided() {
            AboutToStartOrSubmitCallbackResponse response = executeTest(
                CaseDataBuilder.builder().atStateClaimIssued()
                    .removeSolicitorReferences()
                    .changeOrganisationRequestField(false, false, "1234", "QWERTY R", REQUESTER_EMAIL)
                    .build(),
                RESPONDENT_ONE_ORG_POLICY
            );

            assertThat(getChangeOfRepresentation(response).getFormerRepresentationReference()).isNull();
        }

        private ChangeOfRepresentation getChangeOfRepresentation(AboutToStartOrSubmitCallbackResponse response) {
            return mapper.convertValue(
                response.getData().get("changeOfRepresentation"), ChangeOfRepresentation.class);
        }

        private AboutToStartOrSubmitCallbackResponse executeTest(CaseData caseData,
                                                                 String applicantOrRespondentOrgPolicy) {
            return executeTest(caseData, applicantOrRespondentOrgPolicy, "APPLY_NOC_DECISION");
        }

        private AboutToStartOrSubmitCallbackResponse executeTest(CaseData caseData, String applicantOrRespondentOrgPolicy, String camundaEvent) {
            CallbackParams params = callbackParamsOf(caseData,
                                                     CaseDetails.builder().data(caseData.toMap(mapper)).build(), ABOUT_TO_SUBMIT);

            CaseDetails caseDetailsAfterNoCApplied = caseDetailsAfterNoCApplied(
                CaseDetails.builder().data(caseData.toMap(mapper)).build(), applicantOrRespondentOrgPolicy);

            when(caseAssignmentApi.applyDecision(params.getParams().get(BEARER_TOKEN).toString(),
                                                 authTokenGenerator.generate(),
                                                 DecisionRequest.decisionRequest(params.getRequest().getCaseDetails())))
                .thenReturn(AboutToStartOrSubmitCallbackResponse.builder()
                                .data(caseDetailsAfterNoCApplied.getData()).build());

            AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertChangeOrganisationFieldIsUpdated(response);
            assertOrgIDIsUpdated(response, applicantOrRespondentOrgPolicy);
            assertCamundaEventIsReady(response, camundaEvent);

            return response;
        }

        private void assertChangeOrganisationFieldIsUpdated(AboutToStartOrSubmitCallbackResponse response) {
            ChangeOrganisationRequest updatedCoR = mapper.convertValue(
                response.getData().get(CHANGE_ORGANISATION_REQUEST_FIELD), ChangeOrganisationRequest.class);

            assertThat(updatedCoR.getCreatedBy()).isEqualTo(REQUESTER_EMAIL);
            assertThat(updatedCoR.getApprovalStatus()).isNull();
            assertThat(updatedCoR.getRequestTimestamp()).isNull();
            assertThat(updatedCoR.getCaseRoleId()).isNull();
            assertThat(updatedCoR.getOrganisationToRemove()).isNull();
            assertThat(updatedCoR.getOrganisationToAdd().getOrganisationID())
                .isEqualTo(ORG_ID_FOR_AUTO_APPROVAL);
        }

        private void assertOrgIDIsUpdated(AboutToStartOrSubmitCallbackResponse response,
                                          String applicantOrRespondentOrgPolicy) {
            OrganisationPolicy updatedOrgPolicy = mapper.convertValue(
                response.getData().get(applicantOrRespondentOrgPolicy), OrganisationPolicy.class);

            assertThat(updatedOrgPolicy.getOrganisation().getOrganisationID()).isEqualTo(NEW_ORG_ID);
        }

        private void assertCamundaEventIsReady(AboutToStartOrSubmitCallbackResponse response, String camundaEvent) {
            assertThat(response.getData()).extracting("businessProcess")
                .extracting("status", "camundaEvent").contains("READY", camundaEvent);
        }
    }

    @Nested
    class ChangedOrgTest {

        private static final String ORG_ID = "123";

        @InjectMocks
        ApplyNoticeOfChangeDecisionCallbackHandler noticeOfChangeDecisionCallbackHandler;

        @Test
        void testGetChangedOrgReturnsOrganisationToRemoveId() {
            ChangeOrganisationRequest request = createRequest(CaseRole.APPLICANTSOLICITORONE.getFormattedName());
            request.setOrganisationToRemove(new Organisation().setOrganisationID(ORG_ID));

            assertThat(noticeOfChangeDecisionCallbackHandler.getChangedOrg(CaseData.builder().build(), request))
                .isEqualTo(ORG_ID);
        }

        @Test
        void testGetChangedOrgReturnsRespondent1OrgIdCopy() {
            ChangeOrganisationRequest request = createRequest(CaseRole.RESPONDENTSOLICITORONE.getFormattedName());
            CaseData caseData = CaseData.builder().respondent1OrganisationIDCopy(ORG_ID).build();

            assertThat(noticeOfChangeDecisionCallbackHandler.getChangedOrg(caseData, request)).isEqualTo(ORG_ID);
        }

        @Test
        void testGetChangedOrgReturnsRespondent2OrgIdCopy() {
            ChangeOrganisationRequest request = createRequest(CaseRole.RESPONDENTSOLICITORTWO.getFormattedName());
            CaseData caseData = CaseData.builder().respondent2OrganisationIDCopy(ORG_ID).build();

            assertThat(noticeOfChangeDecisionCallbackHandler.getChangedOrg(caseData, request)).isEqualTo(ORG_ID);
        }

        @Test
        void testGetChangedOrgReturnsRespondent1OrgIdCopyNull() {
            ChangeOrganisationRequest request = createRequest(CaseRole.RESPONDENTSOLICITORONE.getFormattedName());

            assertThat(noticeOfChangeDecisionCallbackHandler.getChangedOrg(CaseData.builder().build(), request)).isNull();
        }

        @Test
        void testGetChangedOrgReturnsRespondent2OrgIdCopyNull() {
            ChangeOrganisationRequest request = createRequest(CaseRole.RESPONDENTSOLICITORTWO.getFormattedName());

            assertThat(noticeOfChangeDecisionCallbackHandler.getChangedOrg(CaseData.builder().build(), request)).isNull();
        }

        @Test
        void testGetChangedOrgApplicant() {
            ChangeOrganisationRequest request = createRequest(CaseRole.APPLICANTSOLICITORONE.getFormattedName());

            assertThat(noticeOfChangeDecisionCallbackHandler.getChangedOrg(CaseData.builder().build(), request)).isNull();
        }

        @Test
        void testGetChangedOrgReturnsNullForUnknownCaseRole() {
            ChangeOrganisationRequest request = createRequest("[UNKNOWN-ROLE]");

            assertThat(noticeOfChangeDecisionCallbackHandler.getChangedOrg(CaseData.builder().build(), request)).isNull();
        }

        private ChangeOrganisationRequest createRequest(String caseRole) {
            ChangeOrganisationRequest request = new ChangeOrganisationRequest();
            request.setCaseRoleId(new DynamicList().setValue(new DynamicListElement().setCode(caseRole)));
            return request;
        }
    }

    @Nested
    class PrivateMethodsCoverageTest {

        @Test
        void shouldUpdateOrgPoliciesForLipUsingOrgIdCopy_whenRespondent2OrganisationToRemoveIsNull() {
            ChangeOrganisationRequest request = new ChangeOrganisationRequest();
            request.setOrganisationToAdd(new Organisation().setOrganisationID("new-org-id"));
            request.setCaseRoleId(new DynamicList().setValue(new DynamicListElement().setCode(CaseRole.RESPONDENTSOLICITORTWO.getFormattedName())));
            request.setOrganisationToRemove(null);

            CaseDetails caseDetails = CaseDetails.builder().data(new HashMap<>()).build();
            caseDetails.getData().put(CHANGE_ORGANISATION_REQUEST_FIELD, request);
            caseDetails.getData().put("respondent2OrganisationIDCopy", "copy-org-id-2");

            ReflectionTestUtils.invokeMethod(handler, "updateOrgPoliciesForLiP", caseDetails);

            ChangeOrganisationRequest updatedRequest = mapper.convertValue(
                caseDetails.getData().get(CHANGE_ORGANISATION_REQUEST_FIELD), ChangeOrganisationRequest.class);

            assertThat(updatedRequest.getOrganisationToRemove().getOrganisationID()).isEqualTo("copy-org-id-2");
        }

        @Test
        void shouldReturnNullFormerEmail_whenApplicantSolicitorDetailsAreMissing() {
            String formerEmail = ReflectionTestUtils.invokeMethod(
                handler,
                "getFormerEmail",
                CaseRole.APPLICANTSOLICITORONE.getFormattedName(),
                CaseData.builder().build()
            );

            assertThat(formerEmail).isNull();
        }

        @Test
        void shouldReturnRespondent2FormerEmail_whenCaseRoleIsRespondent2() {
            String formerEmail = ReflectionTestUtils.invokeMethod(
                handler,
                "getFormerEmail",
                CaseRole.RESPONDENTSOLICITORTWO.getFormattedName(),
                CaseData.builder().respondentSolicitor2EmailAddress("res2@example.com").build()
            );

            assertThat(formerEmail).isEqualTo("res2@example.com");
        }

        @Test
        void shouldReturnApplicantFormerEmail_whenApplicantSolicitorDetailsExist() {
            IdamUserDetails userDetails = new IdamUserDetails().setEmail("applicant@example.com");

            String formerEmail = ReflectionTestUtils.invokeMethod(
                handler,
                "getFormerEmail",
                CaseRole.APPLICANTSOLICITORONE.getFormattedName(),
                CaseData.builder().applicantSolicitor1UserDetails(userDetails).build()
            );

            assertThat(formerEmail).isEqualTo("applicant@example.com");
        }

        @Test
        void shouldUseFallbackOrgFromCaseData_whenOrganisationToRemoveIsNull() {
            ChangeOrganisationRequest request = new ChangeOrganisationRequest();
            request.setCaseRoleId(new DynamicList().setValue(new DynamicListElement().setCode(CaseRole.RESPONDENTSOLICITORTWO.getFormattedName())));
            request.setOrganisationToAdd(new Organisation().setOrganisationID("new-org-id"));
            request.setOrganisationToRemove(null);

            ChangeOfRepresentation changeOfRepresentation = ReflectionTestUtils.invokeMethod(
                handler,
                "getChangeOfRepresentation",
                request,
                CaseData.builder()
                    .respondent2OrganisationIDCopy("copy-org-id-2")
                    .respondentSolicitor2EmailAddress("res2@example.com")
                    .build()
            );

            assertThat(changeOfRepresentation.getOrganisationToRemoveID()).isEqualTo("copy-org-id-2");
        }

        @Test
        void shouldReturnNullFromOrgIdCopyLookup_whenCaseRoleIsNotRecognised() {
            String orgIdCopy = ReflectionTestUtils.invokeMethod(
                handler,
                "getOrgIdCopyIfExists",
                CaseDetails.builder().data(new HashMap<>()).build(),
                "[UNKNOWN-ROLE]"
            );

            assertThat(orgIdCopy).isNull();
        }
    }

    private static ObjectMapper createObjectMapper() {
        return JsonMapper.builderWithJackson2Defaults()
            .changeDefaultPropertyInclusion(inclusion -> inclusion
                .withValueInclusion(JsonInclude.Include.NON_EMPTY)
                .withContentInclusion(JsonInclude.Include.NON_EMPTY))
            .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();
    }
}
