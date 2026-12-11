package uk.gov.hmcts.reform.civil.handler.callback.user;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.SubmittedCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.callback.CallbackType;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.handler.callback.BaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.common.DynamicList;
import uk.gov.hmcts.reform.civil.model.common.DynamicListElement;
import uk.gov.hmcts.reform.civil.model.defaultjudgment.CaseLocationCivil;
import uk.gov.hmcts.reform.civil.referencedata.model.LocationRefData;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.sampledata.LocationRefSampleDataBuilder;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.civil.service.camunda.UpdateWaCourtLocationsService;
import uk.gov.hmcts.reform.civil.service.referencedata.LocationReferenceDataService;
import uk.gov.hmcts.reform.civil.utils.CourtLocationUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_START;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.MID;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.SUBMITTED;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;

@ExtendWith(MockitoExtension.class)
class TransferOnlineCaseCallbackHandlerTest extends BaseCallbackHandlerTest {

    private static final String CONFIRMATION_HEADER = "# Case transferred to new location";

    private TransferOnlineCaseCallbackHandler handler;

    private ObjectMapper objectMapper;

    @Mock
    protected LocationReferenceDataService locationRefDataService;
    @Mock
    protected CourtLocationUtils courtLocationUtils;
    @Mock
    protected FeatureToggleService featureToggleService;
    @Mock
    protected UpdateWaCourtLocationsService updateWaCourtLocationsService;

    @BeforeEach
    void setup() {
        objectMapper = new ObjectMapper().registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
        handler = new TransferOnlineCaseCallbackHandler(objectMapper, locationRefDataService, courtLocationUtils,
                                                        featureToggleService,
                                                        Optional.ofNullable(updateWaCourtLocationsService)
        );
        ReflectionTestUtils.setField(handler, "cnbcEpimmsId", "420219");
    }

    @Nested
    class AboutToStartCallback extends LocationRefSampleDataBuilder {

        @BeforeEach
        void setup() {
            given(locationRefDataService.getCourtLocationsForDefaultJudgments(anyString(), anyString()))
                .willReturn(getSampleCourLocationsRefObject());
        }

        @Test
        void shouldReturnLocationDataWhenAboutToStartCalled() {
            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed().build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            assertThat(response.getData())
                .extracting("transferCourtLocationList")
                .extracting("list_items")
                .asInstanceOf(InstanceOfAssertFactories.LIST).hasSize(4);
        }

        @Test
        void shouldHandleNullCaseManagementLocation() {
            // Covering line 176 and 171

            LocationRefData locationRefData = new LocationRefData();
            locationRefData.setEpimmsId("111");
            locationRefData.setSiteName("Site 1");
            locationRefData.setCourtAddress("Adr 1");
            locationRefData.setPostcode("AAA 111");
            locationRefData.setCourtLocationCode("court1");
            given(courtLocationUtils.findPreferredLocationData(any(), any()))
                .willReturn(locationRefData);

            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed()
                .caseManagementLocation(null).build();
            CallbackParams params = callbackParamsOf(caseData, MID, "validate-court-location");
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            assertThat(response.getErrors()).isEmpty();
        }

        @Test
        void shouldHandleNoMatchedLocations() {
            // Covering line 178
            CaseLocationCivil caseLocation = new CaseLocationCivil();
            caseLocation.setRegion("2");
            caseLocation.setBaseLocation("999"); // EpimmsId that doesn't exist in sample data

            LocationRefData locationRefData = new LocationRefData();
            locationRefData.setEpimmsId("111");
            locationRefData.setSiteName("Site 1");
            locationRefData.setCourtAddress("Adr 1");
            locationRefData.setPostcode("AAA 111");
            locationRefData.setCourtLocationCode("court1");
            given(courtLocationUtils.findPreferredLocationData(any(), any()))
                .willReturn(locationRefData);

            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed()
                .caseManagementLocation(caseLocation).build();
            CallbackParams params = callbackParamsOf(caseData, MID, "validate-court-location");
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            assertThat(response.getErrors()).isEmpty();
        }
    }

