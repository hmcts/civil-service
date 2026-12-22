package uk.gov.hmcts.reform.civil.handler.callback.user.respondtoclaimspeccallbackhandlertasks;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.enums.MultiPartyScenario;
import uk.gov.hmcts.reform.civil.enums.RespondentResponsePartAdmissionPaymentTimeLRspec;
import uk.gov.hmcts.reform.civil.enums.RespondentResponseTypeSpec;
import uk.gov.hmcts.reform.civil.handler.callback.user.spec.show.DefendantResponseShowTag;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.CoreCaseUserService;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.reform.idam.client.models.UserInfo;

import java.util.EnumSet;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CallbackParams.Params.BEARER_TOKEN;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.RESPONDENTSOLICITORTWO;
import static uk.gov.hmcts.reform.civil.enums.MultiPartyScenario.ONE_V_ONE;
import static uk.gov.hmcts.reform.civil.enums.MultiPartyScenario.ONE_V_TWO_ONE_LEGAL_REP;
import static uk.gov.hmcts.reform.civil.enums.MultiPartyScenario.ONE_V_TWO_TWO_LEGAL_REP;
import static uk.gov.hmcts.reform.civil.enums.MultiPartyScenario.TWO_V_ONE;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;

@ExtendWith(MockitoExtension.class)
class SetGenericResponseTypeFlagTest {

    private static final String BEARER_TOKEN_VALUE = "Bearer token";
    private static final String MULTI_PARTY_RESPONSE_TYPE_FLAGS = "multiPartyResponseTypeFlags";
    private static final String RESPONDENT_CLAIM_RESPONSE_TYPE_GENERIC = "respondentClaimResponseTypeForSpecGeneric";
    private static final String SPEC_FULL_ADMISSION_OR_PART_ADMISSION = "specFullAdmissionOrPartAdmission";
    private static final String DEFENCE_ADMIT_PART_PAYMENT_TIME_ROUTE_GENERIC = "defenceAdmitPartPaymentTimeRouteGeneric";
    private static final String RESPONDENT_RESPONSE_IS_SAME = "respondentResponseIsSame";
    private static final String SAME_SOLICITOR_SAME_RESPONSE = "sameSolicitorSameResponse";

    private SetGenericResponseTypeFlag setGenericResponseTypeFlag;

    @Mock
    private UserService userService;

    @Mock
    private CoreCaseUserService coreCaseUserService;

    @Mock
    private FeatureToggleService featureToggleService;

