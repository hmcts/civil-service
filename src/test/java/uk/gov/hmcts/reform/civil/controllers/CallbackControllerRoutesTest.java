package uk.gov.hmcts.reform.civil.controllers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.CallbackRequest;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.ccd.client.model.SubmittedCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackHandlerFactory;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.callback.CallbackType;
import uk.gov.hmcts.reform.civil.callback.CallbackVersion;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.callback.TaskCompletionSubmittedCallbackResponse;
import uk.gov.hmcts.reform.civil.model.taskmanagement.ClientContext;
import uk.gov.hmcts.reform.civil.model.taskmanagement.Task;
import uk.gov.hmcts.reform.civil.model.taskmanagement.UserTask;
import uk.gov.hmcts.reform.civil.service.http.HttpResponseHeadersService;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.CASE_TYPE;
import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.GENERALAPPLICATION_CASE_TYPE;
import static uk.gov.hmcts.reform.civil.callback.CallbackParams.Params.BEARER_TOKEN;

@ExtendWith(MockitoExtension.class)
class CallbackControllerRoutesTest {

    private static final String AUTHORISATION = "Bearer user-token";

    @Mock
    private CallbackHandlerFactory callbackHandlerFactory;
    @Mock
    private CaseDetailsConverter caseDetailsConverter;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final HttpResponseHeadersService responseHeadersService = new HttpResponseHeadersService(objectMapper);

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
            new CallbackController(callbackHandlerFactory, caseDetailsConverter, responseHeadersService)
        ).setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper)).build();
    }

    // The first four are the submit callbacks the CCD definitions name, which have their own fixed routes.
    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
        "/cases/callbacks/about-to-submit, ABOUT_TO_SUBMIT, null, null",
        "/cases/callbacks/submitted, SUBMITTED, null, null",
        "/cases/callbacks/version/V_1/about-to-submit, ABOUT_TO_SUBMIT, V_1, null",
        "/cases/callbacks/version/V_2/about-to-submit, ABOUT_TO_SUBMIT, V_2, null",
        "/cases/callbacks/about-to-start, ABOUT_TO_START, null, null",
        "/cases/callbacks/mid/start-claim, MID, null, start-claim",
        "/cases/callbacks/version/V_1/submitted, SUBMITTED, V_1, null",
        "/cases/callbacks/version/V_1/mid/start-claim, MID, V_1, start-claim"
    })
    void dispatchesEachPathWithItsTypeVersionAndPage(String path, CallbackType type, CallbackVersion version,
                                                     String pageId) throws Exception {
        when(callbackHandlerFactory.dispatch(any())).thenReturn(
            AboutToStartOrSubmitCallbackResponse.builder().data(Map.of("field", "value")).build());

        callback(path, CASE_TYPE)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.field").value("value"))
            .andExpect(header().doesNotExist(HttpResponseHeadersService.CLIENT_CONTEXT));

        CallbackParams params = dispatchedParams();
        assertThat(params.getType()).isEqualTo(type);
        assertThat(params.getVersion()).isEqualTo(version);
        assertThat(params.getPageId()).isEqualTo(pageId);
        assertThat(params.getParams()).containsEntry(BEARER_TOKEN, AUTHORISATION);
        assertThat(params.getRequest().getEventId()).isEqualTo("CREATE_CLAIM");
        assertThat(params.isCivilCaseType()).isTrue();
        assertThat(params.isGeneralApplicationCaseType()).isFalse();
    }

    @Test
    void dispatchesGeneralApplicationCallbacksAsGeneralApplicationCaseType() throws Exception {
        when(callbackHandlerFactory.dispatch(any())).thenReturn(AboutToStartOrSubmitCallbackResponse.builder().build());

        callback("/cases/callbacks/about-to-submit", GENERALAPPLICATION_CASE_TYPE).andExpect(status().isOk());

        CallbackParams params = dispatchedParams();
        assertThat(params.isGeneralApplicationCaseType()).isTrue();
        assertThat(params.isCivilCaseType()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"/cases/callbacks/submitted", "/cases/callbacks/version/V_1/submitted"})
    void returnsTheClientContextHeaderForATaskASubmittedCallbackCompletes(String path) throws Exception {
        TaskCompletionSubmittedCallbackResponse submitted = new TaskCompletionSubmittedCallbackResponse()
            .setConfirmationHeader("# Your reply has been sent")
            .setClientContext(new ClientContext().setUserTask(new UserTask(new Task().setId("task-1"), true)));
        when(callbackHandlerFactory.dispatch(any())).thenReturn(submitted);

        callback(path, CASE_TYPE)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.confirmation_header").value("# Your reply has been sent"))
            .andExpect(header().string(
                HttpResponseHeadersService.CLIENT_CONTEXT,
                responseHeadersService.clientContextHeader(submitted).orElseThrow()
            ));
    }

    @Test
    void returnsNoClientContextHeaderWhenASubmittedCallbackNamesNoTask() throws Exception {
        when(callbackHandlerFactory.dispatch(any())).thenReturn(
            SubmittedCallbackResponse.builder().confirmationHeader("# Sent").build());

        callback("/cases/callbacks/submitted", CASE_TYPE)
            .andExpect(status().isOk())
            .andExpect(header().doesNotExist(HttpResponseHeadersService.CLIENT_CONTEXT));
    }

    private ResultActions callback(String path, String caseTypeId) throws Exception {
        CallbackRequest request = CallbackRequest.builder()
            .eventId("CREATE_CLAIM")
            .caseDetails(CaseDetails.builder().id(1234L).caseTypeId(caseTypeId).data(Map.of()).build())
            .build();
        return mockMvc.perform(post(path)
            .header(HttpHeaders.AUTHORIZATION, AUTHORISATION)
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(request)));
    }

    private CallbackParams dispatchedParams() {
        ArgumentCaptor<CallbackParams> captor = ArgumentCaptor.forClass(CallbackParams.class);
        verify(callbackHandlerFactory).dispatch(captor.capture());
        return captor.getValue();
    }
}