    @Nested
    class MidCallback extends LocationRefSampleDataBuilder {

        @BeforeEach
        void setup() {
            given(locationRefDataService.getCourtLocationsForDefaultJudgments(anyString(), anyString()))
                .willReturn(getSampleCourLocationsRefObject());
        }

        @Test
        void shouldGiveErrorIfSameCourtLocationSelected() {

            CaseLocationCivil caseLocation = new CaseLocationCivil();
            caseLocation.setRegion("2");
            caseLocation.setBaseLocation("111");
            DynamicListElement transferCourtElement = new DynamicListElement(null, "Site 1 - Adr 1 - AAA 111");
            DynamicList transferCourtList = new DynamicList();
            transferCourtList.setValue(transferCourtElement);
            LocationRefData locationRefData = new LocationRefData();
            locationRefData.setEpimmsId("111");
            locationRefData.setSiteName("Site 1");
            locationRefData.setCourtAddress("Adr 1");
            locationRefData.setPostcode("AAA 111");
            locationRefData.setCourtLocationCode("court1");
            given(courtLocationUtils.findPreferredLocationData(any(), any()))
                .willReturn(locationRefData);

            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed()
                .caseManagementLocation(caseLocation)
                .transferCourtLocationList(transferCourtList).build();
            CallbackParams params = callbackParamsOf(caseData, MID, "validate-court-location");
            //When: handler is called with MID event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            assertThat(response.getErrors()).contains("Select a different hearing court location to transfer!");
        }

        @Test
        void shouldGiveErrorIfNoCourtLocationSelected() {

            DynamicListElement transferCourtElement = new DynamicListElement(null, "Site 1 - Adr 1 - AAA 111");
            DynamicList transferCourtList = new DynamicList();
            transferCourtList.setValue(transferCourtElement);
            LocationRefData locationRefData = new LocationRefData();
            locationRefData.setEpimmsId("111");
            locationRefData.setSiteName("Site 1");
            locationRefData.setCourtAddress("Adr 1");
            locationRefData.setPostcode("AAA 111");
            locationRefData.setCourtLocationCode("court1");
            given(courtLocationUtils.findPreferredLocationData(any(), any()))
                .willReturn(locationRefData);

            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed()
                .transferCourtLocationList(transferCourtList).build();
            CallbackParams params = callbackParamsOf(caseData, MID, "validate-court-location");
            //When: handler is called with MID event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            assertThat(response.getErrors()).isEmpty();
        }

        @Test
        void shouldNotGiveErrorIfDifferentCourtLocationSelected() {

            CaseLocationCivil caseLocation = new CaseLocationCivil();
            caseLocation.setRegion("2");
            caseLocation.setBaseLocation("111");
            DynamicListElement transferCourtElement = new DynamicListElement(null, "Site 1 - Adr 1 - AAA 111");
            DynamicList transferCourtList = new DynamicList();
            transferCourtList.setValue(transferCourtElement);
            LocationRefData locationRefData = new LocationRefData();
            locationRefData.setEpimmsId("111");
            locationRefData.setSiteName("Site 1");
            locationRefData.setCourtAddress("Adr 1");
            locationRefData.setPostcode("AAA 111");
            locationRefData.setCourtLocationCode("other code");
            given(courtLocationUtils.findPreferredLocationData(any(), any()))
                .willReturn(locationRefData);
            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed()
                .caseManagementLocation(caseLocation)
                .transferCourtLocationList(transferCourtList).build();
            CallbackParams params = callbackParamsOf(caseData, MID, "validate-court-location");
            //When: handler is called with MID event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            assertThat(response.getErrors()).isEmpty();
        }
    }

