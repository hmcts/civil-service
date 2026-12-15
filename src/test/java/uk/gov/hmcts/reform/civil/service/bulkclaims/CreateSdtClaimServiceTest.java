package uk.gov.hmcts.reform.civil.service.bulkclaims;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.ccd.client.model.SearchResult;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.config.BulkClaimConfiguration;
import uk.gov.hmcts.reform.civil.config.SystemUpdateUserConfiguration;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtAddress;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtClaimRequest;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtClaimResponse;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtParty;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.reform.civil.validation.PostcodeValidator;
import uk.gov.hmcts.reform.idam.client.models.UserInfo;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class CreateSdtClaimServiceTest {

    private static final String AUTH = "Bearer sdt-token";
    private static final String SYSTEM_AUTH = "Bearer system-update-token";
    private static final String SYSTEM_USER = "system-update@example.com";
    private static final String SYSTEM_PASSWORD = "password";
    private static final String USER_ID = "system-user-1";
    private static final String SDT_ID = "sdt-abc";

    @Mock
    private CoreCaseDataService coreCaseDataService;
    @Mock
    private CaseworkerCaseEventService caseworkerCaseEventService;
    @Mock
    private PostcodeValidator postcodeValidator;
    @Mock
    private UserService userService;

    private CreateSdtClaimService service;

    @BeforeEach
    void setUp() {
        BulkClaimConfiguration config = new BulkClaimConfiguration();
        config.setDefaultOrganisationId("ORG1");
        config.setDefaultSolicitorEmail("bulk@example.com");
        service = new CreateSdtClaimService(
            coreCaseDataService,
            caseworkerCaseEventService,
            new SdtClaimToCaseDataMapper(config),
            postcodeValidator,
            userService,
            new SystemUpdateUserConfiguration(SYSTEM_USER, SYSTEM_PASSWORD),
            new ObjectMapper().registerModule(new JavaTimeModule())
        );
    }

    @Test
    void shouldCreateClaimWhenUniqueAndValid() {
        given(userService.getAccessToken(SYSTEM_USER, SYSTEM_PASSWORD)).willReturn(SYSTEM_AUTH);
        given(userService.getUserInfo(SYSTEM_AUTH)).willReturn(UserInfo.builder().uid(USER_ID).build());
        given(coreCaseDataService.searchCases(any(), eq(SYSTEM_AUTH)))
            .willReturn(SearchResult.builder().cases(Collections.emptyList()).total(0).build());
        given(postcodeValidator.validate("TW13 4DA")).willReturn(Collections.emptyList());
        given(caseworkerCaseEventService.submitEventForNewClaimCaseWorker(any()))
            .willReturn(CaseDetails.builder().id(1234567890123456L).build());

        CreateSdtClaimService.CreateSdtClaimResult result =
            service.createClaim(AUTH, "customer-idam-ignored", SDT_ID, validRequest());

        assertThat(result.status()).isEqualTo(HttpStatus.CREATED);
        assertThat(result.body().getClaimNumber()).isEqualTo("1234567890123456");
        assertThat(result.body().getErrorCode()).isNull();

        ArgumentCaptor<CaseworkerEventSubmissionParams> captor =
            ArgumentCaptor.forClass(CaseworkerEventSubmissionParams.class);
        verify(caseworkerCaseEventService).submitEventForNewClaimCaseWorker(captor.capture());
        assertThat(captor.getValue().getEvent()).isEqualTo(CaseEvent.CREATE_CLAIM_SPEC);
        assertThat(captor.getValue().getAuthorisation()).isEqualTo(SYSTEM_AUTH);
        assertThat(captor.getValue().getUserId()).isEqualTo(USER_ID);
        assertThat(captor.getValue().getUpdates()).containsEntry("sdtRequestIdFromSdt", SDT_ID);
        assertThat(captor.getValue().getUpdates()).containsKey("applicant1");
    }

    @Test
    void shouldReturnDuplicateErrorWhenRequestAlreadyExists() {
        given(userService.getAccessToken(SYSTEM_USER, SYSTEM_PASSWORD)).willReturn(SYSTEM_AUTH);
        given(userService.getUserInfo(SYSTEM_AUTH)).willReturn(UserInfo.builder().uid(USER_ID).build());
        given(coreCaseDataService.searchCases(any(), eq(SYSTEM_AUTH)))
            .willReturn(SearchResult.builder()
                            .cases(List.of(CaseDetails.builder().id(1L).build()))
                            .total(1)
                            .build());

        CreateSdtClaimService.CreateSdtClaimResult result =
            service.createClaim(AUTH, USER_ID, SDT_ID, validRequest());

        assertThat(result.status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(result.body().getErrorCode()).isEqualTo(SdtClaimResponse.ERROR_DUPLICATE);
        verify(caseworkerCaseEventService, never()).submitEventForNewClaimCaseWorker(any());
    }

    @Test
    void shouldReturnPostcodeErrorWhenDefendantPostcodeInvalid() {
        given(userService.getAccessToken(SYSTEM_USER, SYSTEM_PASSWORD)).willReturn(SYSTEM_AUTH);
        given(userService.getUserInfo(SYSTEM_AUTH)).willReturn(UserInfo.builder().uid(USER_ID).build());
        given(coreCaseDataService.searchCases(any(), eq(SYSTEM_AUTH)))
            .willReturn(SearchResult.builder().cases(Collections.emptyList()).total(0).build());
        given(postcodeValidator.validate("4DA")).willReturn(List.of("Postcode must be in England or Wales"));

        SdtClaimRequest request = validRequest();
        request.getDefendant1().getAddress().setPostCode("4DA");

        CreateSdtClaimService.CreateSdtClaimResult result =
            service.createClaim(AUTH, USER_ID, SDT_ID, request);

        assertThat(result.status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(result.body().getErrorCode()).isEqualTo(SdtClaimResponse.ERROR_POSTCODE);
        assertThat(result.body().getErrorText()).contains("First defendant’s postcode");
        verify(caseworkerCaseEventService, never()).submitEventForNewClaimCaseWorker(any());
    }

    @Test
    void shouldUseSystemUpdateUserForCcdEvenWhenIdamHeaderPresent() {
        given(userService.getAccessToken(SYSTEM_USER, SYSTEM_PASSWORD)).willReturn(SYSTEM_AUTH);
        given(userService.getUserInfo(SYSTEM_AUTH)).willReturn(UserInfo.builder().uid("from-system-user").build());
        given(coreCaseDataService.searchCases(any(), eq(SYSTEM_AUTH)))
            .willReturn(SearchResult.builder().cases(Collections.emptyList()).total(0).build());
        given(postcodeValidator.validate(any())).willReturn(Collections.emptyList());
        given(caseworkerCaseEventService.submitEventForNewClaimCaseWorker(any()))
            .willReturn(CaseDetails.builder().id(99L).build());

        CreateSdtClaimService.CreateSdtClaimResult result =
            service.createClaim(AUTH, "customer-idam", SDT_ID, validRequest());

        assertThat(result.status()).isEqualTo(HttpStatus.CREATED);
        ArgumentCaptor<CaseworkerEventSubmissionParams> captor =
            ArgumentCaptor.forClass(CaseworkerEventSubmissionParams.class);
        verify(caseworkerCaseEventService).submitEventForNewClaimCaseWorker(captor.capture());
        assertThat(captor.getValue().getUserId()).isEqualTo("from-system-user");
        assertThat(captor.getValue().getAuthorisation()).isEqualTo(SYSTEM_AUTH);
    }

    @Test
    void shouldContinueWhenDuplicateSearchFails() {
        given(userService.getAccessToken(SYSTEM_USER, SYSTEM_PASSWORD)).willReturn(SYSTEM_AUTH);
        given(userService.getUserInfo(SYSTEM_AUTH)).willReturn(UserInfo.builder().uid(USER_ID).build());
        given(coreCaseDataService.searchCases(any(), eq(SYSTEM_AUTH)))
            .willThrow(new RuntimeException("Exception executing Elasticsearch search: Connection refused"));
        given(postcodeValidator.validate(any())).willReturn(Collections.emptyList());
        given(caseworkerCaseEventService.submitEventForNewClaimCaseWorker(any()))
            .willReturn(CaseDetails.builder().id(42L).build());

        CreateSdtClaimService.CreateSdtClaimResult result =
            service.createClaim(AUTH, USER_ID, SDT_ID, validRequest());

        assertThat(result.status()).isEqualTo(HttpStatus.CREATED);
        assertThat(result.body().getClaimNumber()).isEqualTo("42");
        verify(caseworkerCaseEventService).submitEventForNewClaimCaseWorker(any());
    }

    private static SdtClaimRequest validRequest() {
        return new SdtClaimRequest()
            .setClaimantReference("REF")
            .setClaimAmount(10000.0)
            .setOrganisationId("ORG1")
            .setSolicitorEmail("sol@example.com")
            .setParticulars("Particulars")
            .setSotSignatureName("Signer")
            .setClaimant(new SdtParty().setName("Org").setAddress(address("RG4 7AA")))
            .setDefendant1(new SdtParty().setName("Mr Def One").setAddress(address("TW13 4DA")))
            .setReserveRightToClaimInterest(false);
    }

    private static SdtAddress address(String postcode) {
        return new SdtAddress().setAddressLine1("1 Street").setPostCode(postcode);
    }
}
