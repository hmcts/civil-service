package uk.gov.hmcts.reform.civil.service.hearings;

import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static uk.gov.hmcts.reform.civil.utils.ElementUtils.element;

import com.fasterxml.jackson.databind.ObjectMapper;
import feign.FeignException;
import lombok.SneakyThrows;
import org.camunda.bpm.client.exception.NotFoundException;
import org.camunda.bpm.client.exception.RestException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jackson2.autoconfigure.Jackson2AutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.config.ManageCaseBaseUrlConfiguration;
import uk.gov.hmcts.reform.civil.config.PaymentsConfiguration;
import uk.gov.hmcts.reform.civil.crd.model.Category;
import uk.gov.hmcts.reform.civil.crd.model.CategorySearchResult;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.enums.dq.Language;
import uk.gov.hmcts.reform.civil.enums.hearing.CategoryType;
import uk.gov.hmcts.reform.civil.exceptions.CaseNotFoundException;
import uk.gov.hmcts.reform.civil.exceptions.NotEarlyAdopterCourtException;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.Party;
import uk.gov.hmcts.reform.civil.model.UnavailableDate;
import uk.gov.hmcts.reform.civil.model.caseflags.Flags;
import uk.gov.hmcts.reform.civil.model.defaultjudgment.CaseLocationCivil;
import uk.gov.hmcts.reform.civil.model.dq.Applicant1DQ;
import uk.gov.hmcts.reform.civil.model.dq.Hearing;
import uk.gov.hmcts.reform.civil.model.dq.Respondent1DQ;
import uk.gov.hmcts.reform.civil.model.dq.WelshLanguageRequirements;
import uk.gov.hmcts.reform.civil.model.hearingvalues.CaseCategoryModel;
import uk.gov.hmcts.reform.civil.model.hearingvalues.HearingLocationModel;
import uk.gov.hmcts.reform.civil.model.hearingvalues.IndividualDetailsModel;
import uk.gov.hmcts.reform.civil.model.hearingvalues.JudiciaryModel;
import uk.gov.hmcts.reform.civil.model.hearingvalues.OrganisationDetailsModel;
import uk.gov.hmcts.reform.civil.model.hearingvalues.PartyDetailsModel;
import uk.gov.hmcts.reform.civil.model.genapplication.GAInformOtherParty;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.enums.hearing.PartyType;
import uk.gov.hmcts.reform.civil.model.genapplication.GASolicitorDetailsGAspec;
import uk.gov.hmcts.reform.civil.model.genapplication.GAApplicationType;
import uk.gov.hmcts.reform.civil.enums.dq.GeneralApplicationTypes;
import uk.gov.hmcts.reform.civil.model.common.Element;
import java.util.Map;
import uk.gov.hmcts.reform.civil.model.hearingvalues.ServiceHearingValuesModel;
import uk.gov.hmcts.reform.civil.model.hearingvalues.VocabularyModel;
import uk.gov.hmcts.reform.civil.prd.model.Organisation;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.sampledata.PartyBuilder;
import uk.gov.hmcts.reform.civil.service.CategoryService;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.civil.service.EarlyAdoptersService;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.civil.service.OrganisationService;
import uk.gov.hmcts.reform.civil.utils.CaseFlagsInitialiser;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.enums.CaseCategory.UNSPEC_CLAIM;
import static uk.gov.hmcts.reform.civil.enums.dq.UnavailableDateType.SINGLE_DATE;
import static uk.gov.hmcts.reform.civil.enums.hearing.HMCLocationType.COURT;
import static uk.gov.hmcts.reform.civil.enums.hearing.PartyType.IND;
import static uk.gov.hmcts.reform.civil.enums.hearing.PartyType.ORG;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.CaseFlagsMapper.getCaseFlags;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.ScreenFlowMapper.getScreenFlow;
import static uk.gov.hmcts.reform.civil.utils.ElementUtils.wrapElements;

@ExtendWith(SpringExtension.class)
@SpringBootTest(classes = {
    Jackson2AutoConfiguration.class
})
public class HearingValuesServiceTest {

    @Mock
    private CoreCaseDataService caseDataService;
    @Mock
    private CaseDetailsConverter caseDetailsConverter;
    @Mock
    private ManageCaseBaseUrlConfiguration manageCaseBaseUrlConfiguration;
    @Mock
    private PaymentsConfiguration paymentsConfiguration;
    @Mock
    private CaseCategoriesService caseCategoriesService;
    @Mock
    private CategoryService categoryService;
    @Mock
    private OrganisationService organisationService;
    @Mock
    private CaseFlagsInitialiser caseFlagsInitialiser;
    @Mock
    private EarlyAdoptersService earlyAdoptersService;
    @Mock
    private FeatureToggleService featuretoggleService;

    @Autowired
    private ObjectMapper mapper;

    @InjectMocks
    private HearingValuesService hearingValuesService;

    private static final String APPLICANT_ORG_ID = "QWERTY A";
    private static final String RESPONDENT_ONE_ORG_ID = "QWERTY R";
    private static final String APPLICANT_LR_ORG_NAME = "Applicant LR Org name";
    private static final String RESPONDENT_ONE_LR_ORG_NAME = "Respondent 1 LR Org name";
    private static final String BASE_LOCATION_ID = "1234";
    private static final String WELSH_REGION_ID = "7";

    @BeforeEach
    void prepare() {
        ReflectionTestUtils.setField(hearingValuesService, "mapper", mapper);
        when(earlyAdoptersService.isPartOfHmcLipEarlyAdoptersRollout(any(CaseData.class))).thenReturn(true);
    }

