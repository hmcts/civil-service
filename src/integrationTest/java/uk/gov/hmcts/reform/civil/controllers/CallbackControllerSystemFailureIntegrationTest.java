package uk.gov.hmcts.reform.civil.controllers;

import com.microsoft.applicationinsights.TelemetryClient;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import uk.gov.hmcts.reform.ccd.client.model.CallbackRequest;
import uk.gov.hmcts.reform.civil.BaseIntegrationTest;
import uk.gov.hmcts.reform.civil.callback.CallbackHandlerFactory;
import uk.gov.hmcts.reform.civil.sampledata.CaseDetailsBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.CREATE_CLAIM;

/**
 * DTSCCI-7095 through the whole application: the real controller, the real {@code user-roles} header
 * binding, JSON serialisation and the real exception advice. A failing system-user callback comes back as
 * a 200 carrying one labelled error (CCD then answers 422 callbackErrors); a real user still gets the
 * existing 500 and never the labelled error.
 */
class CallbackControllerSystemFailureIntegrationTest extends BaseIntegrationTest {

    private static final String SYSTEM_ROLES = "caseworker,caseworker-civil,caseworker-civil-systemupdate";
    private static final String USER_ROLES = "caseworker,caseworker-civil,caseworker-civil-admin";

    @MockitoBean
    private CallbackHandlerFactory callbackHandlerFactory;
    @MockitoBean
    private TelemetryClient telemetryClient;

    private CallbackRequest callbackRequest;

    @BeforeEach
    void setup() {
        callbackRequest = CallbackRequest.builder()
            .eventId(CREATE_CLAIM.name())
            .caseDetails(CaseDetailsBuilder.builder().atStateAwaitingRespondentAcknowledgement().build())
            .build();
    }

    @Test
    @SneakyThrows
    void systemUserAboutToSubmitFailureIsA200WithTheLabelledError() {
        when(callbackHandlerFactory.dispatch(any())).thenThrow(new NullPointerException("repayment plan is null"));

        post("/cases/callbacks/about-to-submit", SYSTEM_ROLES)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.errors.length()").value(1))
            .andExpect(jsonPath("$.errors[0]")
                           .value("NOT RETRYABLE: java.lang.NullPointerException: repayment plan is null"));
    }

    @Test
    @SneakyThrows
    void systemUserMidEventTransientFailureIsLabelledRetryable() {
        when(callbackHandlerFactory.dispatch(any()))
            .thenThrow(new org.springframework.web.client.ResourceAccessException("Read timed out"));

        post("/cases/callbacks/mid/start-claim", SYSTEM_ROLES)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.errors[0]").value(startsWith("RETRYABLE: ")));
    }

    @Test
    @SneakyThrows
    void realUserFailureKeepsTheExistingServerError() {
        when(callbackHandlerFactory.dispatch(any())).thenThrow(new NullPointerException("repayment plan is null"));

        MvcResult result = post("/cases/callbacks/about-to-submit", USER_ROLES)
            .andExpect(status().isInternalServerError())
            .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain("RETRYABLE");
    }

    @Test
    @SneakyThrows
    void requestWithoutUserRolesHeaderKeepsTheExistingServerError() {
        when(callbackHandlerFactory.dispatch(any())).thenThrow(new NullPointerException("repayment plan is null"));

        MvcResult result = post("/cases/callbacks/about-to-submit", null)
            .andExpect(status().isInternalServerError())
            .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain("RETRYABLE");
    }

    @Test
    @SneakyThrows
    void systemUserSubmittedCallbackFailureKeepsTheExistingServerError() {
        when(callbackHandlerFactory.dispatch(any())).thenThrow(new IllegalStateException("notification failed"));

        MvcResult result = post("/cases/callbacks/submitted", SYSTEM_ROLES)
            .andExpect(status().isInternalServerError())
            .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain("RETRYABLE");
    }

    @SneakyThrows
    private ResultActions post(String url, String userRoles) {
        var builder = MockMvcRequestBuilders.post(url)
            .header(HttpHeaders.AUTHORIZATION, BEARER_TOKEN)
            .contentType(MediaType.APPLICATION_JSON)
            .content(toJson(callbackRequest));
        if (userRoles != null) {
            builder.header("user-roles", userRoles);
        }
        return mockMvc.perform(builder);
    }
}
