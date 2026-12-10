package uk.gov.hmcts.reform.civil.controllers;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.reform.ccd.client.model.CallbackRequest;
import uk.gov.hmcts.reform.ccd.client.model.CallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.civil.callback.CallbackHandlerFactory;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.callback.CallbackType;
import uk.gov.hmcts.reform.civil.callback.CallbackVersion;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.service.http.HttpResponseHeadersService;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import jakarta.validation.constraints.NotNull;

import static uk.gov.hmcts.reform.civil.helpers.CaseTypeIdentifier.isGeneralApplication;

@Tag(name = "Callback Controller")
@Slf4j
@RestController
@AllArgsConstructor
@RequestMapping(
    path = "/cases/callbacks",
    produces = MediaType.APPLICATION_JSON_VALUE,
    consumes = MediaType.APPLICATION_JSON_VALUE
)
public class CallbackController {

    private final CallbackHandlerFactory callbackHandlerFactory;
    private final CaseDetailsConverter caseDetailsConverter;
    private final HttpResponseHeadersService responseHeadersService;

    @PostMapping(path = {
        "/{callback-type}",
        "/{callback-type}/{page-id}",
        "/version/{version}/{callback-type}",
        "/version/{version}/{callback-type}/{page-id}"
    })
    @Operation(summary = "Handles all callbacks from CCD")
    public ResponseEntity<CallbackResponse> callback(
        @RequestHeader(HttpHeaders.AUTHORIZATION) String authorisation,
        @PathVariable("callback-type") String callbackType,
        @NotNull @RequestBody CallbackRequest callback,
        @PathVariable("version") Optional<CallbackVersion> version,
        @PathVariable("page-id") Optional<String> pageId
    ) {
        return run(authorisation, CallbackType.fromValue(callbackType), version.orElse(null), pageId.orElse(null),
                   callback);
    }

    // The submit callbacks the CCD definitions name, each at its own fixed path. The decentralised runtime runs a
    // definition's callback by calling the method mapped to exactly its path, and passes no path variables.

    @PostMapping("/about-to-submit")
    @Operation(summary = "Handles about-to-submit callbacks from CCD")
    public ResponseEntity<CallbackResponse> aboutToSubmit(
        @RequestHeader(HttpHeaders.AUTHORIZATION) String authorisation,
        @NotNull @RequestBody CallbackRequest callback
    ) {
        return run(authorisation, CallbackType.ABOUT_TO_SUBMIT, null, null, callback);
    }

    @PostMapping("/submitted")
    @Operation(summary = "Handles submitted callbacks from CCD")
    public ResponseEntity<CallbackResponse> submitted(
        @RequestHeader(HttpHeaders.AUTHORIZATION) String authorisation,
        @NotNull @RequestBody CallbackRequest callback
    ) {
        return run(authorisation, CallbackType.SUBMITTED, null, null, callback);
    }

    @PostMapping("/version/V_1/about-to-submit")
    @Operation(summary = "Handles version 1 about-to-submit callbacks from CCD")
    public ResponseEntity<CallbackResponse> aboutToSubmitV1(
        @RequestHeader(HttpHeaders.AUTHORIZATION) String authorisation,
        @NotNull @RequestBody CallbackRequest callback
    ) {
        return run(authorisation, CallbackType.ABOUT_TO_SUBMIT, CallbackVersion.V_1, null, callback);
    }

    @PostMapping("/version/V_2/about-to-submit")
    @Operation(summary = "Handles version 2 about-to-submit callbacks from CCD")
    public ResponseEntity<CallbackResponse> aboutToSubmitV2(
        @RequestHeader(HttpHeaders.AUTHORIZATION) String authorisation,
        @NotNull @RequestBody CallbackRequest callback
    ) {
        return run(authorisation, CallbackType.ABOUT_TO_SUBMIT, CallbackVersion.V_2, null, callback);
    }

    private ResponseEntity<CallbackResponse> run(String authorisation, CallbackType callbackType,
                                                 CallbackVersion version, String pageId, CallbackRequest callback) {
        final CaseDetails caseDetails = callback.getCaseDetails();
        final CaseDetails caseDetailsBefore = callback.getCaseDetailsBefore();
        final Long caseId = caseDetails.getId();
        final boolean generalApplicationCaseType = isGeneralApplication(caseDetails);

        MDC.put("caseId", Objects.toString(caseId, ""));
        log.info("Received callback from CCD, caseId: {}, caseIdBefore: {}, caseType: {}, eventId: {}, callback type: {}, page id: {}, version: {}",
                 caseId,
                 caseDetailsBefore == null ? null : caseDetailsBefore.getId(),
                 caseDetails.getCaseTypeId(),
                 callback.getEventId(),
                 callbackType.getValue(),
                 pageId,
                 version
        );

        CallbackParams callbackParams = new CallbackParams()
            .request(callback)
            .type(callbackType)
            .params(Map.of(CallbackParams.Params.BEARER_TOKEN, authorisation))
            .version(version)
            .pageId(pageId)
            .caseData(caseDetailsConverter.toBaseCaseData(caseDetails))
            .caseDataBefore(caseDetailsBefore != null ? caseDetailsConverter.toBaseCaseData(caseDetailsBefore) : null)
            .isGeneralApplicationCaseType(generalApplicationCaseType)
            .isCivilCaseType(!generalApplicationCaseType);

        CallbackResponse callbackResponse = callbackHandlerFactory.dispatch(callbackParams);
        ResponseEntity.BodyBuilder response = ResponseEntity.ok();
        responseHeadersService.clientContextHeader(callbackResponse)
            .ifPresent(clientContext -> response.header(HttpResponseHeadersService.CLIENT_CONTEXT, clientContext));
        return response.body(callbackResponse);
    }

}