    @Test
    void shouldReturnExpectedHearingValuesWhenCaseDataIsReturned() throws Exception {
        WelshLanguageRequirements applicant1WelshLang = new WelshLanguageRequirements();
        applicant1WelshLang.setCourt(Language.ENGLISH);
        Applicant1DQ applicant1DQ = new Applicant1DQ();
        applicant1DQ.setApplicant1DQLanguage(applicant1WelshLang);
        WelshLanguageRequirements respondent1WelshLang = new WelshLanguageRequirements();
        respondent1WelshLang.setCourt(Language.WELSH);
        Respondent1DQ respondent1DQ = new Respondent1DQ();
        respondent1DQ.setRespondent1DQLanguage(respondent1WelshLang);

        Long caseId = 1L;
        CaseData caseData = CaseDataBuilder.builder()
            .atStateClaimIssued()
            .caseReference(caseId)
            .caseAccessCategory(UNSPEC_CLAIM)
            .caseManagementLocation(new CaseLocationCivil().setBaseLocation(BASE_LOCATION_ID)
                                        .setRegion(WELSH_REGION_ID))
            .applicant1DQ(applicant1DQ)
            .respondent1DQ(respondent1DQ)
            .build();
        Flags flags = new Flags();
        flags.setPartyName("party name");
        Party applicant1 = caseData.getApplicant1();
        applicant1.setFlags(flags);
        caseData.setApplicant1(applicant1);
        CaseDetails caseDetails = CaseDetails.builder()
            .data(caseData.toMap(mapper))
            .id(caseId).build();

        when(caseDataService.getCase(caseId)).thenReturn(caseDetails);
        when(caseDetailsConverter.toCaseData(caseDetails.getData())).thenReturn(caseData);
        when(organisationService.findOrganisationById(APPLICANT_ORG_ID))
            .thenReturn(Optional.of(new Organisation()
                                        .setName(APPLICANT_LR_ORG_NAME)
                                        ));
        when(organisationService.findOrganisationById(RESPONDENT_ONE_ORG_ID))
            .thenReturn(Optional.of(new Organisation()
                                        .setName(RESPONDENT_ONE_LR_ORG_NAME)
                                        ));
        given(manageCaseBaseUrlConfiguration.getManageCaseBaseUrl()).willReturn("http://localhost:3333");
        given(paymentsConfiguration.getSiteId()).willReturn("AAA7");

        Category inPerson = hearingChannel("INTER", "In Person");
        Category video = hearingChannel("VID", "Video");
        Category telephone = hearingChannel("TEL", "Telephone");
        CategorySearchResult categorySearchResult = new CategorySearchResult();
        categorySearchResult.setCategories(List.of(inPerson, video, telephone));

        when(categoryService.findCategoryByCategoryIdAndServiceId(anyString(), eq("HearingChannel"), anyString())).thenReturn(
            Optional.of(categorySearchResult));

        HearingLocationModel expectedLocation = new HearingLocationModel();
        expectedLocation.setLocationId(BASE_LOCATION_ID);
        expectedLocation.setLocationType(COURT);
        List<HearingLocationModel> expectedHearingLocation = List.of(expectedLocation);

        JudiciaryModel expectedJudiciary = new JudiciaryModel();

        List<CaseCategoryModel> expectedCaseCategories = getExpectedCaseCategories();
        VocabularyModel vocabularyModel = new VocabularyModel();
        ServiceHearingValuesModel expected = new ServiceHearingValuesModel();
        expected.setHmctsServiceID("AAA7");
        expected.setHmctsInternalCaseName("Mr. John Rambo v Mr. Sole Trader T/A Sole Trader co");
        expected.setPublicCaseName("John Rambo v Sole Trader T/A Sole Trader co");
        expected.setCaseAdditionalSecurityFlag(false);
        expected.setCaseCategories(expectedCaseCategories);
        expected.setCaseDeepLink("http://localhost:3333/cases/case-details/1");
        expected.setCaseRestrictedFlag(false);
        expected.setExternalCaseReference(null);
        expected.setCaseManagementLocationCode(BASE_LOCATION_ID);
        expected.setCaseSLAStartDate(LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd")));
        expected.setAutoListFlag(false);
        expected.setHearingType(null);
        expected.setHearingWindow(null);
        expected.setDuration(0);
        expected.setHearingPriorityType("Standard");
        expected.setNumberOfPhysicalAttendees(0);
        expected.setHearingInWelshFlag(true);
        expected.setHearingLocations(expectedHearingLocation);
        expected.setFacilitiesRequired(null);
        expected.setListingComments(null);
        expected.setHearingRequester("");
        expected.setPrivateHearingRequiredFlag(false);
        expected.setCaseInterpreterRequiredFlag(false);
        expected.setPanelRequirements(null);
        expected.setLeadJudgeContractType("");
        expected.setJudiciary(expectedJudiciary);
        expected.setHearingIsLinkedFlag(false);
        expected.setParties(getExpectedPartyModel());
        expected.setScreenFlow(getScreenFlow());
        expected.setVocabulary(List.of(vocabularyModel));
        expected.setHearingChannels(null);
        expected.setCaseFlags(getCaseFlags(caseData));

        ServiceHearingValuesModel actual = hearingValuesService.getValues(caseId, "auth");
        ServiceHearingValuesModel actualFromCaseData = hearingValuesService.getValues(caseData, "auth");

        verify(caseDetailsConverter).toCaseData(eq(caseDetails.getData()));
        verify(caseDataService, times(0)).triggerEvent(any(), any(), any());
        assertThat(actual).isEqualTo(expected);
        assertThat(actualFromCaseData).isEqualTo(expected);
    }

    @SneakyThrows
    @Test
    void shouldTriggerEventIfPartyIdMissingFromApplicant1() {
        Long caseId = 1L;
        CaseData caseData = CaseDataBuilder.builder()
            .atStateClaimIssued()
            .caseReference(caseId)
            .applicant1(new PartyBuilder().individual().build())
            .respondent1(new PartyBuilder().company().build())
            .respondent2(new PartyBuilder().company().build())
            .multiPartyClaimTwoDefendantSolicitors()
            .caseAccessCategory(UNSPEC_CLAIM)
            .caseManagementLocation(new CaseLocationCivil().setBaseLocation(BASE_LOCATION_ID)
                                        .setRegion(WELSH_REGION_ID))
            .build();
        Flags flags = new Flags();
        flags.setPartyName("party name");
        caseData.getApplicant1().setFlags(flags);
        CaseDetails caseDetails = CaseDetails.builder()
            .data(caseData.toMap(mapper))
            .id(caseId).build();

        when(caseDataService.getCase(caseId)).thenReturn(caseDetails);
        when(caseDetailsConverter.toCaseData(caseDetails.getData())).thenReturn(caseData);
        when(organisationService.findOrganisationById(APPLICANT_ORG_ID))
            .thenReturn(Optional.of(new Organisation()
                                        .setName(APPLICANT_LR_ORG_NAME)
                                        ));
        when(organisationService.findOrganisationById(RESPONDENT_ONE_ORG_ID))
            .thenReturn(Optional.of(new Organisation()
                                        .setName(RESPONDENT_ONE_LR_ORG_NAME)
                                        ));
        given(manageCaseBaseUrlConfiguration.getManageCaseBaseUrl()).willReturn("http://localhost:3333");
        given(paymentsConfiguration.getSiteId()).willReturn("AAA7");

        hearingValuesService.getValues(caseId, "auth");

        verify(caseDataService).triggerEvent(eq(caseId), eq(CaseEvent.UPDATE_MISSING_FIELDS), any());
    }

    @SneakyThrows
    @Test
    void shouldTriggerEventIfCaseFlagsMissingFromApplicant1() {
        Long caseId = 1L;
        CaseData caseData = CaseDataBuilder.builder()
            .atStateClaimIssued()
            .caseReference(caseId)
            .applicant1(new PartyBuilder().individual().build())
            .respondent1(new PartyBuilder().company().build())
            .respondent2(new PartyBuilder().company().build())
            .caseAccessCategory(UNSPEC_CLAIM)
            .caseManagementLocation(new CaseLocationCivil().setBaseLocation(BASE_LOCATION_ID)
                                        .setRegion(WELSH_REGION_ID))
            .build();
        CaseDetails caseDetails = CaseDetails.builder()
            .data(caseData.toMap(mapper))
            .id(caseId).build();

        when(caseDataService.getCase(caseId)).thenReturn(caseDetails);
        when(caseDetailsConverter.toCaseData(caseDetails.getData())).thenReturn(caseData);
        when(organisationService.findOrganisationById(APPLICANT_ORG_ID))
            .thenReturn(Optional.of(new Organisation()
                                        .setName(APPLICANT_LR_ORG_NAME)
                                        ));
        when(organisationService.findOrganisationById(RESPONDENT_ONE_ORG_ID))
            .thenReturn(Optional.of(new Organisation()
                                        .setName(RESPONDENT_ONE_LR_ORG_NAME)
                                        ));
        given(manageCaseBaseUrlConfiguration.getManageCaseBaseUrl()).willReturn("http://localhost:3333");
        given(paymentsConfiguration.getSiteId()).willReturn("AAA7");

        hearingValuesService.getValues(caseId, "auth");

        verify(caseDataService).triggerEvent(eq(caseId), eq(CaseEvent.UPDATE_MISSING_FIELDS), any());
    }

    @SneakyThrows
    @Test
    void shouldTriggerEventIfUnavailableDatesMissingFromApplicant1() {
        Long caseId = 1L;
        CaseData caseData = CaseDataBuilder.builder()
            .atStateClaimIssued()
            .caseReference(caseId)
            .applicant1(new PartyBuilder().individual().build())
            .respondent1(new PartyBuilder().company().build())
            .respondent2(new PartyBuilder().company().build())
            .multiPartyClaimTwoDefendantSolicitors()
            .caseAccessCategory(UNSPEC_CLAIM)
            .caseManagementLocation(new CaseLocationCivil().setBaseLocation(BASE_LOCATION_ID)
                                        .setRegion(WELSH_REGION_ID))
            .build();
        CaseDetails caseDetails = CaseDetails.builder()
            .data(caseData.toMap(mapper))
            .id(caseId).build();

        when(caseDataService.getCase(caseId)).thenReturn(caseDetails);
        when(caseDetailsConverter.toCaseData(caseDetails.getData())).thenReturn(caseData);
        when(organisationService.findOrganisationById(APPLICANT_ORG_ID))
            .thenReturn(Optional.of(new Organisation()
                                        .setName(APPLICANT_LR_ORG_NAME)
                                        ));
        when(organisationService.findOrganisationById(RESPONDENT_ONE_ORG_ID))
            .thenReturn(Optional.of(new Organisation()
                                        .setName(RESPONDENT_ONE_LR_ORG_NAME)
                                        ));
        given(manageCaseBaseUrlConfiguration.getManageCaseBaseUrl()).willReturn("http://localhost:3333");
        given(paymentsConfiguration.getSiteId()).willReturn("AAA7");

        hearingValuesService.getValues(caseId, "auth");

        verify(caseDataService).triggerEvent(eq(caseId), eq(CaseEvent.UPDATE_MISSING_FIELDS), any());
    }

    @Test
    void shouldNotTriggerEventIfPartyIdCaseFlagsUnavailableDatesExistsForApplicant1() {
        WelshLanguageRequirements applicant1WelshLang = new WelshLanguageRequirements();
        applicant1WelshLang.setCourt(Language.ENGLISH);
        UnavailableDate unavailableDate1 = new UnavailableDate();
        unavailableDate1.setUnavailableDateType(SINGLE_DATE);
        unavailableDate1.setDate(LocalDate.of(2023, 10, 20));
        Hearing applicant1Hearing = new Hearing();
        applicant1Hearing.setUnavailableDates(wrapElements(List.of(unavailableDate1)));
        Applicant1DQ applicant1DQ = new Applicant1DQ();
        applicant1DQ.setApplicant1DQLanguage(applicant1WelshLang);
        applicant1DQ.setApplicant1DQHearing(applicant1Hearing);
        WelshLanguageRequirements respondent1WelshLang = new WelshLanguageRequirements();
        respondent1WelshLang.setCourt(Language.WELSH);
        UnavailableDate unavailableDate2 = new UnavailableDate();
        unavailableDate2.setUnavailableDateType(SINGLE_DATE);
        unavailableDate2.setDate(LocalDate.of(2023, 10, 20));
        Hearing respondent1Hearing = new Hearing();
        respondent1Hearing.setUnavailableDates(wrapElements(List.of(unavailableDate2)));
        Respondent1DQ respondent1DQ = new Respondent1DQ();
        respondent1DQ.setRespondent1DQLanguage(respondent1WelshLang);
        respondent1DQ.setRespondent1DQHearing(respondent1Hearing);

        Long caseId = 1L;
        CaseData caseData = CaseDataBuilder.builder()
            .atStateClaimIssued()
            .caseReference(caseId)
            .applicant1(new PartyBuilder().individual().build())
            .respondent1(new PartyBuilder().company().build())
            .caseAccessCategory(UNSPEC_CLAIM)
            .caseManagementLocation(new CaseLocationCivil().setBaseLocation(BASE_LOCATION_ID)
                                        .setRegion(WELSH_REGION_ID))
            .applicant1DQ(applicant1DQ)
            .respondent1DQ(respondent1DQ)
            .build();
        CaseDetails caseDetails = CaseDetails.builder()
            .data(caseData.toMap(mapper))
            .id(caseId).build();

        when(caseDataService.getCase(caseId)).thenReturn(caseDetails);
        when(caseDetailsConverter.toCaseData(caseDetails.getData())).thenReturn(caseData);
        when(organisationService.findOrganisationById(APPLICANT_ORG_ID))
            .thenReturn(Optional.of(new Organisation()
                                        .setName(APPLICANT_LR_ORG_NAME)
                                        ));
        when(organisationService.findOrganisationById(RESPONDENT_ONE_ORG_ID))
            .thenReturn(Optional.of(new Organisation()
                                        .setName(RESPONDENT_ONE_LR_ORG_NAME)
                                        ));
        given(manageCaseBaseUrlConfiguration.getManageCaseBaseUrl()).willReturn("http://localhost:3333");
        given(paymentsConfiguration.getSiteId()).willReturn("AAA7");

        verify(caseDataService, times(0))
            .triggerEvent(eq(caseId), eq(CaseEvent.UPDATE_MISSING_FIELDS), any());
    }

    @SneakyThrows
    @Test
    void shouldThrowFeinExceptionIfCaseDataServiceThrowsException() {
        WelshLanguageRequirements applicant1WelshLang = new WelshLanguageRequirements();
        applicant1WelshLang.setCourt(Language.ENGLISH);
        Applicant1DQ applicant1DQ = new Applicant1DQ();
        applicant1DQ.setApplicant1DQLanguage(applicant1WelshLang);
        WelshLanguageRequirements respondent1WelshLang = new WelshLanguageRequirements();
        respondent1WelshLang.setCourt(Language.WELSH);
        Respondent1DQ respondent1DQ = new Respondent1DQ();
        respondent1DQ.setRespondent1DQLanguage(respondent1WelshLang);
        CaseData caseData = CaseDataBuilder.builder()
            .atStateClaimIssued()
            .applicant1(new PartyBuilder().individual().build())
            .respondent1(new PartyBuilder().company().build())
            .respondent2(new PartyBuilder().company().build())
            .caseAccessCategory(UNSPEC_CLAIM)
            .caseManagementLocation(new CaseLocationCivil().setBaseLocation(BASE_LOCATION_ID)
                                        .setRegion(WELSH_REGION_ID))
            .applicant1DQ(applicant1DQ)
            .respondent1DQ(respondent1DQ)
            .build();
        Long caseId = 1L;
        CaseDetails caseDetails = CaseDetails.builder()
            .data(caseData.toMap(mapper))
            .id(caseId).build();

        when(caseDataService.getCase(caseId)).thenReturn(caseDetails);
        when(caseDetailsConverter.toCaseData(caseDetails.getData())).thenReturn(caseData);
        doThrow(FeignException.GatewayTimeout.class)
            .when(caseDataService).triggerEvent(any(), any(), any());

        assertThrows(FeignException.GatewayTimeout.class, () -> hearingValuesService.getValues(caseId, "auth"));
    }

    @NotNull
    private List<CaseCategoryModel> getExpectedCaseCategories() {
        CaseCategoryModel caseType = new CaseCategoryModel();
        caseType.setCategoryParent("");
        caseType.setCategoryType(CategoryType.CASE_TYPE);
        caseType.setCategoryValue("AAA7-SMALL_CLAIM");
        CaseCategoryModel caseSubtype = new CaseCategoryModel();
        caseSubtype.setCategoryParent("AAA7-SMALL_CLAIM");
        caseSubtype.setCategoryType(CategoryType.CASE_SUBTYPE);
        caseSubtype.setCategoryValue("AAA7-SMALL_CLAIM");

        List<CaseCategoryModel> expectedCaseCategories = List.of(caseType, caseSubtype);

        when(caseCategoriesService.getCaseCategoriesFor(eq(CategoryType.CASE_TYPE), any(),  any())).thenReturn(
            caseType
        );
        when(caseCategoriesService.getCaseCategoriesFor(eq(CategoryType.CASE_SUBTYPE), any(),  any())).thenReturn(
            caseSubtype
        );
        return expectedCaseCategories;
    }

    @Test
    @SneakyThrows
    void shouldReturnExpectedHearingValuesWhenCaseDataIs() {
        var caseId = 1L;

        doThrow(new NotFoundException("", new RestException("", "", 500))).when(caseDataService).getCase(caseId);

        assertThrows(
            CaseNotFoundException.class,
            () -> hearingValuesService.getValues(caseId, "auth"));
    }

    @Nested
    class EarlyAdopter {
        Applicant1DQ applicant1DQ;
        Respondent1DQ respondent1DQ;

        @BeforeEach
        void setup() {
            WelshLanguageRequirements applicant1WelshLang = new WelshLanguageRequirements();
            applicant1WelshLang.setCourt(Language.ENGLISH);
            applicant1DQ = new Applicant1DQ();
            applicant1DQ.setApplicant1DQLanguage(applicant1WelshLang);
            WelshLanguageRequirements respondent1WelshLang = new WelshLanguageRequirements();
            respondent1WelshLang.setCourt(Language.WELSH);
            respondent1DQ = new Respondent1DQ();
            respondent1DQ.setRespondent1DQLanguage(respondent1WelshLang);
            when(organisationService.findOrganisationById(APPLICANT_ORG_ID))
                .thenReturn(Optional.of(new Organisation()
                                            .setName(APPLICANT_LR_ORG_NAME)
                                            ));
            when(organisationService.findOrganisationById(RESPONDENT_ONE_ORG_ID))
                .thenReturn(Optional.of(new Organisation()
                                            .setName(RESPONDENT_ONE_LR_ORG_NAME)
                                            ));
            given(manageCaseBaseUrlConfiguration.getManageCaseBaseUrl()).willReturn("http://localhost:3333");
            given(paymentsConfiguration.getSiteId()).willReturn("AAA7");

            Category inPerson = hearingChannel("INTER", "In Person");
            Category video = hearingChannel("VID", "Video");
            Category telephone = hearingChannel("TEL", "Telephone");
            CategorySearchResult categorySearchResult = new CategorySearchResult();
            categorySearchResult.setCategories(List.of(inPerson, video, telephone));
            when(categoryService.findCategoryByCategoryIdAndServiceId(anyString(), eq("HearingChannel"), anyString())).thenReturn(
                Optional.of(categorySearchResult));
        }

        @SneakyThrows
        @Test
        void shouldThrowErrorIfLocationIsNotWhiteListed() {
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimIssued()
                .caseAccessCategory(UNSPEC_CLAIM)
                .caseManagementLocation(new CaseLocationCivil().setBaseLocation(BASE_LOCATION_ID)
                                            .setRegion(WELSH_REGION_ID))
                .applicant1Represented(YesOrNo.NO)
                .applicant1DQ(applicant1DQ)
                .respondent1DQ(respondent1DQ)
                .build();
            Flags flags = new Flags();
            flags.setPartyName("party name");
            Party applicant1 = caseData.getApplicant1();
            applicant1.setFlags(flags);
            caseData.setApplicant1(applicant1);

            Long caseId = 1L;
            CaseDetails caseDetails = CaseDetails.builder()
                .data(caseData.toMap(mapper))
                .id(caseId).build();
            when(caseDataService.getCase(caseId)).thenReturn(caseDetails);
            when(caseDetailsConverter.toCaseData(caseDetails.getData())).thenReturn(caseData);
            when(earlyAdoptersService.isPartOfHmcLipEarlyAdoptersRollout(any(CaseData.class))).thenReturn(false);

            assertThrows(NotEarlyAdopterCourtException.class, () -> hearingValuesService.getValues(caseId, "auth"));
        }

        @Test
        void shouldThrowNotThrowErrorIfLocationIsWhiteListed() {
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimIssued()
                .caseAccessCategory(UNSPEC_CLAIM)
                .caseManagementLocation(new CaseLocationCivil().setBaseLocation(BASE_LOCATION_ID)
                                            .setRegion(WELSH_REGION_ID))
                .applicant1DQ(applicant1DQ)
                .respondent1DQ(respondent1DQ)
                .build();
            Flags flags = new Flags();
            flags.setPartyName("party name");
            Party applicant1 = caseData.getApplicant1();
            applicant1.setFlags(flags);
            caseData.setApplicant1(applicant1);

            Long caseId = 1L;
            CaseDetails caseDetails = CaseDetails.builder()
                .data(caseData.toMap(mapper))
                .id(caseId).build();
            when(caseDataService.getCase(caseId)).thenReturn(caseDetails);
            when(caseDetailsConverter.toCaseData(caseDetails.getData())).thenReturn(caseData);
            when(earlyAdoptersService.isPartOfHmcLipEarlyAdoptersRollout(any(CaseData.class))).thenReturn(true);

            assertDoesNotThrow(() -> hearingValuesService.getValues(caseId, "auth"));
        }

        @SneakyThrows
        @Test
        void shouldNotThrowErrorIfLocationIsNotWhiteListedButWelshEnabled() {
            when(featuretoggleService.isWelshEnabledForMainCase()).thenReturn(true);
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimIssued()
                .caseAccessCategory(UNSPEC_CLAIM)
                .caseManagementLocation(new CaseLocationCivil().setBaseLocation(BASE_LOCATION_ID)
                                            .setRegion(WELSH_REGION_ID))
                .applicant1Represented(YesOrNo.NO)
                .applicant1DQ(applicant1DQ)
                .respondent1DQ(respondent1DQ)
                .build();
            Flags flags = new Flags();
            flags.setPartyName("party name");
            Party applicant1 = caseData.getApplicant1();
            applicant1.setFlags(flags);
            caseData.setApplicant1(applicant1);

            Long caseId = 1L;
            CaseDetails caseDetails = CaseDetails.builder()
                .data(caseData.toMap(mapper))
                .id(caseId).build();
            when(caseDataService.getCase(caseId)).thenReturn(caseDetails);
            when(caseDetailsConverter.toCaseData(caseDetails.getData())).thenReturn(caseData);
            when(earlyAdoptersService.isPartOfHmcLipEarlyAdoptersRollout(any(CaseData.class))).thenReturn(false);

            assertDoesNotThrow(() -> hearingValuesService.getValues(caseId, "auth"));
        }

        @SneakyThrows
        @Test
        void shouldNotThrowErrorIfApplicantLiPPresent() {
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimIssued()
                .caseAccessCategory(UNSPEC_CLAIM)
                .caseManagementLocation(new CaseLocationCivil().setBaseLocation(BASE_LOCATION_ID)
                                            .setRegion(WELSH_REGION_ID))
                .applicant1Represented(YesOrNo.NO)
                .applicant1DQ(applicant1DQ)
                .respondent1DQ(respondent1DQ)
                .build();
            Flags flags = new Flags();
            flags.setPartyName("party name");
            Party applicant1 = caseData.getApplicant1();
            applicant1.setFlags(flags);
            caseData.setApplicant1(applicant1);

            Long caseId = 1L;
            CaseDetails caseDetails = CaseDetails.builder()
                .data(caseData.toMap(mapper))
                .id(caseId).build();
            when(caseDataService.getCase(caseId)).thenReturn(caseDetails);
            when(caseDetailsConverter.toCaseData(caseDetails.getData())).thenReturn(caseData);

            when(earlyAdoptersService.isPartOfHmcLipEarlyAdoptersRollout(any(CaseData.class))).thenReturn(true);
            assertDoesNotThrow(() -> hearingValuesService.getValues(caseId, "auth"));
        }

        @SneakyThrows
        @Test
        void shouldNotThrowErrorIfRespondentLiPPresentAndHmcLipToggleOn() {
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimIssued()
                .caseAccessCategory(UNSPEC_CLAIM)
                .caseManagementLocation(new CaseLocationCivil().setBaseLocation(BASE_LOCATION_ID)
                                            .setRegion(WELSH_REGION_ID))
                .respondent1Represented(YesOrNo.NO)
                .applicant1DQ(applicant1DQ)
                .respondent1DQ(respondent1DQ)
                .build();
            Flags flags = new Flags();
            flags.setPartyName("party name");
            Party applicant1 = caseData.getApplicant1();
            applicant1.setFlags(flags);
            caseData.setApplicant1(applicant1);

            Long caseId = 1L;
            CaseDetails caseDetails = CaseDetails.builder()
                .data(caseData.toMap(mapper))
                .id(caseId).build();
            when(caseDataService.getCase(caseId)).thenReturn(caseDetails);
            when(caseDetailsConverter.toCaseData(caseDetails.getData())).thenReturn(caseData);

            when(earlyAdoptersService.isPartOfHmcLipEarlyAdoptersRollout(any(CaseData.class))).thenReturn(true);
            assertDoesNotThrow(() -> hearingValuesService.getValues(caseId, "auth"));
        }

        @SneakyThrows
        @Test
        void shouldNotThrowErrorIfRespondent2LiPPresentAndHmcLipEnabled() {
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimIssued()
                .caseAccessCategory(UNSPEC_CLAIM)
                .caseManagementLocation(new CaseLocationCivil().setBaseLocation(BASE_LOCATION_ID)
                                            .setRegion(WELSH_REGION_ID))
                .respondent2Represented(YesOrNo.NO)
                .applicant1DQ(applicant1DQ)
                .respondent1DQ(respondent1DQ)
                .build();
            Flags flags = new Flags();
            flags.setPartyName("party name");
            Party applicant1 = caseData.getApplicant1();
            applicant1.setFlags(flags);
            caseData.setApplicant1(applicant1);

            Long caseId = 1L;
            CaseDetails caseDetails = CaseDetails.builder()
                .data(caseData.toMap(mapper))
                .id(caseId).build();
            when(caseDataService.getCase(caseId)).thenReturn(caseDetails);
            when(caseDetailsConverter.toCaseData(caseDetails.getData())).thenReturn(caseData);

            when(earlyAdoptersService.isPartOfHmcLipEarlyAdoptersRollout(any(CaseData.class))).thenReturn(true);
            assertDoesNotThrow(() -> hearingValuesService.getValues(caseId, "auth"));
        }

        @SneakyThrows
        @Test
        void shouldNotThrowErrorIfNoLiPPresent() {
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimIssued()
                .caseAccessCategory(UNSPEC_CLAIM)
                .caseManagementLocation(new CaseLocationCivil().setBaseLocation(BASE_LOCATION_ID)
                                            .setRegion(WELSH_REGION_ID))
                .applicant1DQ(applicant1DQ)
                .respondent1DQ(respondent1DQ)
                .build();
            Flags flags = new Flags();
            flags.setPartyName("party name");
            Party applicant1 = caseData.getApplicant1();
            applicant1.setFlags(flags);
            caseData.setApplicant1(applicant1);

            Long caseId = 1L;
            CaseDetails caseDetails = CaseDetails.builder()
                .data(caseData.toMap(mapper))
                .id(caseId).build();
            when(caseDataService.getCase(caseId)).thenReturn(caseDetails);
            when(caseDetailsConverter.toCaseData(caseDetails.getData())).thenReturn(caseData);

            when(earlyAdoptersService.isPartOfHmcLipEarlyAdoptersRollout(any(CaseData.class))).thenReturn(true);
            assertDoesNotThrow(() -> hearingValuesService.getValues(caseId, "auth"));
        }

        @Test
        void shouldThrowNotThrowErrorIfEaCourtIsYes() {
            CaseData caseData = CaseDataBuilder.builder()
                .atStateClaimIssued()
                .caseAccessCategory(UNSPEC_CLAIM)
                .caseManagementLocation(new CaseLocationCivil().setBaseLocation(BASE_LOCATION_ID)
                                            .setRegion(WELSH_REGION_ID))
                .eaCourtLocation(YesOrNo.YES)
                .applicant1DQ(applicant1DQ)
                .respondent1DQ(respondent1DQ)
                .build();
            Flags flags = new Flags();
            flags.setPartyName("party name");
            Party applicant1 = caseData.getApplicant1();
            applicant1.setFlags(flags);
            caseData.setApplicant1(applicant1);

            Long caseId = 1L;
            CaseDetails caseDetails = CaseDetails.builder()
                .data(caseData.toMap(mapper))
                .id(caseId).build();
            when(caseDataService.getCase(caseId)).thenReturn(caseDetails);
            when(caseDetailsConverter.toCaseData(caseDetails.getData())).thenReturn(caseData);

            when(earlyAdoptersService.isPartOfHmcLipEarlyAdoptersRollout(any(CaseData.class))).thenReturn(true);
            assertDoesNotThrow(() -> hearingValuesService.getValues(caseId, "auth"));
        }
    }

    private List<PartyDetailsModel> getExpectedPartyModel() {
        PartyDetailsModel applicantPartyDetails = buildExpectedIndividualPartyDetails(
            "app-1-party-id",
            "John",
            "Rambo",
            "Mr. John Rambo",
            "CLAI",
            "rambo@email.com"
        );

        PartyDetailsModel applicantSolicitorParty = buildExpectedOrganisationPartyObject(
            APPLICANT_LR_ORG_NAME,
            APPLICANT_ORG_ID
        );

        PartyDetailsModel respondentPartyDetails = buildExpectedIndividualPartyDetails(
            "res-1-party-id",
            "Sole",
            "Trader",
            "Mr. Sole Trader T/A Sole Trader co",
            "DEFE",
            "sole.trader@email.com"
        );

        PartyDetailsModel respondentSolicitorParty = buildExpectedOrganisationPartyObject(
            RESPONDENT_ONE_LR_ORG_NAME,
            RESPONDENT_ONE_ORG_ID
        );

        return List.of(applicantPartyDetails, applicantSolicitorParty,
                       respondentPartyDetails, respondentSolicitorParty);
    }

    private PartyDetailsModel buildExpectedIndividualPartyDetails(String partyId, String firstName, String lastName,
                                                                  String partyName, String partyRole,
                                                                  String email) {
        PartyDetailsModel partyDetails = new PartyDetailsModel();
        partyDetails.setPartyID(partyId);
        partyDetails.setPartyType(IND);
        partyDetails.setPartyName(partyName);
        partyDetails.setPartyRole(partyRole);
        partyDetails.setIndividualDetails(buildExpectedIndividualDetails(firstName, lastName, email));
        partyDetails.setOrganisationDetails(null);
        partyDetails.setUnavailabilityDOW(null);
        partyDetails.setUnavailabilityRanges(null);
        partyDetails.setHearingSubChannel(null);
        return partyDetails;
    }

    private IndividualDetailsModel buildExpectedIndividualDetails(String firstName, String lastName, String email) {
        List<String> hearingChannelEmail = email == null ? emptyList() : List.of(email);
        IndividualDetailsModel individualDetails = new IndividualDetailsModel();
        individualDetails.setFirstName(firstName);
        individualDetails.setLastName(lastName);
        individualDetails.setInterpreterLanguage(null);
        individualDetails.setReasonableAdjustments(emptyList());
        individualDetails.setVulnerableFlag(false);
        individualDetails.setVulnerabilityDetails(null);
        individualDetails.setHearingChannelEmail(hearingChannelEmail);
        individualDetails.setHearingChannelPhone(List.of("0123456789"));
        individualDetails.setRelatedParties(emptyList());
        individualDetails.setCustodyStatus(null);
        return individualDetails;
    }

    private PartyDetailsModel buildExpectedOrganisationPartyObject(String name,
                                                                   String cftOrganisationID) {
        OrganisationDetailsModel organisationDetails = new OrganisationDetailsModel();
        organisationDetails.setName(name);
        organisationDetails.setOrganisationType(ORG.getLabel());
        organisationDetails.setCftOrganisationID(cftOrganisationID);

        PartyDetailsModel partyDetails = new PartyDetailsModel();
        partyDetails.setPartyID(cftOrganisationID);
        partyDetails.setPartyType(ORG);
        partyDetails.setPartyName(name);
        partyDetails.setPartyRole("LGRP");
        partyDetails.setIndividualDetails(null);
        partyDetails.setOrganisationDetails(organisationDetails);
        partyDetails.setUnavailabilityDOW(null);
        partyDetails.setUnavailabilityRanges(null);
        partyDetails.setHearingSubChannel(null);
        return partyDetails;
    }

    private Category hearingChannel(String key, String valueEn) {
        return new Category()
            .setCategoryKey("HearingChannel")
            .setKey(key)
            .setValueEn(valueEn)
            .setActiveFlag("Y");
    }

    @Nested
    class GeneralApplicationHearingValues {

        private static final String PARENT_CASE_REFERENCE = "1797353354248534";
        private static final Long GA_CASE_ID = 1797353413729300L;

        private CaseDetails gaCaseDetails() {
            CaseDetails details = CaseDetails.builder()
                .id(GA_CASE_ID)
                .caseTypeId("GENERALAPPLICATION")
                .build();
            return details;
        }

        private GeneralApplicationCaseData gaCaseData(GASolicitorDetailsGAspec applicant,
                                                      List<Element<GASolicitorDetailsGAspec>> respondents) {
            GeneralApplicationCaseData caseData = new GeneralApplicationCaseData();
            caseData.setParentCaseReference(PARENT_CASE_REFERENCE);
            caseData.setClaimant1PartyName("Test Inc");
            caseData.setDefendant1PartyName("Sir John Doe");
            caseData.setGeneralAppInformOtherParty(new GAInformOtherParty().setIsWithNotice(YesOrNo.YES));
            caseData.setGeneralAppType(new GAApplicationType()
                .setTypes(List.of(GeneralApplicationTypes.STRIKE_OUT, GeneralApplicationTypes.EXTEND_TIME)));
            caseData.setGeneralAppApplnSolicitor(applicant);
            caseData.setGeneralAppRespondentSolicitors(respondents);
            caseData.setCaseManagementLocation(
                new uk.gov.hmcts.reform.civil.model.genapplication.CaseLocationCivil()
                    .setBaseLocation(BASE_LOCATION_ID));
            return caseData;
        }

        private GASolicitorDetailsGAspec solicitor(String id, String forename, String surname, String email,
                                                   String orgId) {
            return new GASolicitorDetailsGAspec()
                .setId(id)
                .setForename(forename)
                .setSurname(surname == null ? Optional.empty() : Optional.of(surname))
                .setEmail(email)
                .setOrganisationIdentifier(orgId);
        }

        @BeforeEach
        void setUpGa() {
            // The parent claim is where the structured parties live, so the general application
            // path loads it. Without this the litigants are absent and only the representatives
            // are sent. DTSCCI-7415.
            CaseDetails parentDetails = CaseDetails.builder().id(Long.valueOf(PARENT_CASE_REFERENCE))
                .data(Map.of()).build();
            lenient().when(caseDataService.getCase(Long.valueOf(PARENT_CASE_REFERENCE)))
                .thenReturn(parentDetails);
            lenient().when(caseDetailsConverter.toCaseData(parentDetails.getData()))
                .thenReturn(CaseData.builder()
                                .applicant1(new Party()
                                                .setType(Party.Type.COMPANY)
                                                .setPartyID("claimant-1")
                                                .setCompanyName("Test Inc"))
                                .respondent1(new Party()
                                                 .setType(Party.Type.INDIVIDUAL)
                                                 .setPartyID("defendant-1")
                                                 .setIndividualFirstName("John")
                                                 .setIndividualLastName("Doe"))
                                .build());
            when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");
            when(manageCaseBaseUrlConfiguration.getManageCaseBaseUrl()).thenReturn("http://localhost:3333");
        }

        @Test
        void shouldSendAnIndividualAlongsideTheOrganisationForEachSolicitor() throws Exception {
            CaseDetails details = gaCaseDetails();
            GeneralApplicationCaseData caseData = gaCaseData(
                solicitor("app-1", "Applicant", "Solicitor", "app@example.com", APPLICANT_ORG_ID),
                List.of(element(solicitor("res-1", "Respondent", "Solicitor", "res@example.com",
                                          RESPONDENT_ONE_ORG_ID))));
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(caseData);

            ServiceHearingValuesModel values = hearingValuesService.getValues(GA_CASE_ID, "auth");

            // ExUI's participant attendance page lists individuals only, so an organisation on its
            // own renders no participants at all.
            // two litigants plus an organisation and an individual for each of the two solicitors
            assertThat(values.getParties()).hasSize(6);
            // two solicitor individuals plus the individual litigant from the parent claim
            assertThat(values.getParties()).filteredOn(p -> p.getPartyType() == PartyType.IND)
                .hasSize(3)
                .allSatisfy(p -> assertThat(p.getIndividualDetails()).isNotNull());
            // two solicitor organisations plus the company litigant from the parent claim
            assertThat(values.getParties()).filteredOn(p -> p.getPartyType() == PartyType.ORG)
                .hasSize(3)
                .allSatisfy(p -> assertThat(p.getOrganisationDetails()).isNotNull());
        }

        @Test
        void shouldCarryTheSolicitorNameAndEmailOntoTheIndividual() throws Exception {
            CaseDetails details = gaCaseDetails();
            GeneralApplicationCaseData caseData = gaCaseData(
                solicitor("app-1", "Ada", "Lovelace", "ada@example.com", APPLICANT_ORG_ID), List.of());
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(caseData);

            ServiceHearingValuesModel values = hearingValuesService.getValues(GA_CASE_ID, "auth");

            // the individual litigant is also IND, so pick the representative by role
            var individual = values.getParties().stream()
                .filter(p -> p.getPartyType() == PartyType.IND && "LGRP".equals(p.getPartyRole()))
                .findFirst().orElseThrow();
            assertThat(individual.getPartyName()).isEqualTo("Ada Lovelace");
            assertThat(individual.getPartyRole()).isEqualTo("LGRP");
            assertThat(individual.getIndividualDetails().getFirstName()).isEqualTo("Ada");
            assertThat(individual.getIndividualDetails().getLastName()).isEqualTo("Lovelace");
            assertThat(individual.getIndividualDetails().getHearingChannelEmail())
                .containsExactly("ada@example.com");
            // HMC needs a distinct id per party, and the solicitor id is on the organisation.
            assertThat(individual.getPartyID()).isNotEqualTo("app-1");
        }

        @Test
        void shouldSendOnlyTheOrganisation_whenTheSolicitorHasNoName() throws Exception {
            GASolicitorDetailsGAspec nameless = new GASolicitorDetailsGAspec()
                .setId("app-1").setForename(null).setSurname(null)
                .setEmail("app@example.com").setOrganisationIdentifier(APPLICANT_ORG_ID);

            CaseDetails details = gaCaseDetails();
            GeneralApplicationCaseData caseData = gaCaseData(nameless, List.of());
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(caseData);

            ServiceHearingValuesModel values = hearingValuesService.getValues(GA_CASE_ID, "auth");

            // An individual with no name is worse on a hearing request than no individual.
            // a solicitor we cannot name is left out entirely, so only the litigants remain
            assertThat(values.getParties()).hasSize(2);
            assertThat(values.getParties())
                .extracting(PartyDetailsModel::getPartyRole)
                .containsExactlyInAnyOrder("DEFE", "CLAI");
        }

        @Test
        void shouldNotFail_whenTheSurnameOptionalItselfIsNull() throws Exception {
            // The surname field is a bare Optional behind a no-args constructor, so CCD omitting
            // the property leaves the Optional null rather than empty.
            GASolicitorDetailsGAspec applicant = new GASolicitorDetailsGAspec()
                .setId("app-1")
                .setForename(null)
                .setSurname(null)
                .setEmail("app@example.com")
                .setOrganisationIdentifier(APPLICANT_ORG_ID);

            CaseDetails details = gaCaseDetails();
            GeneralApplicationCaseData caseData = gaCaseData(applicant, List.of());
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(caseData);

            ServiceHearingValuesModel values = hearingValuesService.getValues(GA_CASE_ID, "auth");

            // The point of this test is that a null Optional does not throw. The solicitor is
            // left out because we cannot name them, and the litigants still come through.
            assertThat(values.getParties())
                .extracting(PartyDetailsModel::getPartyName)
                .containsExactlyInAnyOrder("John Doe", "Test Inc")
                .doesNotContain("app@example.com");
        }

        @Test
        void shouldBuildHearingValuesForGeneralApplication_whenCaseTypeIsGeneralApplication() throws Exception {
            CaseDetails details = gaCaseDetails();
            GeneralApplicationCaseData caseData = gaCaseData(
                solicitor("app-1", "Applicant", "Solicitor", "app@example.com", APPLICANT_ORG_ID),
                List.of(element(solicitor("res-1", "Respondent", "Solicitor", "res@example.com",
                                          RESPONDENT_ONE_ORG_ID))));
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(caseData);

            ServiceHearingValuesModel result = hearingValuesService.getValues(GA_CASE_ID, "auth");

            assertThat(result).isNotNull();
            assertThat(result.getHmctsServiceID()).isEqualTo("AAA7");
            assertThat(result.getExternalCaseReference()).isEqualTo(PARENT_CASE_REFERENCE);
            assertThat(result.getCaseManagementLocationCode()).isEqualTo(BASE_LOCATION_ID);
            // Without an explicit COURT hearing location the request carries none at all, and List
            // Assist derives its own, which resolved CNBC's epimms id to the Social Security venue
            // sharing the building rather than the civil one. DTSCCI-7333.
            assertThat(result.getHearingLocations()).hasSize(1);
            assertThat(result.getHearingLocations().get(0).getLocationId()).isEqualTo(BASE_LOCATION_ID);
            assertThat(result.getHearingLocations().get(0).getLocationType())
                .isEqualTo(uk.gov.hmcts.reform.civil.enums.hearing.HMCLocationType.COURT);
            assertThat(result.getHmctsInternalCaseName())
                .isEqualTo("Test Inc v Sir John Doe (Strike out, Extend time)");
            assertThat(result.getPublicCaseName()).isEqualTo("Test Inc v Sir John Doe");
            // two litigants from the parent claim, plus an organisation and an individual for
            // each of the three solicitors
            assertThat(result.getParties()).hasSize(6);
        }

        @Test
        void shouldUseParentClaimSlaStartDate_whenTheParentHasAnIssueDate() throws Exception {
            // HMC rejects the whole hearing request without caseSLAStartDate: it is @NotNull on its
            // CaseDetails and the rejection is silent on both sides. DTSCCI-7333.
            CaseDetails parentDetails = CaseDetails.builder().id(Long.valueOf(PARENT_CASE_REFERENCE))
                .data(Map.of()).build();
            when(caseDataService.getCase(Long.valueOf(PARENT_CASE_REFERENCE))).thenReturn(parentDetails);
            when(caseDetailsConverter.toCaseData(parentDetails.getData()))
                .thenReturn(CaseData.builder().issueDate(LocalDate.of(2026, 12, 1)).build());

            CaseDetails details = gaCaseDetails();
            GeneralApplicationCaseData caseData = gaCaseData(
                solicitor("app-1", "Applicant", "Solicitor", "app@example.com", APPLICANT_ORG_ID),
                List.of());
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(caseData);

            ServiceHearingValuesModel result = hearingValuesService.getValues(GA_CASE_ID, "auth");

            assertThat(result.getCaseSLAStartDate()).isEqualTo("2026-12-01");
        }

        @Test
        void shouldFallBackToMainCaseSubmittedDate_whenTheParentHasNoDates() throws Exception {
            CaseDetails details = gaCaseDetails();
            GeneralApplicationCaseData caseData = gaCaseData(
                solicitor("app-1", "Applicant", "Solicitor", "app@example.com", APPLICANT_ORG_ID),
                List.of());
            caseData.setMainCaseSubmittedDate(LocalDateTime.of(2026, 11, 20, 9, 30));
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(caseData);

            ServiceHearingValuesModel result = hearingValuesService.getValues(GA_CASE_ID, "auth");

            assertThat(result.getCaseSLAStartDate()).isEqualTo("2026-11-20");
        }

        @Test
        void shouldNotThrow_whenNoSlaStartDateIsAvailableAnywhere() throws Exception {
            CaseDetails details = gaCaseDetails();
            GeneralApplicationCaseData caseData = gaCaseData(
                solicitor("app-1", "Applicant", "Solicitor", "app@example.com", APPLICANT_ORG_ID),
                List.of());
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(caseData);

            ServiceHearingValuesModel result = hearingValuesService.getValues(GA_CASE_ID, "auth");

            assertThat(result.getCaseSLAStartDate()).isNull();
        }

        @Test
        void shouldNotCallMainCasePath_whenCaseTypeIsGeneralApplication() throws Exception {
            CaseDetails details = gaCaseDetails();
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details))
                .thenReturn(gaCaseData(solicitor("app-1", "A", "B", "a@b.com", APPLICANT_ORG_ID), List.of()));

            hearingValuesService.getValues(GA_CASE_ID, "auth");

            // the main case path would have converted to CaseData and initialised case flags
            verify(caseDetailsConverter, never()).toCaseData(any(CaseDetails.class));
            verify(caseFlagsInitialiser, never()).initialiseCaseFlags(any(), any());
        }

