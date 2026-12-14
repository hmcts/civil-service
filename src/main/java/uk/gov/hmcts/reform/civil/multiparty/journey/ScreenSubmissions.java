package uk.gov.hmcts.reform.civil.multiparty.journey;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.FeignException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.ccd.sdk.api.DecentralisedConfigBuilder;
import uk.gov.hmcts.reform.authorisation.generators.AuthTokenGenerator;
import uk.gov.hmcts.reform.ccd.client.CoreCaseDataApi;
import uk.gov.hmcts.reform.ccd.client.model.CaseDataContent;
import uk.gov.hmcts.reform.ccd.client.model.Event;
import uk.gov.hmcts.reform.ccd.client.model.StartEventResponse;
import uk.gov.hmcts.reform.civil.multiparty.access.AccessRefused;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * How the PoC screens submit. With {@code civil.multiparty-poc.external-events=true} a submission goes through CCD as
 * the {@code ext:} event, the way a service-owned frontend submits: data-store starts the event as the user, then
 * takes the payload in {@code sdkEventPayload} and calls this service's {@code /ccd-persistence}, where
 * {@link MultipartyEvents} applies it. So CCD records the event in the case history and moves the case state. Without
 * it (unit tests, or a stack without the events' definitions) the screens call {@link MultipartyActions} directly.
 */
@Component
public class ScreenSubmissions {

    private final MultipartyActions actions;
    private final CoreCaseDataApi ccd;
    private final AuthTokenGenerator serviceTokens;
    private final ObjectMapper mapper;
    private final boolean throughCcd;

    public ScreenSubmissions(MultipartyActions actions, CoreCaseDataApi ccd, AuthTokenGenerator serviceTokens,
                             ObjectMapper mapper,
                             @Value("${civil.multiparty-poc.external-events:false}") boolean throughCcd) {
        this.actions = actions;
        this.ccd = ccd;
        this.serviceTokens = serviceTokens;
        this.mapper = mapper;
        this.throughCcd = throughCcd;
    }

    public String respond(CaseUser user, String bearerToken, long caseReference,
                          MultipartyActions.RespondRequest request) {
        if (!throughCcd) {
            return actions.respond(user, caseReference, null, request).summary();
        }
        submit(bearerToken, caseReference, MultipartyEvents.RESPOND.id(), request);
        return "Responses filed";
    }

    public String decide(CaseUser user, String bearerToken, long caseReference,
                         MultipartyActions.DecideRequest request) {
        if (!throughCcd) {
            return actions.decide(user, caseReference, null, request).summary();
        }
        submit(bearerToken, caseReference, MultipartyEvents.DECIDE.id(), request);
        return "Decisions saved";
    }

    private void submit(String bearerToken, long caseReference, String eventId, Object payload) {
        String serviceToken = serviceTokens.generate();
        String caseId = String.valueOf(caseReference);
        try {
            StartEventResponse start = ccd.startEvent(bearerToken, serviceToken, caseId, eventId);
            CaseDataContent content = CaseDataContent.builder()
                .eventToken(start.getToken())
                .event(Event.builder().id(eventId).build())
                .data(Map.of(DecentralisedConfigBuilder.PAYLOAD_FIELD, mapper.writeValueAsString(payload)))
                .build();
            ccd.createEvent(bearerToken, serviceToken, caseId, content);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not write the " + eventId + " payload", e);
        } catch (FeignException e) {
            if (e.status() == 403 || e.status() == 404) {
                throw new AccessRefused("CCD did not let you take this action on case " + caseId);
            }
            throw new SubmissionRejected(reasons(e));
        }
    }

    /** The handler's rejection reasons, which data-store returns as the 422's callback errors. */
    private String reasons(FeignException e) {
        List<String> reasons = new ArrayList<>();
        try {
            JsonNode body = mapper.readTree(e.contentUTF8());
            body.path("callbackErrors").forEach(error -> reasons.add(error.asText()));
            if (reasons.isEmpty() && body.hasNonNull("message")) {
                StringBuilder message = new StringBuilder(body.get("message").asText());
                // data-store's own validation names the fields it rejected
                body.path("details").path("field_errors").forEach(error -> message.append("; ")
                    .append(error.path("id").asText()).append(": ").append(error.path("message").asText()));
                reasons.add(message.toString());
            }
        } catch (JsonProcessingException | RuntimeException unreadable) {
            reasons.add("CCD rejected the submission (" + e.status() + ")");
        }
        return reasons.isEmpty() ? "CCD rejected the submission (" + e.status() + ")" : String.join("; ", reasons);
    }

    /** CCD, or the event handler behind it, refused the submission. */
    public static class SubmissionRejected extends RuntimeException {

        private static final long serialVersionUID = 1L;

        public SubmissionRejected(String message) {
            super(message);
        }
    }
}
