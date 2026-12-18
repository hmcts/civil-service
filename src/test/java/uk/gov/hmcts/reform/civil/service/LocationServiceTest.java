package uk.gov.hmcts.reform.civil.service;

import org.apache.commons.lang3.tuple.Pair;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import uk.gov.hmcts.reform.ccd.client.model.CaseEventDetail;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.defaultjudgment.CaseLocationCivil;
import uk.gov.hmcts.reform.civil.model.dq.RequestedCourt;
import uk.gov.hmcts.reform.civil.model.dq.Respondent1DQ;
import uk.gov.hmcts.reform.civil.model.dq.Respondent2DQ;
import uk.gov.hmcts.reform.civil.referencedata.model.LocationRefData;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.sampledata.GeneralApplicationDetailsBuilder;
import uk.gov.hmcts.reform.civil.service.referencedata.LocationReferenceDataService;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static uk.gov.hmcts.reform.civil.enums.CaseCategory.SPEC_CLAIM;
import static uk.gov.hmcts.reform.civil.model.Party.Type.INDIVIDUAL;
import static uk.gov.hmcts.reform.civil.service.referencedata.LocationReferenceDataService.CIVIL_NATIONAL_BUSINESS_CENTRE;

@SpringBootTest(classes = {
    LocationService.class
})
class LocationServiceTest {

    @Autowired
    private LocationService service;

    @MockitoBean
    private CoreCaseEventDataService coreCaseEventDataService;

    @MockitoBean
    private LocationReferenceDataService locationRefDataService;

    private static final Respondent1DQ respondent1DQ;
    private static final Respondent2DQ respondent2DQ;

    static {
        CaseLocationCivil location1 = new CaseLocationCivil();
        location1.setRegion("2");
        location1.setBaseLocation("11111");
        RequestedCourt requestedCourt1 = new RequestedCourt();
        requestedCourt1.setResponseCourtCode("respondent1DQRequestedCourt");
        requestedCourt1.setCaseLocation(location1);
        respondent1DQ = new Respondent1DQ();
        respondent1DQ.setRespondent1DQRequestedCourt(requestedCourt1);

        CaseLocationCivil location2 = new CaseLocationCivil();
        location2.setRegion("3");
        location2.setBaseLocation("22222");
        RequestedCourt requestedCourt2 = new RequestedCourt();
        requestedCourt2.setResponseCourtCode("respondent2DQRequestedCourt");
        requestedCourt2.setCaseLocation(location2);
        respondent2DQ = new Respondent2DQ();
        respondent2DQ.setRespondent2DQRequestedCourt(requestedCourt2);
    }

    @Test
    void shouldThrowException_whenApplicationMadeAfterSDOMainCaseCMLNotInRefData() {
        CaseData caseData = GeneralApplicationDetailsBuilder.builder()
            .getCaseDataForWorkAllocation(CaseState.CASE_PROGRESSION, SPEC_CLAIM, INDIVIDUAL, null, respondent1DQ,
                                          respondent2DQ
            );
        when(locationRefDataService.getCourtLocationsByEpimmsIdWithCML(any(), any(), any())).thenReturn(new ArrayList<>(List.of()));

        assertThrows(IllegalArgumentException.class, () -> service.getWorkAllocationLocation(caseData, "authToken"));
    }

    @Test
    void shouldThrowException_whenApplicationMadeAfterSDOMainCaseCMLNotInRefDataCaseDiscontinued() {
        CaseData caseData = GeneralApplicationDetailsBuilder.builder()
            .getCaseDataForWorkAllocation(CaseState.CASE_DISCONTINUED, SPEC_CLAIM, INDIVIDUAL, null, respondent1DQ,
                                          respondent2DQ).toBuilder()
            .previousCCDState(null).build();
        when(locationRefDataService.getCourtLocationsByEpimmsIdWithCML(any(), any(), any())).thenReturn(new ArrayList<>(List.of()));

        assertThrows(IllegalArgumentException.class, () -> service.getWorkAllocationLocation(caseData, "authToken"));
    }

    @Test
    void shouldThrowException_whenApplicationMadeAfterSDOMainCaseCMLNotInCaseData() {
        CaseData caseData = CaseDataBuilder.builder().build();
        when(locationRefDataService.getCourtLocationsByEpimmsIdWithCML(any(), any(), any())).thenReturn(new ArrayList<>(List.of()));

        assertThrows(IllegalArgumentException.class, () -> service.getWorkAllocationLocation(caseData, "authToken"));
    }

