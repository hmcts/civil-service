package uk.gov.hmcts.reform.civil.controllers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtClaimRequest;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtClaimResponse;
import uk.gov.hmcts.reform.civil.service.bulkclaims.CreateSdtClaimService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class CreateSdtClaimControllerTest {

    @Mock
    private CreateSdtClaimService createSdtClaimService;

    @InjectMocks
    private CreateSdtClaimController controller;

    @Test
    void shouldPreferSdtRequestIdHeaderAndReturnCreated() {
        SdtClaimRequest request = new SdtClaimRequest();
        SdtClaimResponse response = SdtClaimResponse.success("111");
        given(createSdtClaimService.createClaim("Bearer x", "idam-1", "req-1", request))
            .willReturn(CreateSdtClaimService.CreateSdtClaimResult.created(response));

        ResponseEntity<SdtClaimResponse> result = controller.createSdtClaim(
            "Bearer x", "idam-1", "req-1", "alt-ignored", request
        );

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(result.getBody().getClaimNumber()).isEqualTo("111");
        verify(createSdtClaimService).createClaim(eq("Bearer x"), eq("idam-1"), eq("req-1"), eq(request));
    }

    @Test
    void shouldFallBackToAltSdtRequestIdHeader() {
        SdtClaimRequest request = new SdtClaimRequest();
        given(createSdtClaimService.createClaim(eq("Bearer x"), isNull(), eq("alt-1"), eq(request)))
            .willReturn(CreateSdtClaimService.CreateSdtClaimResult.error(
                HttpStatus.BAD_REQUEST,
                SdtClaimResponse.error(SdtClaimResponse.ERROR_DUPLICATE, "Bad data, Request already processed")
            ));

        ResponseEntity<SdtClaimResponse> result = controller.createSdtClaim(
            "Bearer x", null, null, "alt-1", request
        );

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(result.getBody().getErrorCode()).isEqualTo(SdtClaimResponse.ERROR_DUPLICATE);
    }
}
