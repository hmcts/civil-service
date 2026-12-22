package uk.gov.hmcts.reform.civil.handler.callback.user.documentremoval;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.CallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.SubmittedCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.Callback;
import uk.gov.hmcts.reform.civil.callback.CallbackHandler;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.documentremoval.DocumentToKeepCollection;
import uk.gov.hmcts.reform.civil.service.documentremoval.DocumentRemovalCaseDataDTO;
import uk.gov.hmcts.reform.civil.service.documentremoval.DocumentRemovalService;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.Map;

import static uk.gov.hmcts.reform.civil.callback.CallbackParams.Params.BEARER_TOKEN;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_START;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.SUBMITTED;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.REMOVE_DOCUMENT;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentRemovalHandler extends CallbackHandler {

    private final ObjectMapper mapper;
    private final DocumentRemovalService documentRemovalService;
    private static final List<CaseEvent> EVENTS = Collections.singletonList(REMOVE_DOCUMENT);

    @Override
    protected Map<String, Callback> callbacks() {
        return Map.of(
            callbackKey(ABOUT_TO_START), this::retrieveDocuments,
            callbackKey(ABOUT_TO_SUBMIT), this::removeDocuments,
            callbackKey(SUBMITTED), this::purgeRemovedDocuments
        );
    }

    @Override
    public List<CaseEvent> handledEvents() {
        return EVENTS;
    }

    /**
     * The event has committed, so the removal is final: delete the removed documents from the document store and
     * from any general application that owns them. A failure cannot undo the event; it is shown to the caseworker
     * and logged for support.
     */
    private CallbackResponse purgeRemovedDocuments(CallbackParams params) {
        CaseData caseData = params.getCaseData();
        List<String> notFullyRemoved = documentRemovalService.purgeRemovedDocuments(
            params.getCaseDataBefore(), caseData, caseData.getCcdCaseReference(),
            params.getParams().get(BEARER_TOKEN).toString());
        if (notFullyRemoved.isEmpty()) {
            return SubmittedCallbackResponse.builder().build();
        }
        return SubmittedCallbackResponse.builder()
            .confirmationHeader("# Some documents were not fully removed")
            .confirmationBody("The following documents were removed from this case but could not be deleted from "
                + "the document store or from a general application: "
                + notFullyRemoved.stream().map(DocumentRemovalHandler::escapeMarkdown).collect(Collectors.joining(", "))
                + ". Raise this with the Civil support team so they can be removed.")
            .build();
    }

    private CallbackResponse retrieveDocuments(CallbackParams params) {
        CaseData caseData = params.getCaseData();

        log.info("Invoking event document removal about to start callback for Case ID: {}",
            caseData.getCcdCaseReference());

        List<DocumentToKeepCollection> docsToRemoveCollection = documentRemovalService.getCaseDocumentsList(caseData);

        log.info("Retrieved {} case documents to remove from Case ID {}", docsToRemoveCollection.size(),
            caseData.getCcdCaseReference());

        caseData.setDocumentToKeepCollection(docsToRemoveCollection);

        return AboutToStartOrSubmitCallbackResponse.builder()
            .data(caseData.toMap(mapper))
            .build();
    }

    private CallbackResponse removeDocuments(CallbackParams params) {
        CaseData caseData = params.getCaseData();
        log.info("Invoking event document removal about to submit callback for Case ID: {}",
            caseData.getCcdCaseReference());

        DocumentRemovalCaseDataDTO documentRemovalCaseDataDTO =
            documentRemovalService.removeDocuments(caseData, caseData.getCcdCaseReference(),
                params.getParams().get(BEARER_TOKEN).toString());

        return AboutToStartOrSubmitCallbackResponse.builder()
            .data(documentRemovalCaseDataDTO.getCaseData().toMap(mapper))
            .warnings(buildWarnings(documentRemovalCaseDataDTO))
            .build();
    }

    private List<String> buildWarnings(DocumentRemovalCaseDataDTO documentRemovalCaseDataDTO) {
        List<String> warnings = new ArrayList<>();
        if (documentRemovalCaseDataDTO.getDocumentsMarkedForDelete() != null
            && !documentRemovalCaseDataDTO.getDocumentsMarkedForDelete().isEmpty()) {
            documentRemovalCaseDataDTO.getDocumentsMarkedForDelete().forEach(document -> {
                StringBuilder warningBuilder = new StringBuilder();
                warningBuilder.append(document.getSystemGenerated().equals(YesOrNo.YES) ? "System Generated" : "User")
                    .append(" Document ")
                    .append(document.getCaseDocumentToKeep().getDocumentFilename())
                    .append(" (")
                    .append(document.getDocumentId())
                    .append(") will be removed from the case");

                warnings.add(warningBuilder.toString());
            });
        }
        if (documentRemovalCaseDataDTO.getDocumentsNotCheckable() != null) {
            documentRemovalCaseDataDTO.getDocumentsNotCheckable().forEach(document -> warnings.add(
                "Document " + document.getCaseDocumentToKeep().getDocumentFilename() + " (" + document.getDocumentId()
                    + ") will be removed from the case but not deleted from the document store, because its owner "
                    + "could not be checked. Raise this with the Civil support team."));
        }

        return warnings;
    }

    /**
     * File names are user supplied and the confirmation body is rendered as markdown.
     */
    static String escapeMarkdown(String text) {
        return text == null ? "" : text.replaceAll("([\\\\`*_{}\\[\\]()#+\\-.!|<>~])", "\\\\$1");
    }
}
