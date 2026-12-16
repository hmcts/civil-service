package uk.gov.hmcts.reform.civil.multiparty.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;
import uk.gov.hmcts.reform.authorisation.generators.AuthTokenGenerator;
import uk.gov.hmcts.reform.ccd.client.CoreCaseDataApi;
import uk.gov.hmcts.reform.ccd.client.model.CaseDataContent;
import uk.gov.hmcts.reform.ccd.client.model.Event;
import uk.gov.hmcts.reform.ccd.client.model.StartEventResponse;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.reform.idam.client.models.UserInfo;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.CASE_TYPE;
import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.JURISDICTION;

/**
 * Stands in for a service frontend in the proof of concept: where Manage Cases sends a user who chooses an
 * {@code ext:} event. It signs the user in with IDAM itself, as Manage Cases passes no token, and then starts and
 * submits the event through CCD's ordinary API with the user's own token. A real service would do this in its
 * frontend; this exists only where testing support is switched on and the demo is asked for by name.
 */
@Slf4j
@RestController
@Profile("!contract-test")
@ConditionalOnExpression("${testing.support.enabled:false} and ${multiparty.demo.enabled:false}")
@RequestMapping(MultipartyWebController.ROOT)
@RequiredArgsConstructor
public class MultipartyWebController {

    static final String ROOT = "/testing-support/multiparty/web";
    private static final String SESSION = "multiparty_session";
    private static final String PAYLOAD_FIELD = "sdkEventPayload";
    /** The court's event has its own page; every other event opens the page for acting on lines. */
    private static final String COURT_EVENT = "ext:reviewClaims";

    private final CoreCaseDataApi ccd;
    private final AuthTokenGenerator serviceToken;
    private final UserService userService;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newHttpClient();

    @Value("${idam.web.url}")
    private String idamUrl;
    @Value("${idam.client.id}")
    private String clientId;
    @Value("${idam.client.secret}")
    private String clientSecret;
    @Value("${multiparty.demo.web-url:http://localhost:4000}")
    private String ownUrl;
    @Value("${multiparty.demo.manage-cases-url:http://localhost:3000}")
    private String manageCasesUrl;

    public record Started(String token, JsonNode view, String kind, String manageCasesUrl) {
    }

    public record Submission(String token, JsonNode payload) {
    }

