package uk.gov.hmcts.reform.civil.service.bulkclaims;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.ccd.client.model.SearchResult;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.config.SystemUpdateUserConfiguration;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtClaimRequest;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtClaimResponse;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtParty;
import uk.gov.hmcts.reform.civil.model.search.Query;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.reform.civil.validation.PostcodeValidator;
import uk.gov.hmcts.reform.idam.client.models.UserDetails;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.elasticsearch.index.query.QueryBuilders.matchQuery;

@Slf4j
@Service
@RequiredArgsConstructor
public class CreateSdtClaimService {

    private final CoreCaseDataService coreCaseDataService;
    private final CaseworkerCaseEventService caseworkerCaseEventService;
    private final SdtClaimToCaseDataMapper sdtClaimToCaseDataMapper;
    private final PostcodeValidator postcodeValidator;
    private final UserService userService;
    private final SystemUpdateUserConfiguration systemUpdateUserConfiguration;
    private final ObjectMapper objectMapper;

    public CreateSdtClaimResult createClaim(String authorisation,
                                            String userId,
                                            String sdtRequestId,
                                            SdtClaimRequest request) {
        if (StringUtils.isBlank(sdtRequestId)) {
            return CreateSdtClaimResult.error(
                HttpStatus.BAD_REQUEST,
                SdtClaimResponse.error(SdtClaimResponse.ERROR_INVALID_DATA, "SDT request id is required")
            );
        }

        // Incoming Authorization is the SDT system user (no CREATE_CLAIM_SPEC CCD role).
        // CCD caseworker APIs need civil's system-update user (caseworker-civil-systemupdate).
        if (StringUtils.isNotBlank(userId)) {
            log.debug("Received CBUS IDAMID={} for sdtRequestId={}", userId, sdtRequestId);
        }
        String systemUserToken = userService.getAccessToken(
            systemUpdateUserConfiguration.getUserName(),
            systemUpdateUserConfiguration.getPassword()
        );
        String resolvedUserId = resolveUserIdFromToken(systemUserToken);
        if (StringUtils.isBlank(resolvedUserId)) {
            return CreateSdtClaimResult.error(
                HttpStatus.BAD_REQUEST,
                SdtClaimResponse.error(SdtClaimResponse.ERROR_UNKNOWN_USER, "Unknown User, ")
            );
        }

        if (isDuplicate(systemUserToken, sdtRequestId)) {
            return CreateSdtClaimResult.error(
                HttpStatus.BAD_REQUEST,
                SdtClaimResponse.error(SdtClaimResponse.ERROR_DUPLICATE, "Bad data, Request already processed")
            );
        }

        String postcodeError = validateDefendantPostcodes(request);
        if (postcodeError != null) {
            return CreateSdtClaimResult.error(
                HttpStatus.BAD_REQUEST,
                SdtClaimResponse.error(SdtClaimResponse.ERROR_POSTCODE, postcodeError)
            );
        }

        try {
            String solicitorEmail = resolveSolicitorEmail(authorisation, request);
            CaseData caseData = sdtClaimToCaseDataMapper.map(request, sdtRequestId, solicitorEmail, null);
            Map<String, Object> updates = toNonNullMap(caseData);
            // Not modelled on CaseData; required by Spec create UI path when submitting timeline manually.
            updates.putIfAbsent("specClaimTimelineList", "MANUAL");

            CaseDetails caseDetails = caseworkerCaseEventService.submitEventForNewClaimCaseWorker(
                new CaseworkerEventSubmissionParams()
                    .setAuthorisation(systemUserToken)
                    .setUserId(resolvedUserId)
                    .setEvent(CaseEvent.CREATE_CLAIM_SPEC)
                    .setUpdates(updates)
            );

            String claimNumber = caseDetails.getId() != null
                ? String.valueOf(caseDetails.getId())
                : null;

            log.info("Created SDT claim for requestId={} caseId={}", sdtRequestId, claimNumber);
            return CreateSdtClaimResult.created(SdtClaimResponse.success(claimNumber));
        } catch (Exception ex) {
            String detail = ex.getMessage();
            if (ex instanceof feign.FeignException feignEx) {
                detail = feignEx.status() + " " + feignEx.contentUTF8();
            }
            log.error("SDT claim creation failed for requestId={}: {}", sdtRequestId, detail, ex);
            return CreateSdtClaimResult.error(
                HttpStatus.BAD_REQUEST,
                SdtClaimResponse.error(
                    SdtClaimResponse.ERROR_INVALID_DATA,
                    "Case creation unsuccessful: " + detail
                )
            );
        }
    }

    private boolean isDuplicate(String authorisation, String sdtRequestId) {
        try {
            Query query = new Query(
                matchQuery("data.sdtRequestIdFromSdt", sdtRequestId),
                List.of("reference"),
                0
            );
            SearchResult result = coreCaseDataService.searchCases(query, authorisation);
            return result != null && result.getCases() != null && !result.getCases().isEmpty();
        } catch (Exception ex) {
            log.warn(
                "SDT duplicate search unavailable for requestId={} (continuing without dedupe): {}",
                sdtRequestId,
                ex.getMessage()
            );
            return false;
        }
    }

    private String validateDefendantPostcodes(SdtClaimRequest request) {
        List<String> messages = new ArrayList<>();
        validatePartyPostcode(request.getDefendant1(), "First defendant’s postcode is not in England or Wales, ", messages);
        validatePartyPostcode(request.getDefendant2(), "Second defendant’s postcode is not in England or Wales, ", messages);
        return messages.isEmpty() ? null : String.join("", messages);
    }

    private void validatePartyPostcode(SdtParty party, String errorPrefix, List<String> messages) {
        if (party == null || party.getAddress() == null || StringUtils.isBlank(party.getAddress().getPostCode())) {
            return;
        }
        List<String> errors = postcodeValidator.validate(party.getAddress().getPostCode());
        if (!errors.isEmpty()) {
            messages.add(errorPrefix);
        }
    }

    private String resolveUserIdFromToken(String authorisation) {
        try {
            return userService.getUserInfo(authorisation).getUid();
        } catch (Exception ex) {
            log.warn("Unable to resolve user id from authorisation: {}", ex.getMessage());
            return null;
        }
    }

    private String resolveSolicitorEmail(String authorisation, SdtClaimRequest request) {
        if (StringUtils.isNotBlank(request.getSolicitorEmail())) {
            return request.getSolicitorEmail();
        }
        try {
            UserDetails details = userService.getUserDetails(authorisation);
            return details != null ? details.getEmail() : null;
        } catch (Exception ex) {
            log.warn("Unable to resolve solicitor email from IDAM: {}", ex.getMessage());
            return null;
        }
    }

    private Map<String, Object> toNonNullMap(CaseData caseData) {
        ObjectMapper nonNullMapper = objectMapper.copy()
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);
        return nonNullMapper.convertValue(caseData, new TypeReference<>() {
        });
    }

    public record CreateSdtClaimResult(HttpStatus status, SdtClaimResponse body) {
        public static CreateSdtClaimResult created(SdtClaimResponse body) {
            return new CreateSdtClaimResult(HttpStatus.CREATED, body);
        }

        public static CreateSdtClaimResult error(HttpStatus status, SdtClaimResponse body) {
            return new CreateSdtClaimResult(status, body);
        }
    }
}