        @Test
        void shouldMapApplicantAndRespondentSolicitorsAsParties() throws Exception {
            CaseDetails details = gaCaseDetails();
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(gaCaseData(
                solicitor("app-1", "Applicant", "Solicitor", "app@example.com", APPLICANT_ORG_ID),
                List.of(element(solicitor("res-1", "Respondent", "One", "res1@example.com",
                                          RESPONDENT_ONE_ORG_ID)),
                        element(solicitor("res-2", "Respondent", "Two", "res2@example.com", "ORG-2")))));

            ServiceHearingValuesModel result = hearingValuesService.getValues(GA_CASE_ID, "auth");

            // Each solicitor yields an organisation and an individual, so assert by type and role
            // rather than by position.
            assertThat(result.getParties()).hasSize(8);
            var organisations = result.getParties().stream()
                .filter(party -> party.getPartyType() == PartyType.ORG).toList();
            // three solicitor organisations, plus the company litigant from the parent claim
            assertThat(organisations).hasSize(4);
            assertThat(organisations)
                .filteredOn(party -> "LGRP".equals(party.getPartyRole()))
                .extracting(PartyDetailsModel::getPartyName)
                .containsExactlyInAnyOrder("Applicant Solicitor", "Respondent One", "Respondent Two");
            assertThat(organisations)
                .filteredOn(party -> "CLAI".equals(party.getPartyRole()))
                .extracting(PartyDetailsModel::getPartyName)
                .containsExactly("Test Inc");
            assertThat(organisations)
                .filteredOn(party -> "Applicant Solicitor".equals(party.getPartyName()))
                .allSatisfy(party -> assertThat(party.getOrganisationDetails().getCftOrganisationID())
                    .isEqualTo(APPLICANT_ORG_ID));
            // three solicitor individuals, plus the individual litigant from the parent claim
            assertThat(result.getParties()).filteredOn(party -> party.getPartyType() == PartyType.IND)
                .hasSize(4);
        }

