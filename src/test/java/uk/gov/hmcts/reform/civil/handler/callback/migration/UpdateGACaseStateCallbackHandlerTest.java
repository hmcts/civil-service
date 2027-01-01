package uk.gov.hmcts.reform.civil.handler.callback.migration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.ccd.client.model.CallbackRequest;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.callback.CallbackType;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.model.common.Element;
import uk.gov.hmcts.reform.civil.service.documentremoval.DocumentRemovalService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UpdateGACaseStateCallbackHandlerTest {

    private ObjectMapper objectMapper;
    private UpdateGACaseStateCallbackHandler handler;
    private DocumentRemovalService documentRemovalService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        documentRemovalService = mock(DocumentRemovalService.class);
        handler = new UpdateGACaseStateCallbackHandler(objectMapper, documentRemovalService);
    }

    @Test
    void shouldRemoveTheNamedDocumentsFromTheDataCcdSentAndKeepEverythingElse() {
        GeneralApplicationCaseData caseData = mock(GeneralApplicationCaseData.class);
        when(caseData.getGaDocumentsToRemove()).thenReturn(List.of(
            new Element<String>().setId(UUID.randomUUID()).setValue("https://dm/123")));
        Map<String, Object> raw = new HashMap<>();
        raw.put("gaAddlDoc", List.of());
        raw.put("fieldTheModelDoesNotCarry", "keep me");
        raw.put("emptyFieldCcdHolds", "");
        raw.put("gaDocumentsToRemove", List.of(Map.of("id", "1", "value", "https://dm/123")));
        when(documentRemovalService.removeDocumentUrls(org.mockito.ArgumentMatchers.anyMap(), org.mockito.ArgumentMatchers.eq(List.of("https://dm/123"))))
            .thenAnswer(invocation -> invocation.getArgument(0));
        CallbackParams params = mock(CallbackParams.class);
        when(params.getType()).thenReturn(CallbackType.ABOUT_TO_SUBMIT);
        when(params.getGeneralApplicationCaseData()).thenReturn(caseData);
        when(params.getRequest()).thenReturn(CallbackRequest.builder()
            .caseDetails(CaseDetails.builder().data(raw).build()).build());

        AboutToStartOrSubmitCallbackResponse response =
            (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

        assertThat(response.getData())
            .containsEntry("fieldTheModelDoesNotCarry", "keep me")
            .containsEntry("emptyFieldCcdHolds", "")
            .containsKey("gaAddlDoc")
            .doesNotContainKey("gaDocumentsToRemove");
        verify(caseData, never()).toMap(objectMapper);
    }

    @Test
    void shouldNotTouchDocumentsWhenNoneAreNamed() {
        GeneralApplicationCaseData caseData = mock(GeneralApplicationCaseData.class);
        when(caseData.toMap(objectMapper)).thenReturn(Map.of("other", "x"));
        CallbackParams params = mock(CallbackParams.class);
        when(params.getType()).thenReturn(CallbackType.ABOUT_TO_SUBMIT);
        when(params.getGeneralApplicationCaseData()).thenReturn(caseData);

        handler.handle(params);

        verifyNoInteractions(documentRemovalService);
    }

    @Test
    void shouldReturnResponseWithState_whenNextStateIsPresent() {
        // Arrange
        String nextState = "APPLICATION_SUBMITTED";
        GeneralApplicationCaseData caseData = mock(GeneralApplicationCaseData.class);
        when(caseData.getNextState()).thenReturn(nextState);
        when(caseData.toMap(objectMapper)).thenReturn(Map.of());

        CallbackParams params = mock(CallbackParams.class);
        when(params.getType()).thenReturn(CallbackType.ABOUT_TO_SUBMIT);
        when(params.getGeneralApplicationCaseData()).thenReturn(caseData);

        // Act
        AboutToStartOrSubmitCallbackResponse response =
            (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

        // Assert
        assertThat(response.getState()).isEqualTo(nextState);
        assertThat(response.getData()).doesNotContainKey("nextState");
    }

    @Test
    void shouldReturnResponseWithoutState_whenNextStateIsNull() {
        // Arrange
        GeneralApplicationCaseData caseData = mock(GeneralApplicationCaseData.class);
        when(caseData.getNextState()).thenReturn(null);
        when(caseData.toMap(objectMapper)).thenReturn(Map.of());

        CallbackParams params = mock(CallbackParams.class);
        when(params.getType()).thenReturn(CallbackType.ABOUT_TO_SUBMIT);
        when(params.getGeneralApplicationCaseData()).thenReturn(caseData);

        // Act
        AboutToStartOrSubmitCallbackResponse response =
            (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

        // Assert
        assertThat(response.getState()).isNull();
        assertThat(response.getData()).doesNotContainKey("nextState");
    }

    @Test
    void shouldReturnEmptyResponseOnSubmittedCallback() {
        CallbackParams params = mock(CallbackParams.class);
        when(params.getType()).thenReturn(CallbackType.SUBMITTED);

        Object response = handler.handle(params);

        assertThat(response).isNotNull();
    }

    @Test
    void shouldReturnHandledEvents() {
        assertThat(handler.handledEvents())
            .containsExactly(CaseEvent.UPDATE_CASE_DATA);
    }
}