    @Nested
    class AboutToSubmitCallback {
        @ParameterizedTest
        @CsvSource({
            "TRANSFER_ONLINE_CASE, CASE_PROGRESSION, 111",
            "JUDGE_TRANSFER_ONLINE_CASE, AWAITING_APPLICANT_INTENTION, 420219",
            "JUDGE_TRANSFER_ONLINE_CASE, AWAITING_RESPONDENT_ACKNOWLEDGEMENT, 420219"
        })
        void shouldPopulateCorrectCaseDataWhenSubmitted(CaseEvent event, CaseState state, String baseLocation) {
            CaseLocationCivil caseLocation = new CaseLocationCivil();
            caseLocation.setRegion("2");
            caseLocation.setBaseLocation(baseLocation);
            DynamicListElement transferCourtElement = new DynamicListElement(null, "Site 1 - Adr 1 - AAA 111");
            DynamicList transferCourtList = new DynamicList();
            transferCourtList.setValue(transferCourtElement);
            LocationRefData locationRefData = new LocationRefData();
            locationRefData.setEpimmsId("222");
            locationRefData.setSiteName("Site 2");
            locationRefData.setCourtAddress("Adr 2");
            locationRefData.setPostcode("BBB 222");
            locationRefData.setCourtLocationCode("other code");
            given(courtLocationUtils.findPreferredLocationData(any(), any()))
                .willReturn(locationRefData);
            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed()
                .caseManagementLocation(caseLocation)
                .reasonForTransfer("Reason")
                .transferCourtLocationList(transferCourtList).build();
            caseData.setCcdState(state);
            CallbackParams params = callbackParamsOf(caseData, event, ABOUT_TO_SUBMIT);
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            assertThat(caseData.getBusinessProcess().getCamundaEvent()).isEqualTo(CaseEvent.TRIGGER_TASK_RECONFIG_GA.name());
            assertThat(response.getData())
                .extracting("reasonForTransfer")
                .isEqualTo("Reason");
            assertThat(response.getData())
                .extracting("transferCourtLocationList")
                .extracting("value")
                .extracting("label")
                .isEqualTo("Site 1 - Adr 1 - AAA 111");
            assertThat(response.getData())
                .extracting("transferCourtLocationList")
                .doesNotHaveToString("list_items");
            assertThat(response.getData())
                .extracting("caseManagementLocation")
                .extracting("baseLocation")
                .isEqualTo("222");
        }

        @Test
        void shouldPopulateCorrectCaseDataWhenSubmittedAndNoNewCourtLocation() {
            CaseLocationCivil caseLocation = new CaseLocationCivil();
            caseLocation.setRegion("2");
            caseLocation.setBaseLocation("111");
            DynamicListElement transferCourtElement = new DynamicListElement(null, "Site 1 - Adr 1 - AAA 111");
            DynamicList transferCourtList = new DynamicList();
            transferCourtList.setValue(transferCourtElement);
            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed()
                .caseManagementLocation(caseLocation)
                .transferCourtLocationList(transferCourtList).build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            assertThat(response.getData())
                .extracting("caseManagementLocation")
                .extracting("baseLocation")
                .isEqualTo("111");
        }