    /** Where Manage Cases sends the user. They are signed in first if they are not, or are someone else. */
    @GetMapping("/cases/{caseReference}/event/{eventId}")
    public ResponseEntity<String> page(@PathVariable long caseReference, @PathVariable String eventId,
                                       @RequestParam(name = "expected_sub", required = false) String expectedSub,
                                       @CookieValue(name = SESSION, required = false) String session)
        throws IOException {
        UserInfo user = user(session);
        boolean someoneElse = user != null && expectedSub != null && !expectedSub.equals(user.getUid());
        if (user == null || someoneElse) {
            String here = ROOT + "/cases/" + caseReference + "/event/" + eventId;
            UriComponentsBuilder login = UriComponentsBuilder.fromUriString(idamUrl + "/login")
                .queryParam("client_id", clientId)
                .queryParam("response_type", "code")
                .queryParam("redirect_uri", ownUrl + ROOT + "/oauth2/callback")
                .queryParam("state", Base64.getUrlEncoder().encodeToString(here.getBytes(StandardCharsets.UTF_8)));
            if (someoneElse) {
                login.queryParam("prompt", "login");
            }
            return ResponseEntity.status(HttpStatus.FOUND).location(login.build().encode().toUri()).build();
        }
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML)
            .body(new ClassPathResource("multiparty-demo/" + (COURT_EVENT.equals(eventId) ? "court.html" : "index.html"))
                      .getContentAsString(StandardCharsets.UTF_8));
    }

    @GetMapping("/oauth2/callback")
    public ResponseEntity<Void> signedIn(@RequestParam String code, @RequestParam String state)
        throws IOException, InterruptedException {
        String form = "grant_type=authorization_code&code=" + encode(code)
            + "&client_id=" + encode(clientId) + "&client_secret=" + encode(clientSecret)
            + "&redirect_uri=" + encode(ownUrl + ROOT + "/oauth2/callback");
        HttpResponse<String> response = http.send(
            HttpRequest.newBuilder(URI.create(idamUrl + "/o/token"))
                .timeout(Duration.ofSeconds(20))
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_FORM_URLENCODED_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(form)).build(),
            HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        String back = new String(Base64.getUrlDecoder().decode(state), StandardCharsets.UTF_8);
        if (!back.startsWith(ROOT + "/cases/")) {
            return ResponseEntity.badRequest().build();
        }
        ResponseCookie cookie = ResponseCookie
            .from(SESSION, mapper.readTree(response.body()).get("access_token").asText())
            .httpOnly(true).sameSite("Lax").path(ROOT).build();
        return ResponseEntity.status(HttpStatus.FOUND)
            .header(HttpHeaders.SET_COOKIE, cookie.toString())
            .location(URI.create(back)).build();
    }

    /** Starts the event in CCD as the user, and returns what its start handler sent. */
    @GetMapping("/api/cases/{caseReference}/event/{eventId}")
    public ResponseEntity<Object> start(@PathVariable long caseReference, @PathVariable String eventId,
                                        @CookieValue(name = SESSION, required = false) String session)
        throws IOException {
        UserInfo user = user(session);
        if (user == null) {
            return error(HttpStatus.UNAUTHORIZED, "Sign in again");
        }
        try {
            StartEventResponse started = ccd.startEventForCaseWorker(
                bearer(session), serviceToken.generate(), user.getUid(), JURISDICTION, CASE_TYPE,
                String.valueOf(caseReference), eventId);
            Object payload = started.getCaseDetails().getData().get(PAYLOAD_FIELD);
            if (payload == null) {
                return error(HttpStatus.CONFLICT, "The event sent nothing to show");
            }
            return ResponseEntity.ok(new Started(
                started.getToken(), mapper.readTree(payload.toString()), kind(user),
                manageCasesUrl + "/cases/case-details/" + caseReference));
        } catch (FeignException e) {
            return refused(e);
        }
    }

    /** Submits the event in CCD as the user, with what the screen collected as its payload. */
    @PostMapping("/api/cases/{caseReference}/event/{eventId}")
    public ResponseEntity<Object> submit(@PathVariable long caseReference, @PathVariable String eventId,
                                         @CookieValue(name = SESSION, required = false) String session,
                                         @RequestBody Submission submission) throws IOException {
        UserInfo user = user(session);
        if (user == null) {
            return error(HttpStatus.UNAUTHORIZED, "Sign in again");
        }
        try {
            ccd.submitEventForCaseWorker(
                bearer(session), serviceToken.generate(), user.getUid(), JURISDICTION, CASE_TYPE,
                String.valueOf(caseReference), true,
                CaseDataContent.builder()
                    .eventToken(submission.token())
                    .event(Event.builder().id(eventId).build())
                    .data(Map.of(PAYLOAD_FIELD, mapper.writeValueAsString(submission.payload())))
                    .build());
            return ResponseEntity.ok(Map.of("saved", true));
        } catch (FeignException e) {
            return refused(e);
        }
    }

    private UserInfo user(String session) {
        if (session == null || session.isBlank()) {
            return null;
        }
        try {
            return userService.getUserInfo(bearer(session));
        } catch (RuntimeException e) {
            // An expired or unknown token is the same as none: the user signs in again.
            return null;
        }
    }

    private static String kind(UserInfo user) {
        List<String> roles = user.getRoles() == null ? List.of() : user.getRoles();
        if (roles.contains("caseworker-civil-solicitor")) {
            return "solicitor";
        }
        return roles.contains("citizen") ? "citizen" : "court";
    }

    /** CCD's answer, with the errors a handler rejected the event with when there are any. */
    private ResponseEntity<Object> refused(FeignException e) throws IOException {
        log.info("CCD refused the event: {} {}", e.status(), e.contentUTF8());
        List<String> errors = new ArrayList<>();
        try {
            JsonNode body = mapper.readTree(e.contentUTF8());
            body.path("callbackErrors").forEach(error -> errors.add(error.asText()));
            if (errors.isEmpty() && body.hasNonNull("message")) {
                errors.add(body.get("message").asText());
            }
        } catch (IOException notJson) {
            // Falls through to the status alone.
        }
        HttpStatus status = HttpStatus.resolve(e.status()) == null ? HttpStatus.BAD_GATEWAY : HttpStatus.valueOf(e.status());
        return error(status, errors.isEmpty() ? "CCD refused the event (" + e.status() + ")" : String.join(" ", errors));
    }

    private static ResponseEntity<Object> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