    @Mock
    private RespondToClaimSpecUtils respondToClaimSpecUtilsDisputeDetails;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        setGenericResponseTypeFlag = new SetGenericResponseTypeFlag(objectMapper, userService, coreCaseUserService, featureToggleService, respondToClaimSpecUtilsDisputeDetails);
        when(userService.getUserInfo(anyString())).thenReturn(UserInfo.builder().uid("uid").build());
    }

    @Test
    void shouldSetGenericResponseTypeFlagForOneVOneScenario() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE)
                .build();

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_ONE);

        assertEquals("FULL_DEFENCE", response.getData().get(RESPONDENT_CLAIM_RESPONSE_TYPE_GENERIC));
        assertEquals("FULL_DEFENCE", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetGenericResponseTypeFlagForTwoVOneScenario() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
                .build();

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, TWO_V_ONE);

        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
        assertEquals("Yes", response.getData().get(SPEC_FULL_ADMISSION_OR_PART_ADMISSION));
    }

    @Test
    void shouldSetGenericResponseTypeFlagForOneVTwoTwoLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder()
                .isRespondent1(YES)
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .isRespondent2(YES)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
                .ccdCaseReference(1234L)
                .build();

        when(coreCaseUserService.userHasCaseRole(any(), any(), eq(RESPONDENTSOLICITORTWO))).thenReturn(true);

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_TWO_LEGAL_REP);

        assertEquals("PART_ADMISSION", response.getData().get(RESPONDENT_CLAIM_RESPONSE_TYPE_GENERIC));
        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
        assertEquals("Yes", response.getData().get(SPEC_FULL_ADMISSION_OR_PART_ADMISSION));
    }

    @Test
    void shouldSetCounterAdmitOrAdmitPartFlagWhenBothClaimantsHaveAdmissionOrCounterClaim() {
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setClaimant1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION);
        caseData.setClaimant2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION);

        CallbackParams callbackParams = buildCallbackParams(caseData);

        AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) setGenericResponseTypeFlag.execute(callbackParams);

        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetCounterAdmitOrAdmitPartFlagWhenBothClaimantsHaveFullAdmission() {
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setClaimant1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION);
        caseData.setClaimant2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION);

        CallbackParams callbackParams = buildCallbackParams(caseData);

        AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) setGenericResponseTypeFlag.execute(callbackParams);

        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetCounterAdmitOrAdmitPartFlagWhenBothClaimantsHavePartAdmission() {
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setClaimant1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION);
        caseData.setClaimant2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION);

        CallbackParams callbackParams = buildCallbackParams(caseData);

        AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) setGenericResponseTypeFlag.execute(callbackParams);

        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetCounterAdmitOrAdmitPartFlagWhenBothClaimantsHaveCounterClaim() {
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setClaimant1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.COUNTER_CLAIM);
        caseData.setClaimant2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.COUNTER_CLAIM);

        CallbackParams callbackParams = buildCallbackParams(caseData);

        AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) setGenericResponseTypeFlag.execute(callbackParams);

        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetFullDefenceFlagWhenResponseTypeIsFullDefence() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE)
                .build();

        CallbackParams callbackParams = buildCallbackParams(caseData);

        AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) setGenericResponseTypeFlag.execute(callbackParams);

        assertEquals("FULL_DEFENCE", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetCounterClaimFlagWhenResponseTypeIsCounterClaim() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.COUNTER_CLAIM)
                .build();

        CallbackParams callbackParams = buildCallbackParams(caseData);

        AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) setGenericResponseTypeFlag.execute(callbackParams);

        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetFullAdmissionFlagWhenResponseTypeIsFullAdmission() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .build();

        CallbackParams callbackParams = buildCallbackParams(caseData);

        AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) setGenericResponseTypeFlag.execute(callbackParams);

        assertEquals("FULL_ADMISSION", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetSpecFullAdmissionOrPartAdmissionWhenTwoVOneAndBothRespondentsHaveAdmission() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
                .build();

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, TWO_V_ONE);

        assertEquals("Yes", response.getData().get(SPEC_FULL_ADMISSION_OR_PART_ADMISSION));
    }

    @Test
    void shouldSetFullDefenceFlagWhenRespondent1HasFullDefence() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE)
                .build();

        CallbackParams callbackParams = buildCallbackParams(caseData);

        AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) setGenericResponseTypeFlag.execute(callbackParams);

        assertEquals("FULL_DEFENCE", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
        assertEquals("FULL_DEFENCE", response.getData().get(RESPONDENT_CLAIM_RESPONSE_TYPE_GENERIC));
        assertNotNull(response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetFullDefenceFlagWhenRespondent1HasCounterClaim() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.COUNTER_CLAIM)
                .build();

        CallbackParams callbackParams = buildCallbackParams(caseData);

        AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) setGenericResponseTypeFlag.execute(callbackParams);

        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
        assertNotEquals("FULL_DEFENCE", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
        assertNotNull(response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
        assertEquals("COUNTER_CLAIM", response.getData().get(RESPONDENT_CLAIM_RESPONSE_TYPE_GENERIC));
    }

    @Test
    void shouldNotSetCounterAdmitOrAdmitPartFlagWhenOnlyOneClaimantHasCounterClaim() {
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setClaimant1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.COUNTER_CLAIM);
        caseData.setClaimant2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE);

        CallbackParams callbackParams = buildCallbackParams(caseData);

        AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) setGenericResponseTypeFlag.execute(callbackParams);

        assertEquals("FULL_DEFENCE", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldNotSetFullAdmissionFlagWhenRespondent2DoesNotHaveFullAdmission() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
                .build();

        CallbackParams callbackParams = buildCallbackParams(caseData);

        AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) setGenericResponseTypeFlag.execute(callbackParams);

        assertNotEquals("FULL_ADMISSION", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
        assertEquals("No", response.getData().get(SPEC_FULL_ADMISSION_OR_PART_ADMISSION));
    }

    @Test
    void shouldNotSetFullAdmissionFlagWhenRespondent2ResponseTypeIsNull() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .respondent2ClaimResponseTypeForSpec(null)
                .build();

        CallbackParams callbackParams = buildCallbackParams(caseData);

        AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) setGenericResponseTypeFlag.execute(callbackParams);

        assertEquals("FULL_ADMISSION", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
        assertEquals("No", response.getData().get(SPEC_FULL_ADMISSION_OR_PART_ADMISSION));
    }

    @Test
    void shouldNotSetFullAdmissionFlagWhenRespondent2ClaimResponseTypeIsNull() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .build();

        CallbackParams callbackParams = buildCallbackParams(caseData);

        AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) setGenericResponseTypeFlag.execute(callbackParams);

        assertNotEquals("FULL_ADMISSION", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
        assertEquals("No", response.getData().get(SPEC_FULL_ADMISSION_OR_PART_ADMISSION));
    }

    @Test
    void shouldNotSetSpecFullAdmissionOrPartAdmissionWhenRespondent2DoesNotHaveAdmission() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE)
                .build();

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, TWO_V_ONE);

        assertEquals("FULL_DEFENCE", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
        assertEquals("No", response.getData().get(SPEC_FULL_ADMISSION_OR_PART_ADMISSION));
    }

    @Test
    void shouldSetGenericResponseTypeFlagWhenBothRespondentsHavePartAdmissionInOneVTwoTwoLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder()
                .isRespondent1(YES)
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
                .isRespondent2(YES)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
                .ccdCaseReference(1234L)
                .build();

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_TWO_LEGAL_REP);

        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetGenericResponseTypeFlagWhenUserHasRespondentSolicitorTwoRoleInOneVTwoTwoLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder()
                .isRespondent1(YES)
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE)
                .isRespondent2(YES)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
                .ccdCaseReference(1234L)
                .build();

        when(coreCaseUserService.userHasCaseRole(any(), any(), eq(RESPONDENTSOLICITORTWO))).thenReturn(true);

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_TWO_LEGAL_REP);

        assertEquals("PART_ADMISSION", response.getData().get(RESPONDENT_CLAIM_RESPONSE_TYPE_GENERIC));
        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetGenericResponseTypeFlagWhenRespondent2HasPartAdmissionInOneVTwoTwoLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder()
                .isRespondent2(YES)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
                .ccdCaseReference(1234L)
                .build();

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_TWO_LEGAL_REP);

        assertEquals("PART_ADMISSION", response.getData().get(RESPONDENT_CLAIM_RESPONSE_TYPE_GENERIC));
        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetGenericResponseTypeFlagWhenRespondent1HasFullAdmissionAndRespondent2HasPartAdmissionInOneVTwoTwoLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder()
                .isRespondent1(YES)
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .isRespondent2(YES)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
                .ccdCaseReference(1234L)
                .build();

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_TWO_LEGAL_REP);

        assertEquals("PART_ADMISSION", response.getData().get(RESPONDENT_CLAIM_RESPONSE_TYPE_GENERIC));
        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldIgnoreRespondent2AdmissionWhenRespondent1RespondsSecondInOneVTwoTwoLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder()
                .isRespondent1(YES)
                .isRespondent2(NO)
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .ccdCaseReference(1234L)
                .build();

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_TWO_LEGAL_REP);

        assertEquals("NOT_FULL_DEFENCE", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldIgnoreRespondent2FullDefenceWhenRespondent1RespondsSecondInOneVTwoTwoLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder()
                .isRespondent1(YES)
                .isRespondent2(NO)
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE)
                .ccdCaseReference(1234L)
                .build();

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_TWO_LEGAL_REP);

        assertEquals("PART_ADMISSION", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldIgnoreRespondent1FullDefenceWhenRespondent2RespondsSecondInOneVTwoTwoLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder()
                .isRespondent1(NO)
                .isRespondent2(YES)
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .ccdCaseReference(1234L)
                .build();

        when(coreCaseUserService.userHasCaseRole(any(), any(), eq(RESPONDENTSOLICITORTWO))).thenReturn(true);

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_TWO_LEGAL_REP);

        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldNotSetCounterAdmitOrAdmitPartFlagWhenClaimant1HasFullDefence() {
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setClaimant1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE);

        CallbackParams callbackParams = buildCallbackParams(caseData);

        AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) setGenericResponseTypeFlag.execute(callbackParams);

        assertEquals("FULL_DEFENCE", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetGenericResponseTypeFlagWhenBothRespondentsHaveFullDefenceInOneVTwoTwoLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder()
                .isRespondent1(YES)
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE)
                .isRespondent2(YES)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE)
                .ccdCaseReference(1234L)
                .build();

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_TWO_LEGAL_REP);

        assertEquals("FULL_DEFENCE", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetGenericResponseTypeFlagWhenRespondent1HasFullDefenceAndRespondent2HasFullAdmissionInOneVTwoTwoLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder()
                .isRespondent1(YES)
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE)
                .isRespondent2(YES)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .ccdCaseReference(1234L)
                .build();

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_TWO_LEGAL_REP);

        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldUseRespondent2PaymentRouteAndFlags_whenRespondent2RespondsAfterRespondent1() {
        CaseData caseData = CaseDataBuilder.builder()
            .isRespondent1(NO)
            .isRespondent2(YES)
            .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE)
            .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
            .defenceAdmitPartPaymentTimeRouteRequired(RespondentResponsePartAdmissionPaymentTimeLRspec.SUGGESTION_OF_REPAYMENT_PLAN)
            .ccdCaseReference(1234L)
            .build();
        caseData.setDefenceAdmitPartPaymentTimeRouteRequired2(RespondentResponsePartAdmissionPaymentTimeLRspec.BY_SET_DATE);
        caseData.setDefenceAdmitPartPaymentTimeRouteGeneric(
            RespondentResponsePartAdmissionPaymentTimeLRspec.SUGGESTION_OF_REPAYMENT_PLAN);

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_TWO_LEGAL_REP);

        assertEquals("PART_ADMISSION", response.getData().get(RESPONDENT_CLAIM_RESPONSE_TYPE_GENERIC));
        assertEquals("BY_SET_DATE", response.getData().get(DEFENCE_ADMIT_PART_PAYMENT_TIME_ROUTE_GENERIC));
        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetGenericResponseTypeFlagWhenRespondent1HasFullDefenceAndImmediatePaymentRouteInOneVTwoTwoLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder()
                .isRespondent1(YES)
                .defenceAdmitPartPaymentTimeRouteRequired(RespondentResponsePartAdmissionPaymentTimeLRspec.IMMEDIATELY)
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE)
                .isRespondent2(YES)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .ccdCaseReference(1234L)
                .build();

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_TWO_LEGAL_REP);

        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
        assertEquals("IMMEDIATELY", response.getData().get(DEFENCE_ADMIT_PART_PAYMENT_TIME_ROUTE_GENERIC));
    }

    @Test
    void shouldSetGenericResponseTypeFlagWhenRespondent2HasFullAdmissionAndImmediatePaymentRouteInOneVTwoTwoLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder()
                .isRespondent2(YES).build();
        caseData.setDefenceAdmitPartPaymentTimeRouteRequired2(RespondentResponsePartAdmissionPaymentTimeLRspec.IMMEDIATELY);
        caseData.setRespondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE);
        caseData.setRespondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION);
        caseData.setIsRespondent1(NO);
        caseData.setCcdCaseReference(1234L);

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_TWO_LEGAL_REP);

        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
        assertEquals("IMMEDIATELY", response.getData().get(DEFENCE_ADMIT_PART_PAYMENT_TIME_ROUTE_GENERIC));
    }

    @Test
    void shouldSetGenericResponseTypeFlagWhenRespondent1HasFullAdmissionAndSameResponseInOneVTwoOneLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setShowConditionFlags(EnumSet.of(DefendantResponseShowTag.CAN_ANSWER_RESPONDENT_1));
        caseData.setRespondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION);
        caseData.setRespondentResponseIsSame(YES);

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_ONE_LEGAL_REP);

        assertEquals("FULL_ADMISSION", response.getData().get(RESPONDENT_CLAIM_RESPONSE_TYPE_GENERIC));
        assertEquals("NOT_FULL_DEFENCE", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetGenericResponseTypeFlagWhenRespondent1HasDifferentResponseInOneVTwoOneLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setShowConditionFlags(EnumSet.of(DefendantResponseShowTag.CAN_ANSWER_RESPONDENT_1));
        caseData.setRespondentResponseIsSame(NO);
        caseData.setRespondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION);
        caseData.setRespondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE);

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_ONE_LEGAL_REP);

        assertEquals("No", response.getData().get(RESPONDENT_RESPONSE_IS_SAME));
        assertEquals("No", response.getData().get(SAME_SOLICITOR_SAME_RESPONSE));
        assertEquals("FULL_DEFENCE", response.getData().get(RESPONDENT_CLAIM_RESPONSE_TYPE_GENERIC));
        assertEquals("FULL_DEFENCE", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldSetGenericResponseTypeFlagWhenRespondent2HasFullAdmissionAndSameResponseInOneVTwoOneLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setShowConditionFlags(EnumSet.of(DefendantResponseShowTag.CAN_ANSWER_RESPONDENT_2));
        caseData.setRespondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION);
        caseData.setRespondentResponseIsSame(YES);

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_ONE_LEGAL_REP);

        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    @Test
    void shouldNotSetSpecFullAdmissionOrPartAdmissionWhenRespondent2HasNoAdmission() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE)
                .build();

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, TWO_V_ONE);

        assertEquals("FULL_DEFENCE", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
        assertEquals("No", response.getData().get(SPEC_FULL_ADMISSION_OR_PART_ADMISSION));
    }

    @Test
    void shouldSetGenericResponseTypeFlagForOneVTwoTwoLegalRepScenarioWithRespondent2NotResponding() {
        CaseData caseData = CaseDataBuilder.builder()
                .isRespondent1(YES)
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .isRespondent2(NO)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
                .ccdCaseReference(1234L)
                .build();

        when(coreCaseUserService.userHasCaseRole(any(), any(), eq(RESPONDENTSOLICITORTWO))).thenReturn(true);

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_TWO_LEGAL_REP);

        assertEquals("PART_ADMISSION", response.getData().get(RESPONDENT_CLAIM_RESPONSE_TYPE_GENERIC));
        // Respondent 1 is answering, so Respondent 2's stored response must not drive the multi-party flag
        assertEquals("NOT_FULL_DEFENCE", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
        assertEquals("Yes", response.getData().get(SPEC_FULL_ADMISSION_OR_PART_ADMISSION));
    }

    @Test
    void shouldSetGenericResponseTypeFlagWhenRespondent1HasFullAdmissionAndResponsesAreSameInOneVTwoOneLegalRepScenario() {
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setShowConditionFlags(EnumSet.of(DefendantResponseShowTag.CAN_ANSWER_RESPONDENT_1));
        caseData.setRespondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION);
        caseData.setRespondentResponseIsSame(YES);

        AboutToStartOrSubmitCallbackResponse response = executeWithMockedScenario(caseData, ONE_V_TWO_ONE_LEGAL_REP);

        assertEquals("COUNTER_ADMIT_OR_ADMIT_PART", response.getData().get(MULTI_PARTY_RESPONSE_TYPE_FLAGS));
    }

    private CallbackParams buildCallbackParams(CaseData caseData) {
        return new CallbackParams()
                .caseData(caseData)
                .params(Map.of(BEARER_TOKEN, BEARER_TOKEN_VALUE));
    }

    private AboutToStartOrSubmitCallbackResponse executeWithMockedScenario(CaseData caseData, MultiPartyScenario scenario) {
        try (MockedStatic<MultiPartyScenario> mockedScenarioStatic = mockStatic(MultiPartyScenario.class)) {
            mockedScenarioStatic.when(() -> MultiPartyScenario.getMultiPartyScenario(caseData)).thenReturn(scenario);
            return (AboutToStartOrSubmitCallbackResponse) setGenericResponseTypeFlag.execute(buildCallbackParams(caseData));
        }
    }
}