        @ParameterizedTest
        @CsvSource({
            //LR scenarios trigger and ignore hmcLipEnabled
            "true, YES, YES, YES",
            "false, YES, YES, YES",
            // LiP vs LR - ignore HMC court
            "true,  NO, YES, NO",
            "false,  NO, YES, NO",
            //LR vs LiP - ignore HMC court
            "true, YES, NO, YES",
            "false, YES, NO, NO",
            //LiP vs LiP - ignore HMC court
            "true, NO, NO, YES",
            "false, NO, NO, NO"
        })
        void shouldPopulateHmcLipEnabled_whenLiPAndHmcLipEnabled(boolean isCPAndWhitelisted,
                                                                 YesOrNo applicantRepresented,
                                                                 YesOrNo respondent1Represented,
                                                                 YesOrNo eaCourtLocation) {

            if (NO.equals(respondent1Represented)) {
                when(featureToggleService.isCaseProgressionEnabledAndLocationWhiteListed(any())).thenReturn(isCPAndWhitelisted);
                if (!isCPAndWhitelisted) {
                    when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(false);
                }
            }

            LocationRefData locationRefData = new LocationRefData();
            locationRefData.setEpimmsId("222");
            locationRefData.setSiteName("Site 2");
            locationRefData.setCourtAddress("Adr 2");
            locationRefData.setPostcode("BBB 222");
            locationRefData.setCourtLocationCode("other code");
            when(courtLocationUtils.findPreferredLocationData(any(), any()))
                .thenReturn(locationRefData);
            CaseLocationCivil caseLocation = new CaseLocationCivil();
            caseLocation.setRegion("2");
            caseLocation.setBaseLocation("111");
            DynamicListElement transferCourtElement = new DynamicListElement(null, "Site 1 - Adr 1 - AAA 111");
            DynamicList transferCourtList = new DynamicList();
            transferCourtList.setValue(transferCourtElement);
            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed()
                .caseManagementLocation(caseLocation)
                .transferCourtLocationList(transferCourtList).build();
            caseData.setApplicant1Represented(applicantRepresented);
            caseData.setRespondent1Represented(respondent1Represented);

            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            CaseData responseCaseData = objectMapper.convertValue(response.getData(), CaseData.class);

            assertEquals(eaCourtLocation, responseCaseData.getEaCourtLocation());
        }

        @ParameterizedTest
        @CsvSource({
            //LR scenarios trigger and ignore hmcLipEnabled
            "true, YES, YES, YES, true",
            "false, YES, YES, YES, true",
            // LiP vs LR - ignore HMC court
            "true,  NO, YES, NO, false",
            "false,  NO, YES, NO, false",
            //LR vs LiP - ignore HMC court
            "true, YES, NO, YES, true",
            "false, YES, NO, YES, true",
            //LiP vs LiP - ignore HMC court
            "true, NO, NO, YES, true",
            "false, NO, NO, YES, true",
            "false, NO, NO, NO, false",
            "true, NO, NO, YES, false"
        })
        void shouldPopulateHmcLipEnabled_whenLiPAndHmcLipEnabledAnsWelshFlagConsidered(boolean isCPAndWhitelisted,
                                                                 YesOrNo applicantRepresented,
                                                                 YesOrNo respondent1Represented,
                                                                 YesOrNo eaCourtLocation, boolean isWelshEnabled) {

            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(isWelshEnabled);
            if (!isWelshEnabled && NO.equals(respondent1Represented)) {
                when(featureToggleService.isCaseProgressionEnabledAndLocationWhiteListed(any())).thenReturn(isCPAndWhitelisted);
            }

            LocationRefData locationRefData = new LocationRefData();
            locationRefData.setEpimmsId("222");
            locationRefData.setSiteName("Site 2");
            locationRefData.setCourtAddress("Adr 2");
            locationRefData.setPostcode("BBB 222");
            locationRefData.setCourtLocationCode("other code");
            when(courtLocationUtils.findPreferredLocationData(any(), any()))
                .thenReturn(locationRefData);
            CaseLocationCivil caseLocation = new CaseLocationCivil();
            caseLocation.setRegion("2");
            caseLocation.setBaseLocation("111");
            DynamicListElement transferCourtElement = new DynamicListElement(null, "Site 1 - Adr 1 - AAA 111");
            DynamicList transferCourtList = new DynamicList();
            transferCourtList.setValue(transferCourtElement);
            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed()
                .caseManagementLocation(caseLocation)
                .transferCourtLocationList(transferCourtList).build();
            caseData.setApplicant1Represented(applicantRepresented);
            caseData.setRespondent1Represented(respondent1Represented);

            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            CaseData responseCaseData = objectMapper.convertValue(response.getData(), CaseData.class);

            assertEquals(eaCourtLocation, responseCaseData.getEaCourtLocation());
        }

