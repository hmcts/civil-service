package uk.gov.hmcts.reform.civil.multiparty.journey;

import com.fasterxml.jackson.databind.ObjectMapper;
import feign.FeignException;
import feign.Request;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import uk.gov.hmcts.reform.authorisation.generators.AuthTokenGenerator;
import uk.gov.hmcts.reform.ccd.client.CoreCaseDataApi;
import uk.gov.hmcts.reform.ccd.client.model.CaseDataContent;
import uk.gov.hmcts.reform.ccd.client.model.StartEventResponse;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;
import uk.gov.hmcts.reform.civil.multiparty.model.ResponseType;
import uk.gov.hmcts.reform.civil.testutils.ObjectMapperFactory;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ScreenSubmissionsTest {

    private static final long CASE = 1_800_000_000_000_026L;

    private final CoreCaseDataApi ccd = mock(CoreCaseDataApi.class);
    private final AuthTokenGenerator serviceTokens = () -> "s2s";
    private final ObjectMapper mapper = ObjectMapperFactory.instance();
    private final MultipartyActions actions = mock(MultipartyActions.class);
    private final CaseUser user = CaseUser.solicitor("u1", "ORG");
    private final MultipartyActions.RespondRequest request = new MultipartyActions.RespondRequest(UUID.randomUUID(),
        List.of(new MultipartyActions.DefendantResponse(UUID.randomUUID(), ResponseType.FULL_DEFENCE, null)));

    @Test
    void submitsThroughCcdAsTheExternalEventWithThePayloadInSdkEventPayload() throws Exception {
        when(ccd.startEvent("Bearer user", "s2s", String.valueOf(CASE), "ext:mpRespond"))
            .thenReturn(StartEventResponse.builder().token("event-token").build());

        new ScreenSubmissions(actions, ccd, serviceTokens, mapper, true).respond(user, "Bearer user", CASE, request);

        ArgumentCaptor<CaseDataContent> content = ArgumentCaptor.forClass(CaseDataContent.class);
        verify(ccd).createEvent(eq("Bearer user"), eq("s2s"), eq(String.valueOf(CASE)), content.capture());
        assertThat(content.getValue().getEventToken()).isEqualTo("event-token");
        assertThat(content.getValue().getEvent().getId()).isEqualTo("ext:mpRespond");
        Map<?, ?> data = (Map<?, ?>) content.getValue().getData();
        assertThat(mapper.readValue((String) data.get("sdkEventPayload"), MultipartyActions.RespondRequest.class))
            .isEqualTo(request);
        verifyNoInteractions(actions);
    }

    @Test
    void reportsTheHandlersReasonsWhenCcdRejectsTheSubmission() {
        when(ccd.startEvent(any(), any(), any(), any()))
            .thenReturn(StartEventResponse.builder().token("event-token").build());
        when(ccd.createEvent(any(), any(), any(), any())).thenThrow(new FeignException.UnprocessableEntity(
            "rejected", Request.create(Request.HttpMethod.POST, "/cases", Map.of(), null, StandardCharsets.UTF_8,
                null),
            "{\"callbackErrors\":[\"You do not act for Driver 06 on claim 1\"]}".getBytes(StandardCharsets.UTF_8),
            Map.of()));

        ScreenSubmissions submissions = new ScreenSubmissions(actions, ccd, serviceTokens, mapper, true);

        assertThatThrownBy(() -> submissions.respond(user, "Bearer user", CASE, request))
            .isInstanceOf(ScreenSubmissions.SubmissionRejected.class)
            .hasMessage("You do not act for Driver 06 on claim 1");
    }

    @Test
    void callsTheActionsDirectlyWhenTheEventsAreOff() {
        when(actions.respond(user, CASE, null, request))
            .thenReturn(new MultipartyActions.Outcome(null, "Responses filed for claim 1"));

        String summary = new ScreenSubmissions(actions, ccd, serviceTokens, mapper, false)
            .respond(user, "Bearer user", CASE, request);

        assertThat(summary).isEqualTo("Responses filed for claim 1");
        verifyNoInteractions(ccd);
    }
}