    @ParameterizedTest
    @CsvSource({"xxxxx, false",
        CIVIL_NATIONAL_BUSINESS_CENTRE + ", true"})
    void shouldNotThrowException_whenApplicationMadeAfterSDOMainCaseCMLInRefData(String siteName, boolean isCcmccLocation) {
        CaseData caseData = GeneralApplicationDetailsBuilder.builder()
            .getCaseDataForWorkAllocation(CaseState.CASE_DISCONTINUED, SPEC_CLAIM, INDIVIDUAL, null, respondent1DQ,
                                          respondent2DQ).toBuilder()
            .previousCCDState(null).build();
        when(locationRefDataService.getCourtLocationsByEpimmsIdWithCML(any(), any(), eq("AAA6")))
            .thenReturn(getSampleCourLocationsRefObjectPostSdoNotInRefData(siteName));

        final Pair<uk.gov.hmcts.reform.civil.model.genapplication.CaseLocationCivil, Boolean> location =
            service.getWorkAllocationLocation(caseData, "authToken");
        assertEquals(getExpectedGACaseLocation(siteName), location.getLeft());
        assertEquals(isCcmccLocation, location.getRight());
    }

    @ParameterizedTest
    @EnumSource(value = CaseState.class, names = {"IN_MEDIATION", "JUDICIAL_REFERRAL"})
    void shouldAllocateToCnbc_whenApplicationMadeBeforeSdo(CaseState state) {
        CaseData caseData = GeneralApplicationDetailsBuilder.builder()
            .getCaseDataForWorkAllocation(state, SPEC_CLAIM, INDIVIDUAL, null, respondent1DQ, respondent2DQ);
        when(coreCaseEventDataService.getEventsForCase(caseData.getCcdCaseReference().toString()))
            .thenReturn(List.of());
        when(locationRefDataService.getCnbcLocation("authToken", "AAA6"))
            .thenReturn(getSampleCourLocationsRefObjectPostSdoNotInRefData(CIVIL_NATIONAL_BUSINESS_CENTRE).getFirst());

        Pair<uk.gov.hmcts.reform.civil.model.genapplication.CaseLocationCivil, Boolean> location =
            service.getWorkAllocationLocation(caseData, "authToken");

        assertEquals(getExpectedGACaseLocation(CIVIL_NATIONAL_BUSINESS_CENTRE), location.getLeft());
        assertEquals(true, location.getRight());
        verify(locationRefDataService, never()).getCourtLocationsByEpimmsIdWithCML(any(), any(), any());
    }

    @ParameterizedTest
    @CsvSource({
        "JUDGE_TRANSFER_ONLINE_CASE, AWAITING_RESPONDENT_ACKNOWLEDGEMENT",
        "JUDGE_TRANSFER_ONLINE_CASE, AWAITING_APPLICANT_INTENTION",
        "TRANSFER_ONLINE_CASE, AWAITING_APPLICANT_INTENTION"
    })
    void usesCurrentParentCourtForNewApplicationAfterTransfer(String event, CaseState state) {
        CaseData caseData = GeneralApplicationDetailsBuilder.builder()
            .getCaseDataForWorkAllocation(state, SPEC_CLAIM, INDIVIDUAL, null, respondent1DQ, respondent2DQ);
        String localCourt = caseData.getCaseManagementLocation().getBaseLocation();
        when(coreCaseEventDataService.getEventsForCase(caseData.getCcdCaseReference().toString()))
            .thenReturn(List.of(CaseEventDetail.builder().id(event).build()));
        when(locationRefDataService.getCourtLocationsByEpimmsIdWithCML("authToken", localCourt, "AAA6"))
            .thenReturn(List.of(new LocationRefData().setEpimmsId(localCourt).setSiteName("Local hearing centre")));

        var location = service.getWorkAllocationLocation(caseData, "authToken");

        assertEquals(localCourt, location.getLeft().getBaseLocation());
        assertEquals(false, location.getRight());
        verify(locationRefDataService, never()).getCnbcLocation(any(), any());
    }

    protected List<LocationRefData> getSampleCourLocationsRefObjectPostSdoNotInRefData(String siteName) {
        return new ArrayList<>(List.of(
            new LocationRefData()
                .setEpimmsId("xxxxx")
                .setSiteName(siteName)
                .setCourtAddress("xxxxx")
                .setPostcode("xxxxx")
                .setRegionId("xxxxx")
                .setCourtLocationCode("xxxxx")
        ));
    }

    protected  uk.gov.hmcts.reform.civil.model.genapplication.CaseLocationCivil getExpectedGACaseLocation(String siteName) {
        uk.gov.hmcts.reform.civil.model.genapplication.CaseLocationCivil caseLocationCivil =
            new uk.gov.hmcts.reform.civil.model.genapplication.CaseLocationCivil();
        caseLocationCivil.setRegion("xxxxx");
        caseLocationCivil.setBaseLocation("xxxxx");
        caseLocationCivil.setSiteName(siteName);
        caseLocationCivil.setAddress("xxxxx");
        caseLocationCivil.setPostcode("xxxxx");
        return caseLocationCivil;
    }
}