        @Test
        // The email used to be used as the party name and reached List Assist that way on
        // 30 December 2026. A representative we cannot name is left off instead, and the
        // litigant still appears. DTSCCI-7415.
        void shouldLeaveOutASolicitorWeCannotName() throws Exception {
            CaseDetails details = gaCaseDetails();
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(gaCaseData(
                solicitor("app-1", null, null, "noname@example.com", APPLICANT_ORG_ID), List.of()));

            ServiceHearingValuesModel result = hearingValuesService.getValues(GA_CASE_ID, "auth");

            assertThat(result.getParties())
                .extracting(PartyDetailsModel::getPartyName)
                .doesNotContain("noname@example.com");
            // the solicitor is left out, so only the two litigants remain
            assertThat(result.getParties()).hasSize(2);
            assertThat(result.getParties())
                .extracting(PartyDetailsModel::getPartyRole)
                .containsExactlyInAnyOrder("DEFE", "CLAI");
        }

        @Test
        void shouldHandleMissingSolicitorsAndLocation_withoutFailing() throws Exception {
            CaseDetails details = gaCaseDetails();
            GeneralApplicationCaseData caseData = new GeneralApplicationCaseData();
            caseData.setParentCaseReference(PARENT_CASE_REFERENCE);
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(caseData);

            ServiceHearingValuesModel result = hearingValuesService.getValues(GA_CASE_ID, "auth");

            // The litigant comes from the parent claim, so a hearing still names a party even
            // when the application carries no solicitor details. Only one: with no notice
            // declaration at all the application is treated as cloaked, so the other side is
            // left off.
            assertThat(result.getParties())
                .extracting(PartyDetailsModel::getPartyName)
                .containsExactly("John Doe");
            assertThat(result.getCaseManagementLocationCode()).isNull();
            assertThat(result.getHearingLocations()).isEmpty();
            assertThat(result.getHmctsInternalCaseName()).isEqualTo("General application");
        }

