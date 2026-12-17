package uk.gov.hmcts.reform.civil.multiparty.controller;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.reform.civil.multiparty.access.AccessDeniedOnCaseException;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUserResolver;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineOutcome;
import uk.gov.hmcts.reform.civil.multiparty.entity.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.service.ActionNotAllowedException;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger.LineRequest;
import uk.gov.hmcts.reform.civil.multiparty.service.MultipartyCaseService;
import uk.gov.hmcts.reform.civil.multiparty.state.LineAction;
import uk.gov.hmcts.reform.civil.multiparty.view.MultipartyView;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What the service-owned screens call. A case is always returned as the caller may see it.
 */
@RestController
@Profile("!contract-test")
@ConditionalOnProperty(name = "multiparty.enabled", havingValue = "true")
@RequestMapping("/multiparty/cases/{caseReference}")
@RequiredArgsConstructor
public class MultipartyController {

    private final MultipartyCaseService service;
    private final CaseUserResolver users;

    public record ActionBody(
        LineAction action,
        Set<UUID> claimantPartyIds,
        ResponseType responseType,
        BigDecimal amountAdmitted,
        Integer extensionDays,
        Boolean otherClaimantsConsent,
        LineOutcome outcome
    ) {
    }

    @GetMapping
    public MultipartyView view(@PathVariable long caseReference,
                               @RequestHeader(HttpHeaders.AUTHORIZATION) String authorisation) {
        return service.view(caseReference, users.resolve(authorisation), LocalDateTime.now());
    }

    @PostMapping("/lines/{lineId}/actions")
    public MultipartyView act(@PathVariable long caseReference, @PathVariable UUID lineId,
                              @RequestHeader(HttpHeaders.AUTHORIZATION) String authorisation,
                              @RequestBody ActionBody body) {
        LineRequest request = new LineRequest(
            body.action(),
            body.claimantPartyIds() == null ? Set.of() : body.claimantPartyIds(),
            body.responseType(), body.amountAdmitted(),
            body.extensionDays() == null ? 0 : body.extensionDays(),
            Boolean.TRUE.equals(body.otherClaimantsConsent()), body.outcome(), LocalDateTime.now());
        return service.act(caseReference, lineId, request, users.resolve(authorisation));
    }

    @ExceptionHandler(AccessDeniedOnCaseException.class)
    public ResponseEntity<Map<String, String>> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Not found"));
    }

    @ExceptionHandler(ActionNotAllowedException.class)
    public ResponseEntity<Map<String, String>> notAllowed(ActionNotAllowedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<Map<String, String>> changedMeanwhile() {
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(Map.of("error", "This line was changed by someone else. Reload and try again."));
    }
}