        @Test
        void shouldPopulateEaCourtLocationWhenRespondent1IsLip() {
            // Covering line 135 for respondent1LiP
            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(false);
            when(featureToggleService.isCaseProgressionEnabledAndLocationWhiteListed(any())).thenReturn(true);

            LocationRefData locationRefData = new LocationRefData();
            locationRefData.setEpimmsId("222");
            locationRefData.setSiteName("Site 2");
            locationRefData.setCourtAddress("Adr 2");
            locationRefData.setPostcode("BBB 222");
            locationRefData.setCourtLocationCode("other code");
            when(courtLocationUtils.findPreferredLocationData(any(), any()))
                .thenReturn(locationRefData);

            DynamicList transferCourtList = new DynamicList();
            DynamicListElement transferCourtElement = new DynamicListElement()
                .setLabel("Site 1 - Adr 1 - AAA 111");
            transferCourtList.setValue(transferCourtElement);

            // Using respondent1Represented(NO)
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimSubmitted()
                .respondent1Represented(NO)
                .applicant1Represented(YES)
                .transferCourtLocationList(transferCourtList)
                .build();
            caseData.setRespondent1Represented(NO);

            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            CaseData responseCaseData = objectMapper.convertValue(response.getData(), CaseData.class);

            assertEquals(YES, responseCaseData.getEaCourtLocation());
        }

        @Test
        void shouldPopulateEaCourtLocationWhenLipvLRAndDefendantNoCOnline() {
            // Covering line 160
            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(false);
            when(featureToggleService.isCaseProgressionEnabledAndLocationWhiteListed(any())).thenReturn(true);
            when(featureToggleService.isDefendantNoCOnlineForCase(any())).thenReturn(true);

            LocationRefData locationRefData = new LocationRefData();
            locationRefData.setEpimmsId("222");
            locationRefData.setSiteName("Site 2");
            locationRefData.setCourtAddress("Adr 2");
            locationRefData.setPostcode("BBB 222");
            locationRefData.setCourtLocationCode("other code");
            when(courtLocationUtils.findPreferredLocationData(any(), any()))
                .thenReturn(locationRefData);

            DynamicList transferCourtList = new DynamicList();
            DynamicListElement transferCourtElement = new DynamicListElement()
                .setLabel("Site 1 - Adr 1 - AAA 111");
            transferCourtList.setValue(transferCourtElement);
            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed()
                .applicant1Represented(NO)
                .respondent1Represented(YES)
                .transferCourtLocationList(transferCourtList)
                .build();

            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            CaseData responseCaseData = objectMapper.convertValue(response.getData(), CaseData.class);

            assertEquals(YES, responseCaseData.getEaCourtLocation());
        }

        @Test
        void shouldPopulateWhiteListing_whenNationalRolloutEnabled() {
            LocationRefData locationRefData = new LocationRefData();
            locationRefData.setEpimmsId("222");
            locationRefData.setSiteName("Site 2");
            locationRefData.setCourtAddress("Adr 2");
            locationRefData.setPostcode("BBB 222");
            locationRefData.setCourtLocationCode("other code");
            given(courtLocationUtils.findPreferredLocationData(any(), any()))
                .willReturn(locationRefData);

            CaseLocationCivil caseLocation = new CaseLocationCivil();
            caseLocation.setRegion("2");
            caseLocation.setBaseLocation("111");
            DynamicListElement transferCourtElement = new DynamicListElement(null, "Site 1 - Adr 1 - AAA 111");
            DynamicList transferCourtList = new DynamicList();
            transferCourtList.setValue(transferCourtElement);
            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed()
                .caseManagementLocation(caseLocation)
                .transferCourtLocationList(transferCourtList).build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            CaseData responseCaseData = objectMapper.convertValue(response.getData(), CaseData.class);

            assertThat(responseCaseData.getEaCourtLocation()).isEqualTo(YES);
        }