        @Test
        void shouldTakeCaseCategoriesFromTheParentClaim() throws Exception {
            CaseDetails details = gaCaseDetails();
            CaseCategoryModel category = new CaseCategoryModel();
            category.setCategoryType(CategoryType.CASE_TYPE);
            category.setCategoryValue("AAA7-SMALL_CLAIM");

            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(gaCaseData(
                solicitor("app-1", "A", "B", "a@b.com", APPLICANT_ORG_ID), List.of()));
            CaseDetails parentDetails = CaseDetails.builder().id(1797353354248534L).build();
            when(caseDataService.getCase(1797353354248534L)).thenReturn(parentDetails);
            when(caseDetailsConverter.toCaseData(parentDetails.getData()))
                .thenReturn(CaseDataBuilder.builder().atStateClaimDraft().build());
            when(caseCategoriesService.getCaseCategoriesFor(eq(CategoryType.CASE_TYPE), any(), any()))
                .thenReturn(category);
            when(caseCategoriesService.getCaseCategoriesFor(eq(CategoryType.CASE_SUBTYPE), any(), any()))
                .thenReturn(null);

            ServiceHearingValuesModel result = hearingValuesService.getValues(GA_CASE_ID, "auth");

            assertThat(result.getCaseCategories()).hasSize(1);
            assertThat(result.getCaseCategories().get(0).getCategoryValue()).isEqualTo("AAA7-SMALL_CLAIM");
        }

