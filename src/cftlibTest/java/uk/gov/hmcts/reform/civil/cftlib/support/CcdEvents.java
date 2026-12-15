package uk.gov.hmcts.reform.civil.cftlib.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.SneakyThrows;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Submits case events to CCD as a user filling in the event's form in ExUI would.
 *
 * <p>A test gives the answers the user types. This starts the event, then takes the form's pages in order, as ExUI
 * does: it skips a page whose show condition fails, sends each page it shows to CCD's validate endpoint, which runs
 * the page's mid-event callback, and keeps what the callback returns. It then submits what the form holds: the
 * answers, and the values the callbacks gave fields the user was shown.
 *
 * <p>It fails the test, before submitting, if an answer is for a field ExUI wouldn't have shown, since the test
 * would then be submitting a form no user could have filled in. See {@link ShowConditions}.
 */
public final class CcdEvents {

    private static final String DATA_STORE = "http://localhost:4452";
    private static final String JURISDICTION = "CIVIL";
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() { };

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper mapper = new ObjectMapper();
    private final ShowConditions conditions;
    private final Supplier<String> serviceToken;

    /**
     * A signed in user: their IDAM id and their bearer token.
     */
    public record User(String id, String authorisation) {
    }

    /**
     * Makes a client.
     *
     * @param serviceToken a service token CCD accepts, such as ExUI's
     */
    public CcdEvents(ShowConditions conditions, Supplier<String> serviceToken) {
        this.conditions = conditions;
        this.serviceToken = serviceToken;
    }

    /**
     * Creates a case with an event and returns its reference.
     */
    public long create(User user, String caseType, String event, Map<String, Object> answers) {
        return run(user, caseType, null, event, answers);
    }

    /**
     * Submits an event on a case.
     */
    public void submit(User user, String caseType, long reference, String event, Map<String, Object> answers) {
        run(user, caseType, reference, event, answers);
    }

    private long run(User user, String caseType, Long reference, String event, Map<String, Object> answers) {
        String caseTypeUrl = DATA_STORE + "/caseworkers/" + user.id() + "/jurisdictions/" + JURISDICTION
            + "/case-types/" + caseType;
        String caseUrl = reference == null ? caseTypeUrl : caseTypeUrl + "/cases/" + reference;
        JsonNode started = send(user, "GET", caseUrl + "/event-triggers/" + event + "/token", null, 200);
        String token = started.path("token").asText();

        // What the form holds: the case as the event's start callback left it, then each page's answers.
        Map<String, Object> form = new LinkedHashMap<>(
            mapper.convertValue(started.path("case_details").path("case_data"), MAP));
        // What the form will submit.
        Map<String, Object> submission = new LinkedHashMap<>();
        Set<String> answered = new LinkedHashSet<>();

        for (String page : conditions.pages(caseType, event)) {
            if (!conditions.showsPage(caseType, event, page, form)) {
                continue;
            }
            Set<String> onPage = conditions.answerableFieldsOn(caseType, event, page);
            answers.forEach((field, answer) -> {
                if (onPage.contains(field)) {
                    form.put(field, answer);
                }
            });
            Set<String> shown = conditions.shownFields(caseType, event, form);
            Map<String, Object> pageData = new LinkedHashMap<>();
            for (String field : onPage) {
                if (shown.contains(field) && form.get(field) != null) {
                    pageData.put(field, form.get(field));
                    answered.add(field);
                }
            }
            submission.putAll(pageData);
            // A hidden field the definition says to retain is submitted with the value the form holds for it.
            Set<String> retained = conditions.retainedFieldsOn(caseType, event, page);
            for (String field : retained) {
                if (!shown.contains(field) && form.get(field) != null) {
                    submission.put(field, form.get(field));
                }
            }

            Map<String, Object> body = new LinkedHashMap<>();
            if (reference != null) {
                body.put("case_reference", reference);
            }
            body.put("data", pageData);
            body.put("event", Map.of("id", event));
            body.put("event_data", submission);
            body.put("event_token", token);
            JsonNode validated = send(user, "POST", caseTypeUrl + "/validate?pageId=" + event + page, body, 200);
            // The page's mid-event callback may set fields, which later pages' conditions and the submission see.
            mapper.convertValue(validated.path("data"), MAP).forEach((field, value) -> {
                form.put(field, value);
                if (submission.containsKey(field) || retained.contains(field) && value != null) {
                    submission.put(field, value);
                }
            });
        }

        Map<String, Object> unshown = new LinkedHashMap<>(answers);
        unshown.keySet().removeAll(answered);
        if (!unshown.isEmpty()) {
            List<String> reasons = conditions.notShown(caseType, event, form, unshown);
            throw new AssertionError(event + " was given answers ExUI wouldn't have asked for:\n  "
                + String.join("\n  ", reasons.isEmpty() ? unshown.keySet().stream().sorted().toList() : reasons));
        }

        Map<String, Object> body = Map.of("data", submission, "event", Map.of("id", event), "event_token", token);
        JsonNode submitted = send(user, "POST", reference == null ? caseTypeUrl + "/cases" : caseUrl + "/events",
                                  body, 201);
        return Objects.requireNonNullElseGet(reference, () -> submitted.path("id").asLong());
    }

    @SneakyThrows
    private JsonNode send(User user, String method, String url, Object body, int expected) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
            .header("Content-Type", "application/json")
            .header("Authorization", user.authorisation())
            .header("ServiceAuthorization", serviceToken.get());
        if (body == null) {
            request.GET();
        } else {
            request.method(method, HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));
        }
        HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != expected) {
            throw new AssertionError(method + " " + url + " answered " + response.statusCode() + ": "
                + response.body());
        }
        return mapper.readTree(response.body());
    }
}
