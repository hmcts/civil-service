package uk.gov.hmcts.reform.civil.controllers;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtClaimRequest;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtClaimResponse;
import uk.gov.hmcts.reform.civil.service.bulkclaims.CreateSdtClaimService;

/**
 * CBUS / civil-sdt G1 create-claim entry point.
 * Matches CMCApi.createSDTClaim headers ({@code IDAMID}, {@code SDTREQUESTID}) and also
 * accepts e2e-style {@code SdtRequestId}.
 */
@Tag(name = "Create SDT Claim Controller")
@Slf4j
@RestController
@RequiredArgsConstructor
public class CreateSdtClaimController {

    public static final String IDAM_ID_HEADER = "IDAMID";
    public static final String SDT_REQUEST_ID_HEADER = "SDTREQUESTID";
    public static final String SDT_REQUEST_ID_HEADER_ALT = "SdtRequestId";

    private final CreateSdtClaimService createSdtClaimService;

    @PostMapping(
        path = {"/createSDTClaim", "/createSDTClaim "},
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    @Operation(summary = "Create a Spec claim from an SDT/CBUS G1 ClaimRequest")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "201", description = "Created"),
        @ApiResponse(responseCode = "400", description = "Duplicate / validation error"),
        @ApiResponse(responseCode = "401", description = "Not Authorized")
    })
    public ResponseEntity<SdtClaimResponse> createSdtClaim(
        @RequestHeader(HttpHeaders.AUTHORIZATION) String authorisation,
        @RequestHeader(value = IDAM_ID_HEADER, required = false) String idamId,
        @RequestHeader(value = SDT_REQUEST_ID_HEADER, required = false) String sdtRequestId,
        @RequestHeader(value = SDT_REQUEST_ID_HEADER_ALT, required = false) String sdtRequestIdAlt,
        @RequestBody SdtClaimRequest claimRequest
    ) {
        String requestId = sdtRequestId != null ? sdtRequestId : sdtRequestIdAlt;
        log.info("Received createSDTClaim for sdtRequestId={}", requestId);

        CreateSdtClaimService.CreateSdtClaimResult result =
            createSdtClaimService.createClaim(authorisation, idamId, requestId, claimRequest);

        return ResponseEntity.status(result.status()).body(result.body());
    }
}