        @Test
        void shouldReturnEmptyCaseCategories_whenParentCannotBeLoaded() throws Exception {
            CaseDetails details = gaCaseDetails();
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(gaCaseData(
                solicitor("app-1", "A", "B", "a@b.com", APPLICANT_ORG_ID), List.of()));
            when(caseDataService.getCase(1797353354248534L)).thenThrow(new RuntimeException("gone"));

            ServiceHearingValuesModel result = hearingValuesService.getValues(GA_CASE_ID, "auth");

            assertThat(result.getCaseCategories()).isNotNull().isEmpty();
        }

        @Test
        void shouldReturnEmptyCaseCategories_whenThereIsNoParentReference() throws Exception {
            CaseDetails details = gaCaseDetails();
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details))
                .thenReturn(new GeneralApplicationCaseData());

            ServiceHearingValuesModel result = hearingValuesService.getValues(GA_CASE_ID, "auth");

            assertThat(result.getCaseCategories()).isNotNull().isEmpty();
        }

        @Test
        void shouldFallBackToApplicationTypes_whenPartyNamesAreMissing() throws Exception {
            CaseDetails details = gaCaseDetails();
            GeneralApplicationCaseData caseData = gaCaseData(
                solicitor("app-1", "A", "B", "a@b.com", APPLICANT_ORG_ID), List.of());
            caseData.setClaimant1PartyName(null);
            caseData.setDefendant1PartyName(null);
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(caseData);

            ServiceHearingValuesModel result = hearingValuesService.getValues(GA_CASE_ID, "auth");

            assertThat(result.getHmctsInternalCaseName()).isEqualTo("Strike out, Extend time");
            assertThat(result.getPublicCaseName()).isNull();
        }

        @Test
        void shouldIncludeSecondDefendant_whenThereIsOne() throws Exception {
            CaseDetails details = gaCaseDetails();
            GeneralApplicationCaseData caseData = gaCaseData(
                solicitor("app-1", "A", "B", "a@b.com", APPLICANT_ORG_ID), List.of());
            caseData.setDefendant2PartyName("Jane Roe");
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(caseData);

            ServiceHearingValuesModel result = hearingValuesService.getValues(GA_CASE_ID, "auth");

            assertThat(result.getPublicCaseName()).isEqualTo("Test Inc v Sir John Doe, Jane Roe");
        }

        @Test
        void shouldNotSendRespondentSolicitors_whenTheApplicationIsWithoutNotice() throws Exception {
            CaseDetails details = gaCaseDetails();
            GeneralApplicationCaseData caseData = gaCaseData(
                solicitor("app-1", "Applicant", "Solicitor", "app@example.com", APPLICANT_ORG_ID),
                List.of(element(solicitor("res-1", "Respondent", "One", "res1@example.com",
                                          RESPONDENT_ONE_ORG_ID))));
            caseData.setGeneralAppInformOtherParty(new GAInformOtherParty().setIsWithNotice(YesOrNo.NO));
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(caseData);

            ServiceHearingValuesModel result = hearingValuesService.getValues(GA_CASE_ID, "auth");

            assertThat(result.getParties()).hasSize(3); // the applicant organisation and individual
            // Nothing on the respondent side: no CLAI litigant and no respondent
            // representative, because the application is cloaked.
            assertThat(result.getParties())
                .extracting(PartyDetailsModel::getPartyRole)
                .containsExactlyInAnyOrder("DEFE", "LGRP", "LGRP")
                .doesNotContain("CLAI");
        }

        @Test
        void shouldSendRespondentSolicitors_whenTheApplicationIsByConsent() throws Exception {
            CaseDetails details = gaCaseDetails();
            GeneralApplicationCaseData caseData = gaCaseData(
                solicitor("app-1", "Applicant", "Solicitor", "app@example.com", APPLICANT_ORG_ID),
                List.of(element(solicitor("res-1", "Respondent", "One", "res1@example.com",
                                          RESPONDENT_ONE_ORG_ID))));
            caseData.setGeneralAppInformOtherParty(new GAInformOtherParty().setIsWithNotice(YesOrNo.NO));
            caseData.setGeneralAppConsentOrder(YesOrNo.YES);
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(caseData);

            ServiceHearingValuesModel result = hearingValuesService.getValues(GA_CASE_ID, "auth");

            assertThat(result.getParties()).hasSize(6); // two litigants, plus an org and an individual per solicitor
        }

        @Test
        void shouldSendRespondentSolicitors_whenAnUncloakedApplicationWasWithoutNotice() throws Exception {
            CaseDetails details = gaCaseDetails();
            GeneralApplicationCaseData caseData = gaCaseData(
                solicitor("app-1", "Applicant", "Solicitor", "app@example.com", APPLICANT_ORG_ID),
                List.of(element(solicitor("res-1", "Respondent", "One", "res1@example.com",
                                          RESPONDENT_ONE_ORG_ID))));
            caseData.setGeneralAppInformOtherParty(new GAInformOtherParty().setIsWithNotice(YesOrNo.NO));
            caseData.setApplicationIsUncloakedOnce(YesOrNo.YES);
            when(caseDataService.getCase(GA_CASE_ID)).thenReturn(details);
            when(caseDetailsConverter.toGeneralApplicationCaseData(details)).thenReturn(caseData);

            ServiceHearingValuesModel result = hearingValuesService.getValues(GA_CASE_ID, "auth");

            assertThat(result.getParties()).hasSize(6); // two litigants, plus an org and an individual per solicitor
        }

    }

}