        @ParameterizedTest
        @CsvSource({
            "true, NO, NO, YES",
            "false, NO, NO, NO",
            "true, YES, NO, YES"
        })
        void shouldSetEaCourtLocationBasedOnConditions(boolean isLocationWhiteListed,
                                                       YesOrNo applicant1Represented,
                                                       YesOrNo respondent1Represented,
                                                       YesOrNo expectedEaCourtLocation) {
            DynamicListElement selectedCourt = new DynamicListElement("00002", "court 2 - 2 address - Y02 7RB");
            CaseLocationCivil caseLocation = new CaseLocationCivil();
            caseLocation.setBaseLocation(selectedCourt.getCode());
            DynamicListElement transferCourtElement = new DynamicListElement(null, "Site 1 - Adr 1 - AAA 111");
            DynamicList transferCourtList = new DynamicList();
            transferCourtList.setValue(transferCourtElement);
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDraft().build();
            caseData.setCaseManagementLocation(caseLocation);
            caseData.setRespondent1Represented(respondent1Represented);
            caseData.setApplicant1Represented(applicant1Represented);
            caseData.setTransferCourtLocationList(transferCourtList);
            LocationRefData locationRefData = new LocationRefData();
            locationRefData.setEpimmsId("222");
            locationRefData.setSiteName("Site 2");
            locationRefData.setCourtAddress("Adr 2");
            locationRefData.setPostcode("BBB 222");
            locationRefData.setCourtLocationCode("other code");
            given(courtLocationUtils.findPreferredLocationData(any(), any()))
                .willReturn(locationRefData);
            when(featureToggleService.isCaseProgressionEnabledAndLocationWhiteListed(any())).thenReturn(isLocationWhiteListed);

            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            CaseData responseCaseData = objectMapper.convertValue(response.getData(), CaseData.class);

            assertEquals(expectedEaCourtLocation, responseCaseData.getEaCourtLocation());
        }

        @Test
        void shouldCallUpdateWaCourtLocationsServiceWhenPresent_AndMintiEnabled() {
            when(featureToggleService.isMultiOrIntermediateTrackEnabled(any())).thenReturn(true);
            LocationRefData locationRefData = new LocationRefData();
            locationRefData.setEpimmsId("222");
            locationRefData.setSiteName("Site 2");
            locationRefData.setCourtAddress("Adr 2");
            locationRefData.setPostcode("BBB 222");
            locationRefData.setCourtLocationCode("other code");
            given(courtLocationUtils.findPreferredLocationData(any(), any()))
                .willReturn(locationRefData);

            CaseLocationCivil caseLocation = new CaseLocationCivil();
            caseLocation.setRegion("2");
            caseLocation.setBaseLocation("111");
            DynamicListElement transferCourtElement = new DynamicListElement(null, "Site 1 - Adr 1 - AAA 111");
            DynamicList transferCourtList = new DynamicList();
            transferCourtList.setValue(transferCourtElement);
            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed()
                .caseManagementLocation(caseLocation)
                .transferCourtLocationList(transferCourtList).build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
            handler.handle(params);
            verify(updateWaCourtLocationsService).updateCourtListingWALocations(any(), any());
        }

        @Test
        void shouldNotCallUpdateWaCourtLocationsServiceWhenNotPresent_AndMintiEnabled() {
            handler = new TransferOnlineCaseCallbackHandler(objectMapper, locationRefDataService, courtLocationUtils,
                                                            featureToggleService,
                                                            Optional.empty());
            when(featureToggleService.isMultiOrIntermediateTrackEnabled(any())).thenReturn(true);
            LocationRefData locationRefData = new LocationRefData();
            locationRefData.setEpimmsId("222");
            locationRefData.setSiteName("Site 2");
            locationRefData.setCourtAddress("Adr 2");
            locationRefData.setPostcode("BBB 222");
            locationRefData.setCourtLocationCode("other code");
            given(courtLocationUtils.findPreferredLocationData(any(), any()))
                .willReturn(locationRefData);

            CaseLocationCivil caseLocation = new CaseLocationCivil();
            caseLocation.setRegion("2");
            caseLocation.setBaseLocation("111");
            DynamicListElement transferCourtElement = new DynamicListElement(null, "Site 1 - Adr 1 - AAA 111");
            DynamicList transferCourtList = new DynamicList();
            transferCourtList.setValue(transferCourtElement);
            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed()
                .caseManagementLocation(caseLocation)
                .transferCourtLocationList(transferCourtList).build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
            handler.handle(params);
            verifyNoInteractions(updateWaCourtLocationsService);
        }
    }

