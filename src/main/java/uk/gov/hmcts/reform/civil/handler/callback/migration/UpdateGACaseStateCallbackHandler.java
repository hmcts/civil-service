package uk.gov.hmcts.reform.civil.handler.callback.migration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.ImmutableMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.CallbackResponse;
import uk.gov.hmcts.reform.civil.callback.Callback;
import uk.gov.hmcts.reform.civil.callback.CallbackHandler;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.ga.callback.GeneralApplicationCallbackHandler;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.model.common.Element;
import uk.gov.hmcts.reform.civil.service.documentremoval.DocumentRemovalService;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.SUBMITTED;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.UPDATE_CASE_DATA;

@Slf4j
@Component
@RequiredArgsConstructor
public class UpdateGACaseStateCallbackHandler extends CallbackHandler  implements GeneralApplicationCallbackHandler {

    private final ObjectMapper objectMapper;
    private final DocumentRemovalService documentRemovalService;
    private static final List<CaseEvent> EVENTS = Collections.singletonList(UPDATE_CASE_DATA);

    @Override
    protected Map<String, Callback> callbacks() {
        return new ImmutableMap.Builder<String, Callback>()
            .put(callbackKey(ABOUT_TO_SUBMIT), this::updateNextState)
            .put(callbackKey(SUBMITTED), this::emptySubmittedCallbackResponse)
            .build();
    }

    private CallbackResponse updateNextState(CallbackParams callbackParams) {
        GeneralApplicationCaseData caseData = callbackParams.getGeneralApplicationCaseData();
        final String nextState = caseData.getNextState();

        caseData.setNextState(null);

        List<String> documentsToRemove = Optional.ofNullable(caseData.getGaDocumentsToRemove()).orElse(List.of())
            .stream().map(Element::getValue).filter(Objects::nonNull).toList();
        Map<String, Object> data;
        if (documentsToRemove.isEmpty()) {
            caseData.setGaDocumentsToRemove(null);
            data = caseData.toMap(objectMapper);
        } else {
            // CCD replaces the application's data with this response. Start from the data CCD sent, not from
            // GeneralApplicationCaseData.toMap, which would leave out (and so wipe) any field the model does not
            // carry or drops as empty.
            data = new HashMap<>(callbackParams.getRequest().getCaseDetails().getData());
            data.remove(DocumentRemovalService.GA_DOCUMENTS_TO_REMOVE);
            data.remove("nextState");
            data = documentRemovalService.removeDocumentUrls(data, documentsToRemove);
            log.info("Removed {} document(s) from general application {}", documentsToRemove.size(),
                caseData.getCcdCaseReference());
        }

        AboutToStartOrSubmitCallbackResponse.AboutToStartOrSubmitCallbackResponseBuilder responseBuilder = AboutToStartOrSubmitCallbackResponse.builder()
            .data(data);

        if (nextState != null) {
            responseBuilder.state(nextState);
        }

        return responseBuilder.build();
    }

    @Override
    public List<CaseEvent> handledEvents() {
        return EVENTS;
    }
}
