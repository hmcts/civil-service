package uk.gov.hmcts.reform.civil.multiparty.web;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.reform.civil.multiparty.access.AccessRefused;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseAccess;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseAccessPolicy;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUserResolver;
import uk.gov.hmcts.reform.civil.multiparty.journey.MultipartyActions;
import uk.gov.hmcts.reform.civil.multiparty.journey.MultipartyActions.DefendantDecision;
import uk.gov.hmcts.reform.civil.multiparty.journey.MultipartyActions.DefendantResponse;
import uk.gov.hmcts.reform.civil.multiparty.journey.ScreenSubmissions;
import uk.gov.hmcts.reform.civil.multiparty.journey.ScreenSubmissions.SubmissionRejected;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimantDecision;
import uk.gov.hmcts.reform.civil.multiparty.model.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.state.PositionState;
import uk.gov.hmcts.reform.civil.multiparty.state.TransitionRefused;
import uk.gov.hmcts.reform.civil.multiparty.store.CaseParticipationStore;
import uk.gov.hmcts.reform.civil.service.Time;

import jakarta.servlet.http.HttpServletRequest;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The service-owned screens (CFTD-112, CFTD-113). ExUI sends an {@code ext:} event here
 * ({@code /multiparty/cases/{id}/event/{eventId}}, the {@code DECENTRALISED_CASE_TYPE_CONFIG.webUrl} contract), and the
 * screens take it from there.
 *
 * <p>Form posts are read from the request body by {@link #form}: civil's {@code RequestFilter} opens every request's
 * input stream to cache it, after which the servlet container no longer parses a form body into request parameters
 * (civil has no other form posts, so nothing else notices).
 *
 * <p>Submissions go through {@link ScreenSubmissions}: through data-store as {@code ext:mpRespond} or
 * {@code ext:mpDecide} when the events are switched on, so CCD records the event and moves the case state. In a
 * deployment these screens would sit in a frontend with its own IDAM session; locally {@link ExuiSessionTokenFilter}
 * lets the browser ExUI sent here use the user's own token.
 */
@RestController
@RequestMapping(path = "/multiparty", produces = MediaType.TEXT_HTML_VALUE)
@RequiredArgsConstructor
public class MultipartyScreensController {

    private final CaseParticipationStore store;
    private final CaseUserResolver users;
    private final ScreenSubmissions submissions;
    private final Time time;
    private final CaseAccessPolicy policy = new CaseAccessPolicy();

    /** Manage Case's base URL, for a link back to the case; blank leaves the link off. */
    @org.springframework.beans.factory.annotation.Value("${civil.multiparty-poc.exui-url:}")
    private String exuiUrl = "";

    @GetMapping("/cases/{caseReference}/event/{eventId}")
    public ResponseEntity<String> fromExui(@PathVariable long caseReference, @PathVariable String eventId,
                                           @RequestParam(name = "expected_sub", required = false) String expectedSub) {
        CaseUser user = user();
        if (expectedSub != null && !expectedSub.equals(user.userId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("Signed in as a different user");
        }
        CaseParticipation c = load(caseReference);
        CaseAccess access = policy.evaluate(user, c, time.now());
        String target = "/multiparty/cases/" + caseReference;
        if (user.isCitizen()) {
            target = "/multiparty/citizen/cases/" + caseReference;
        } else {
            for (ClaimEntity claim : c.claims()) {
                if ("ext:mpRespond".equals(eventId) && !SolicitorPages.respondable(c, access, claim, time.now()).isEmpty()) {
                    target += "/claims/" + claim.getClaimNumber() + "/respond";
                    break;
                }
                if ("ext:mpDecide".equals(eventId) && !SolicitorPages.decidable(c, access, claim).isEmpty()) {
                    target += "/claims/" + claim.getClaimNumber() + "/decide";
                    break;
                }
            }
        }
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(target)).build();
    }

    @GetMapping("/cases/{caseReference}")
    public ResponseEntity<String> overview(@PathVariable long caseReference,
                                           @RequestParam(defaultValue = "false") boolean mine,
                                           @RequestParam(required = false) PositionState state,
                                           @RequestParam(defaultValue = "1") int page,
                                           @RequestParam(required = false) String done) {
        CaseParticipation c = load(caseReference);
        CaseAccess access = policy.evaluate(user(), c, time.now());
        if (!access.canOpenCase()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("You do not have access to this case");
        }
        String back = exuiUrl == null || exuiUrl.isBlank() ? null
            : exuiUrl + "/cases/case-details/" + caseReference;
        return ResponseEntity.ok(SolicitorPages.overview(c, access, time.now(),
            new SolicitorPages.Filter(mine, state, page), done, back));
    }

    @GetMapping("/cases/{caseReference}/claims/{claimNumber}/respond")
    public String respondForm(@PathVariable long caseReference, @PathVariable int claimNumber) {
        CaseParticipation c = load(caseReference);
        return SolicitorPages.respondForm(c, policy.evaluate(user(), c, time.now()), claim(c, claimNumber),
            time.now(), null);
    }

    @PostMapping(path = "/cases/{caseReference}/claims/{claimNumber}/respond",
        consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<String> respond(@PathVariable long caseReference, @PathVariable int claimNumber,
                                          HttpServletRequest request) throws IOException {
        MultiValueMap<String, String> form = form(request);
        CaseUser user = user();
        CaseParticipation c = load(caseReference);
        ClaimEntity claim = claim(c, claimNumber);
        List<DefendantResponse> responses = new ArrayList<>();
        for (String id : Optional.ofNullable(form.get("defendant")).orElse(List.of())) {
            ResponseType type = ResponseType.valueOf(form.getFirst("response-" + id));
            responses.add(new DefendantResponse(UUID.fromString(id), type, amount(form.getFirst("amount-" + id))));
        }
        if (responses.isEmpty()) {
            return badRequest(SolicitorPages.respondForm(c, policy.evaluate(user, c, time.now()), claim, time.now(),
                "Select at least one client"));
        }
        try {
            String summary = submissions.respond(user, token(), caseReference,
                new MultipartyActions.RespondRequest(claim.getId(), responses));
            return done("/multiparty/cases/" + caseReference, summary);
        } catch (AccessRefused | TransitionRefused | SubmissionRejected refused) {
            return badRequest(SolicitorPages.respondForm(c, policy.evaluate(user, c, time.now()), claim, time.now(),
                refused.getMessage()));
        }
    }

    @GetMapping("/cases/{caseReference}/claims/{claimNumber}/decide")
    public String decideForm(@PathVariable long caseReference, @PathVariable int claimNumber) {
        CaseParticipation c = load(caseReference);
        return SolicitorPages.decideForm(c, policy.evaluate(user(), c, time.now()), claim(c, claimNumber),
            time.now(), null);
    }

    @PostMapping(path = "/cases/{caseReference}/claims/{claimNumber}/decide",
        consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<String> decide(@PathVariable long caseReference, @PathVariable int claimNumber,
                                         HttpServletRequest request) throws IOException {
        MultiValueMap<String, String> form = form(request);
        CaseUser user = user();
        CaseParticipation c = load(caseReference);
        ClaimEntity claim = claim(c, claimNumber);
        Set<UUID> claimants = Optional.ofNullable(form.get("claimant")).orElse(List.of()).stream()
            .map(UUID::fromString).collect(Collectors.toSet());
        List<DefendantDecision> decisions = form.keySet().stream()
            .filter(key -> key.startsWith("decision-") && !form.getFirst(key).isBlank())
            .map(key -> new DefendantDecision(UUID.fromString(key.substring("decision-".length())),
                ClaimantDecision.valueOf(form.getFirst(key))))
            .toList();
        try {
            String summary = submissions.decide(user, token(), caseReference,
                new MultipartyActions.DecideRequest(claim.getId(), claimants, decisions));
            return done("/multiparty/cases/" + caseReference, summary);
        } catch (AccessRefused | TransitionRefused | SubmissionRejected refused) {
            return badRequest(SolicitorPages.decideForm(c, policy.evaluate(user, c, time.now()), claim, time.now(),
                refused.getMessage()));
        }
    }

    @GetMapping("/citizen/cases/{caseReference}")
    public String citizenHome(@PathVariable long caseReference, @RequestParam(required = false) String done) {
        CaseParticipation c = load(caseReference);
        return CitizenPages.home(c, policy.evaluate(user(), c, time.now()), time.now(), done);
    }

    @GetMapping("/citizen/cases/{caseReference}/claims/{claimNumber}/respond")
    public String citizenRespondForm(@PathVariable long caseReference, @PathVariable int claimNumber) {
        CaseParticipation c = load(caseReference);
        return CitizenPages.respondForm(c, claim(c, claimNumber), null);
    }

    @PostMapping(path = "/citizen/cases/{caseReference}/claims/{claimNumber}/respond",
        consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<String> citizenRespond(@PathVariable long caseReference, @PathVariable int claimNumber,
                                                 HttpServletRequest request) throws IOException {
        MultiValueMap<String, String> form = form(request);
        String response = form.getFirst("response");
        String amount = form.getFirst("amount");
        CaseUser user = user();
        CaseParticipation c = load(caseReference);
        ClaimEntity claim = claim(c, claimNumber);
        if (response == null) {
            return badRequest(CitizenPages.respondForm(c, claim, "Choose how you respond to the claim"));
        }
        UUID me = policy.evaluate(user, c, time.now()).partiesIAm().stream().findFirst()
            .orElseThrow(() -> new AccessRefused("You are not a party to this case"));
        try {
            submissions.respond(user, token(), caseReference, new MultipartyActions.RespondRequest(claim.getId(),
                List.of(new DefendantResponse(me, ResponseType.valueOf(response), amount(amount)))));
            return done("/multiparty/citizen/cases/" + caseReference, "You have responded to the claim");
        } catch (AccessRefused | TransitionRefused | SubmissionRejected refused) {
            return badRequest(CitizenPages.respondForm(c, claim, refused.getMessage()));
        }
    }

    private CaseUser user() {
        return users.current().orElseThrow(() -> new AccessRefused("Not signed in"));
    }

    private String token() {
        return users.currentToken().orElseThrow(() -> new AccessRefused("Not signed in"));
    }

    private CaseParticipation load(long caseReference) {
        return store.load(caseReference).orElseThrow(() -> new AccessRefused("No such case on the new model"));
    }

    private static ClaimEntity claim(CaseParticipation c, int claimNumber) {
        return c.claims().stream().filter(claim -> claim.getClaimNumber() == claimNumber).findFirst()
            .orElseThrow(() -> new AccessRefused("No claim " + claimNumber + " on this case"));
    }

    /** The submitted form: the body itself, or the request parameters where something has already parsed them. */
    static MultiValueMap<String, String> form(HttpServletRequest request) throws IOException {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        String body = new String(request.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        if (!body.isBlank()) {
            for (String pair : body.split("&")) {
                String[] parts = pair.split("=", 2);
                form.add(java.net.URLDecoder.decode(parts[0], java.nio.charset.StandardCharsets.UTF_8),
                    parts.length > 1 ? java.net.URLDecoder.decode(parts[1], java.nio.charset.StandardCharsets.UTF_8)
                        : "");
            }
            return form;
        }
        request.getParameterMap().forEach((name, values) -> form.addAll(name, List.of(values)));
        return form;
    }

    private static BigDecimal amount(String value) {
        return value == null || value.isBlank() ? null : new BigDecimal(value.trim());
    }

    private static ResponseEntity<String> done(String path, String message) {
        String query = "?done=" + java.net.URLEncoder.encode(message, java.nio.charset.StandardCharsets.UTF_8);
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(path + query)).build();
    }

    private static ResponseEntity<String> badRequest(String page) {
        return ResponseEntity.badRequest().contentType(MediaType.TEXT_HTML).body(page);
    }
}