    @Nested
    class SubmittedCallback {
        @Test
        void shouldReturnExpectedSubmittedCallbackResponse() {
            String newCourtLocationSiteName = "Site 2";
            LocationRefData locationRefData = new LocationRefData();
            locationRefData.setEpimmsId("222");
            locationRefData.setSiteName(newCourtLocationSiteName);
            locationRefData.setCourtAddress("Adr 2");
            locationRefData.setPostcode("BBB 222");
            locationRefData.setCourtLocationCode("other code");
            given(courtLocationUtils.findPreferredLocationData(any(), any()))
                .willReturn(locationRefData);

            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed().build();
            CallbackParams params = callbackParamsOf(caseData, SUBMITTED);
            SubmittedCallbackResponse response = (SubmittedCallbackResponse) handler.handle(params);

            String body = "<h2 class=\"govuk-heading-m\">What happens next</h2>"
                + "The case has now been transferred to "
                + newCourtLocationSiteName
                + ". If the case has moved out of your region, you will no longer see it.<br><br>";

            assertThat(response).usingRecursiveComparison().isEqualTo(
                SubmittedCallbackResponse.builder()
                    .confirmationHeader(CONFIRMATION_HEADER)
                    .confirmationBody(body)
                    .build());
        }
    }

    @ParameterizedTest
    @CsvSource({
        "ABOUT_TO_START, PENDING_CASE_ISSUED, 420219",
        "ABOUT_TO_SUBMIT, CASE_PROGRESSION, 420219",
        "ABOUT_TO_START, AWAITING_APPLICANT_INTENTION, 222",
        "ABOUT_TO_SUBMIT, AWAITING_RESPONDENT_ACKNOWLEDGEMENT, 222"
    })
    void rejectsIneligibleJudicialTransfer(CallbackType type, CaseState state, String baseLocation) {
        CaseLocationCivil location = new CaseLocationCivil();
        location.setBaseLocation(baseLocation);
        CaseData caseData = CaseDataBuilder.builder().caseManagementLocation(location).build();
        caseData.setCcdState(state);
        CallbackParams params = callbackParamsOf(caseData, CaseEvent.JUDGE_TRANSFER_ONLINE_CASE, type);

        var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

        assertThat(response.getErrors()).hasSize(1);
        verifyNoInteractions(locationRefDataService, courtLocationUtils);
    }

    @ParameterizedTest
    @CsvSource({
        "420219, Select a different hearing court location to transfer!",
        "'', The selected hearing court could not be found. Select a hearing court again."
    })
    void rejectsJudicialTransferWithoutLocalDestination(String epimmsId, String expectedError) {
        CaseLocationCivil location = new CaseLocationCivil();
        location.setBaseLocation("420219");
        CaseData caseData = CaseDataBuilder.builder().caseManagementLocation(location).build();
        caseData.setCcdState(CaseState.AWAITING_APPLICANT_INTENTION);
        if (!epimmsId.isEmpty()) {
            LocationRefData destination = new LocationRefData();
            destination.setEpimmsId(epimmsId);
            given(courtLocationUtils.findPreferredLocationData(any(), any())).willReturn(destination);
        }
        CallbackParams params = callbackParamsOf(caseData, CaseEvent.JUDGE_TRANSFER_ONLINE_CASE, ABOUT_TO_SUBMIT);

        var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

        assertThat(response.getErrors()).containsExactly(expectedError);
    }

    @Test
    void handleEventsReturnsTheExpectedCallbackEvent() {
        assertThat(handler.handledEvents()).containsExactly(CaseEvent.TRANSFER_ONLINE_CASE, CaseEvent.JUDGE_TRANSFER_ONLINE_CASE);
    }
}
