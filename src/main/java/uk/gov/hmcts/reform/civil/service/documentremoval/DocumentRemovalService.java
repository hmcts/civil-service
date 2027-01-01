package uk.gov.hmcts.reform.civil.service.documentremoval;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.ccd.client.model.CaseDataContent;
import uk.gov.hmcts.reform.ccd.client.model.Event;
import uk.gov.hmcts.reform.ccd.client.model.StartEventResponse;
import uk.gov.hmcts.reform.ccd.document.am.model.Document;
import uk.gov.hmcts.reform.civil.documentmanagement.DocumentManagementService;
import uk.gov.hmcts.reform.civil.documentmanagement.DocumentNotFoundException;
import uk.gov.hmcts.reform.civil.documentmanagement.model.CaseDocumentToKeep;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.common.Element;
import uk.gov.hmcts.reform.civil.model.documentremoval.DocumentToKeep;
import uk.gov.hmcts.reform.civil.model.documentremoval.DocumentToKeepCollection;
import uk.gov.hmcts.reform.civil.model.genapplication.CaseLink;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;

import feign.FeignException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static java.lang.String.format;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.UPDATE_CASE_DATA;

@Service
@Slf4j
public class DocumentRemovalService {

    protected static final String CASE_DOCUMENT = "CaseDocument";
    protected static final String DOCUMENT_FILENAME = "document_filename";
    protected static final String DOCUMENT_URL = "document_url";
    protected static final String DOCUMENT_BINARY_URL = "document_binary_url";
    protected static final String DOCUMENT_UPLOAD_TIMESTAMP = "upload_timestamp";
    protected static final String DOCUMENT_UPLOADED_BY = "createdBy";
    protected static final String VALUE_KEY = "value";
    protected static final String CIVIL = "Civil";
    // keys CDAM writes into a document's metadata when it is attached to a case
    protected static final String METADATA_CASE_ID = "case_id";
    public static final String GA_DOCUMENTS_TO_REMOVE = "gaDocumentsToRemove";
    public static final String REMOVED_DOCUMENT_URLS = "removedDocumentUrls";
    public static final String DOCUMENTS_TO_PURGE = "documentsToPurge";
    private final ObjectMapper objectMapper;

    public DocumentRemovalService(ObjectMapper objectMapper, DocumentManagementService documentManagementService,
                                  CoreCaseDataService coreCaseDataService,
                                  @Value("${docStore.doc.removal.enabled:false}") boolean docStoreRemovalEnabled) {
        this.objectMapper = objectMapper;
        this.documentManagementService = documentManagementService;
        this.coreCaseDataService = coreCaseDataService;
        this.docStoreRemovalEnabled = docStoreRemovalEnabled;
    }

    private final DocumentManagementService documentManagementService;
    private final CoreCaseDataService coreCaseDataService;

    @Value("${docStore.doc.removal.enabled:false}")
    private final boolean docStoreRemovalEnabled;

    public List<DocumentToKeepCollection> getCaseDocumentsList(CaseData caseData) {
        JsonNode root = objectMapper.valueToTree(caseData);
        Map<JsonNode, String> documentNodes = new HashMap<>();

        log.info(format("Retrieving system generated document JSON nodes for case id %s", caseData.getCcdCaseReference()));
        retrieveDocumentNodes(root, documentNodes);
        log.info(format("Building system generated case document list for case id %s", caseData.getCcdCaseReference()));
        return buildCaseDocumentList(documentNodes);
    }

    public DocumentRemovalCaseDataDTO removeDocuments(CaseData caseData, Long caseId) {
        return removeDocuments(caseData, caseId, null);
    }

    /**
     * Removes the documents the caseworker did not keep from the claim's data (about-to-submit). If document store
     * removal is enabled, also works out here which of them may be deleted from the document store, and records
     * them in {@code documentsToPurge} for the submitted callback.
     *
     * <p>The owner has to be read now: CDAM only returns a document's metadata to a user if the owning case still
     * lists it, and by the submitted callback it is gone from the claim and from its applications. This callback
     * also runs for the warning pass, before the caseworker confirms, so nothing is deleted here; reading the owner
     * twice is harmless.</p>
     */
    public DocumentRemovalCaseDataDTO removeDocuments(CaseData caseData, Long caseId, String userAuthorisation) {
        List<DocumentToKeepCollection> allExistingDocumentsList = getCaseDocumentsList(caseData);

        ArrayList<DocumentToKeepCollection> documentsUserWantsDeletedList = new ArrayList<>(allExistingDocumentsList);
        Optional<List<DocumentToKeepCollection>> documentsUserWantsToKeepList = Optional.ofNullable(caseData.getDocumentToKeepCollection());
        documentsUserWantsToKeepList.ifPresent(documentsUserWantsDeletedList::removeAll);
        // Removal works by URL, so a document listed under two fields would lose both references if one is removed
        // and the other kept. Never remove a URL the caseworker kept anywhere.
        Set<String> keptUrls = documentsUserWantsToKeepList.orElse(List.of()).stream()
            .map(DocumentToKeepCollection::getValue).filter(Objects::nonNull)
            .map(DocumentToKeep::getCaseDocumentToKeep).filter(Objects::nonNull)
            .map(CaseDocumentToKeep::getDocumentUrl).filter(Objects::nonNull)
            .collect(Collectors.toSet());
        documentsUserWantsDeletedList.removeIf(document -> keptUrls.contains(
            document.getValue().getCaseDocumentToKeep().getDocumentUrl()));

        // Only the references are removed here. This callback also runs for the warning pass, before the
        // caseworker confirms, so the document store and any general application are purged after the event
        // commits, in purgeRemovedDocuments (submitted callback).
        log.info(format("Beginning removal of %s document from Case ID %s", documentsUserWantsDeletedList.size(), caseId));

        JsonNode caseDataJson = objectMapper.valueToTree(caseData);

        documentsUserWantsDeletedList.forEach(documentToDeleteCollection -> {
                removeDocumentFromJson(
                    caseDataJson, documentToDeleteCollection.getValue().getCaseDocumentToKeep().getDocumentUrl());
            }
        ); // remove document from case data JSON

        log.info(format("Document removal complete, removing DocumentToKeep collection "
            + "from CaseData JSON for case ID: %s", caseId));

        ((ObjectNode) caseDataJson).remove("documentToKeepCollection");
        recordRemovedUrls((ObjectNode) caseDataJson, documentsUserWantsDeletedList);
        List<DocumentToKeep> notCheckable = new ArrayList<>();
        List<String> purgeable = docStoreRemovalEnabled && userAuthorisation != null
            ? documentsSafeToPurge(caseData, caseId, documentsUserWantsDeletedList, userAuthorisation, notCheckable)
            : List.of();
        recordDocumentsToPurge((ObjectNode) caseDataJson, purgeable);
        return new DocumentRemovalCaseDataDTO()
            .setDocumentsMarkedForDelete(documentsUserWantsDeletedList.stream()
                .map(DocumentToKeepCollection::getValue)
                .toList())
            .setDocumentsNotCheckable(notCheckable)
            .setCaseData(buildAmendedCaseDataFromRootNode(caseDataJson, caseId));
    }

    private LocalDateTime getUploadTimestampFromDocumentNode(JsonNode documentNode) {
        LocalDateTime documentNodeUploadTimestamp;
        try {
            documentNodeUploadTimestamp =
                Objects.isNull(documentNode.get(DOCUMENT_UPLOAD_TIMESTAMP)) ? null :
                    LocalDateTime.parse(documentNode.get(DOCUMENT_UPLOAD_TIMESTAMP).asText());
        } catch (Exception e) {
            log.error(format(
                "Error getting upload timestamp for document url: %s.",
                documentNode.get(DOCUMENT_URL).asText()));
            documentNodeUploadTimestamp = null;
        }
        return documentNodeUploadTimestamp;
    }

    private YesOrNo getSystemGeneratedFlag(String field, String filename) {
        return CIVIL.equalsIgnoreCase(field) || filename.endsWith("Bundle.pdf") ? YesOrNo.YES : YesOrNo.NO;
    }

    private List<DocumentToKeepCollection> buildCaseDocumentList(Map<JsonNode, String> documentNodes) {

        List<DocumentToKeepCollection> documentsCollection = new ArrayList<>();

        for (Map.Entry<JsonNode, String> documentNode : documentNodes.entrySet()) {
            String docUrl = documentNode.getKey().get(DOCUMENT_URL).asText();
            String[] documentUrlAsArray = docUrl.split("/");

            CaseDocumentToKeep caseDocumentToKeep = new CaseDocumentToKeep();
            caseDocumentToKeep.setDocumentFilename(documentNode.getKey().get(DOCUMENT_FILENAME).asText().trim());
            caseDocumentToKeep.setDocumentUrl(documentNode.getKey().get(DOCUMENT_URL).asText());
            caseDocumentToKeep.setDocumentBinaryUrl(documentNode.getKey().get(DOCUMENT_BINARY_URL).asText());
            caseDocumentToKeep.setUploadTimestamp(getUploadTimestampFromDocumentNode(documentNode.getKey()));
            String docId = documentUrlAsArray[documentUrlAsArray.length - 1];

            documentsCollection.add(
                new DocumentToKeepCollection()
                    .setValue(new DocumentToKeep()
                        .setDocumentId(docId)
                        .setCaseDocumentToKeep(caseDocumentToKeep)
                        .setUploadedDate(getUploadTimestampFromDocumentNode(documentNode.getKey()))
                        .setSystemGenerated(getSystemGeneratedFlag(documentNode.getValue(), documentNode.getKey().get(DOCUMENT_FILENAME).asText().trim()))));
        }

        documentsCollection.sort(Comparator.comparing(
            DocumentToKeepCollection::getValue,
            Comparator.comparing(DocumentToKeep::getCaseDocumentToKeep,
                Comparator.comparing(CaseDocumentToKeep::getUploadTimestamp,
                    Comparator.nullsLast(
                        Comparator.reverseOrder())))));

        return documentsCollection.stream().distinct().toList();
    }

    private void retrieveDocumentNodes(JsonNode root, Map<JsonNode, String> documentNodes) {
        if (root.isObject()) {
            Iterator<String> fieldNames = root.fieldNames();
            while (fieldNames.hasNext()) {
                String fieldName = fieldNames.next();
                JsonNode fieldValue = root.get(fieldName);
                if (fieldValue.has(DOCUMENT_URL)) {
                    JsonNode createdByNode = root.get(DOCUMENT_UPLOADED_BY);
                    String createdBy = "null";
                    if (Objects.nonNull(createdByNode)) {
                        createdBy = createdByNode.asText();
                    }
                    documentNodes.put(fieldValue, createdBy);
                } else {
                    retrieveDocumentNodes(fieldValue, documentNodes);
                }
            }
        } else if (root.isArray()) {
            ArrayNode arrayNode = (ArrayNode) root;
            for (int i = 0; i < arrayNode.size(); i++) {
                JsonNode arrayElement = arrayNode.get(i);
                retrieveDocumentNodes(arrayElement, documentNodes);
            }
        }
    }

    private void removeDocumentFromJson(JsonNode root, String documentUrl) {
        List<String> fieldsToRemove = new ArrayList<>();
        if (root.isObject()) {
            Iterator<String> fieldNames = root.fieldNames();

            while (fieldNames.hasNext()) {
                String fieldName = fieldNames.next();
                JsonNode fieldValue = root.get(fieldName);

                if (shouldRemoveDocument(fieldValue, documentUrl)) {
                    log.info(String.format("Deleting doc with url %s", documentUrl));
                    fieldsToRemove.add(fieldName);
                } else {
                    removeDocumentFromJson(fieldValue, documentUrl);
                }
            }
        } else if (root.isArray()) {
            processArrayNode(root, documentUrl);
        }

        for (String fieldName : fieldsToRemove) {
            ((ObjectNode) root).remove(fieldName);
        }
    }

    private void processArrayNode(JsonNode root, String documentUrl) {
        ArrayNode arrayNode = (ArrayNode) root;
        // backwards, so removing an element never shifts an unchecked one into the current index
        for (int i = arrayNode.size() - 1; i >= 0; i--) {
            JsonNode arrayElement = arrayNode.get(i);
            if (arrayElement.has(VALUE_KEY) && referencesDocument(arrayElement.get(VALUE_KEY), documentUrl)) {
                log.info(String.format("Deleting doc with url %s", documentUrl));
                arrayNode.remove(i);
            } else {
                removeDocumentFromJson(arrayElement, documentUrl);
            }
        }
    }

    /**
     * Removes every reference to the given document URLs from case data: a field holding only a removed document
     * is dropped, and collection items referencing one are removed. Used by the general application
     * UPDATE_CASE_DATA about-to-submit callback, whose response replaces the application's data, so a dropped
     * or emptied field is cleared in CCD.
     */
    public Map<String, Object> removeDocumentUrls(Map<String, Object> caseData, Collection<String> documentUrls) {
        JsonNode json = objectMapper.valueToTree(caseData);
        documentUrls.forEach(documentUrl -> removeDocumentFromJson(json, documentUrl));
        return objectMapper.convertValue(json, new TypeReference<Map<String, Object>>() { });
    }

    /**
     * Appends the removed document URLs to the claim's {@code removedDocumentUrls}, so the general application
     * sync ({@code UpdateFromGACaseEventTaskHandler}) never copies them back from an application that still lists
     * them, for example between this event committing and the applications being cleaned in the submitted callback.
     */
    private void recordRemovedUrls(ObjectNode caseDataJson, List<DocumentToKeepCollection> removed) {
        if (caseDataJson == null || removed.isEmpty()) {
            return;
        }
        Set<String> recorded = new LinkedHashSet<>(removedDocumentUrls(caseDataJson));
        JsonNode existing = caseDataJson.get(REMOVED_DOCUMENT_URLS);
        ArrayNode list = existing instanceof ArrayNode array ? array : caseDataJson.putArray(REMOVED_DOCUMENT_URLS);
        removed.stream().map(document -> document.getValue().getCaseDocumentToKeep().getDocumentUrl())
            .filter(Objects::nonNull).filter(recorded::add)
            .forEach(url -> list.addObject().put("id", UUID.randomUUID().toString()).put(VALUE_KEY, url));
    }

    /**
     * The document URLs Remove document has taken off a claim, read from its {@code removedDocumentUrls}.
     */
    public static List<String> removedDocumentUrls(JsonNode caseDataJson) {
        JsonNode list = caseDataJson == null ? null : caseDataJson.get(REMOVED_DOCUMENT_URLS);
        if (list == null || !list.isArray()) {
            return List.of();
        }
        List<String> urls = new ArrayList<>();
        list.forEach(element -> {
            JsonNode value = element.get(VALUE_KEY);
            if (value != null && value.isTextual()) {
                urls.add(value.asText());
            }
        });
        return urls;
    }

    private static String describe(DocumentToKeep document) {
        String name = document.getCaseDocumentToKeep().getDocumentFilename();
        String url = document.getCaseDocumentToKeep().getDocumentUrl();
        String id = document.getDocumentId();
        if (id == null) {
            id = url == null ? "unknown" : url.substring(url.lastIndexOf('/') + 1);
        }
        return format("%s (%s)", name, id);
    }

    private boolean referencesDocument(JsonNode valueObject, String documentUrl) {
        Iterator<String> fieldNames = valueObject.fieldNames();
        while (fieldNames.hasNext()) {
            JsonNode fieldValue = valueObject.get(fieldNames.next());
            if (fieldValue.asText().equals(documentUrl) || shouldRemoveDocument(fieldValue, documentUrl)) {
                return true;
            }
        }
        return false;
    }

    private boolean shouldRemoveDocument(JsonNode fieldValue, String documentToRemoveUrl) {
        return fieldValue.has(DOCUMENT_URL)
            && fieldValue.get(DOCUMENT_URL).asText().equals(documentToRemoveUrl);
    }

    /**
     * Runs from the submitted callback, once the Remove document event has committed. Documents are removed for
     * confidentiality breaches, so each removed document is:
     * <ol>
     *   <li>removed from every general application linked to the claim that lists it, whatever the document store
     *   flag and whichever case CDAM names as owner (CDAM records the last case a document was attached to, and
     *   evidence saved on the claim when an application is made is copied into the application). Each linked
     *   application is read once and updated at most once, for all removed documents together;</li>
     *   <li>then, if document store removal is enabled, permanently deleted if the about-to-submit callback listed
     *   it in {@code documentsToPurge} (CDAM named this claim or one of its applications as its owner).</li>
     * </ol>
     *
     * @return the file names of documents that could not be fully removed, for the confirmation page
     */
    public List<String> purgeRemovedDocuments(CaseData caseDataBefore, CaseData caseData, Long caseId,
                                              String userAuthorisation) {
        if (caseDataBefore == null) {
            return List.of();
        }
        Set<String> remainingUrls = getCaseDocumentsList(caseData).stream()
            .map(document -> document.getValue().getCaseDocumentToKeep().getDocumentUrl())
            .collect(Collectors.toSet());
        // Only documents the caseworker chose to remove, as recorded in removedDocumentUrls. Removing a document
        // drops the whole collection item that references it, so another document in that item (for example a
        // translation) also disappears from the claim, but it was not chosen and must not be purged.
        Set<String> recordedAsRemoved = Optional.ofNullable(caseData.getRemovedDocumentUrls()).orElse(List.of())
            .stream().map(Element::getValue).filter(Objects::nonNull).collect(Collectors.toSet());
        List<DocumentToKeep> removed = getCaseDocumentsList(caseDataBefore).stream()
            .map(DocumentToKeepCollection::getValue)
            .filter(document -> !remainingUrls.contains(document.getCaseDocumentToKeep().getDocumentUrl()))
            .filter(document -> recordedAsRemoved.contains(document.getCaseDocumentToKeep().getDocumentUrl()))
            .toList();
        if (removed.isEmpty()) {
            return List.of();
        }

        Set<String> notFullyRemoved = new LinkedHashSet<>(); // "name (document id)", unique per document
        Set<String> linkedApplicationIds = linkedGeneralApplicationIds(caseData);
        for (String generalApplicationId : linkedApplicationIds) {
            notFullyRemoved.addAll(removeFromGeneralApplication(generalApplicationId, removed, caseId));
        }
        // the file is deleted even if an application could not be updated: a deleted file is skipped when the
        // application next copies its documents to the claim, whereas a surviving one would be copied back.
        // Only documents the about-to-submit callback cleared for deletion (documentsToPurge) are deleted.
        if (docStoreRemovalEnabled) {
            Set<String> purgeable = Optional.ofNullable(caseData.getDocumentsToPurge()).orElse(List.of()).stream()
                .map(Element::getValue).filter(Objects::nonNull).collect(Collectors.toSet());
            for (DocumentToKeep document : removed) {
                if (!purgeable.contains(document.getCaseDocumentToKeep().getDocumentUrl())) {
                    continue;
                }
                try {
                    deleteDocument(document, userAuthorisation);
                } catch (RuntimeException e) {
                    log.error("Document {} was removed from case {} but could not be deleted from the document store",
                        document.getCaseDocumentToKeep().getDocumentUrl(), caseId, e);
                    notFullyRemoved.add(describe(document));
                }
            }
        }
        return List.copyOf(notFullyRemoved);
    }

    /**
     * The removed documents CDAM says belong to this claim or to one of its general applications, read while both
     * still list them. A document attached to any other case is still in use there and is kept. A document whose
     * owner cannot be read is kept and returned in {@code notCheckable}, so the caseworker is warned.
     */
    private List<String> documentsSafeToPurge(CaseData caseData, Long caseId, List<DocumentToKeepCollection> removed,
                                              String userAuthorisation, List<DocumentToKeep> notCheckable) {
        Set<String> ownCaseIds = new LinkedHashSet<>(linkedGeneralApplicationIds(caseData));
        ownCaseIds.add(String.valueOf(caseId));
        List<String> purgeable = new ArrayList<>();
        for (DocumentToKeepCollection element : removed) {
            DocumentToKeep document = element.getValue();
            String documentUrl = document.getCaseDocumentToKeep().getDocumentUrl();
            String ownerCaseId;
            try {
                Document stored = documentManagementService.getDocumentMetaData(userAuthorisation, documentUrl);
                ownerCaseId = stored == null || stored.metadata == null ? null : stored.metadata.get(METADATA_CASE_ID);
            } catch (DocumentNotFoundException _) {
                log.info("Document {} being removed from case {} is not in the document store, or not listed by its "
                    + "owning case: nothing to delete", documentUrl, caseId);
                continue;
            } catch (RuntimeException e) {
                log.warn("Will not delete document {} being removed from case {}: could not read its owner from the "
                    + "document store", documentUrl, caseId, e);
                notCheckable.add(document);
                continue;
            }
            if (ownerCaseId == null) {
                log.warn("Will not delete document {} being removed from case {}: the document store names no owning "
                    + "case", documentUrl, caseId);
                notCheckable.add(document);
            } else if (ownCaseIds.contains(ownerCaseId)) {
                purgeable.add(documentUrl);
            } else {
                log.info("Keeping document {} in the document store: it belongs to case {}, which is not case {} or "
                    + "one of its general applications", documentUrl, ownerCaseId, caseId);
            }
        }
        return purgeable;
    }

    /**
     * Replaces {@code documentsToPurge} with this event's list, so an earlier event's list is never reused.
     */
    private void recordDocumentsToPurge(ObjectNode caseDataJson, List<String> purgeable) {
        if (caseDataJson == null) {
            return;
        }
        caseDataJson.remove(DOCUMENTS_TO_PURGE);
        if (purgeable.isEmpty()) {
            return;
        }
        ArrayNode list = caseDataJson.putArray(DOCUMENTS_TO_PURGE);
        purgeable.forEach(url -> list.addObject().put("id", UUID.randomUUID().toString()).put(VALUE_KEY, url));
    }

    private Set<String> linkedGeneralApplicationIds(CaseData caseData) {
        Set<String> ids = new LinkedHashSet<>();
        Stream.of(caseData.getGaDetailsMasterCollection(), caseData.getClaimantGaAppDetails(),
                  caseData.getGaDetailsTranslationCollection())
            .filter(Objects::nonNull).flatMap(List::stream)
            .map(element -> element.getValue() == null ? null : element.getValue().getCaseLink())
            .filter(Objects::nonNull).map(CaseLink::getCaseReference).filter(Objects::nonNull)
            .forEach(ids::add);
        Stream.of(caseData.getRespondentSolGaAppDetails(), caseData.getRespondentSolTwoGaAppDetails())
            .filter(Objects::nonNull).flatMap(List::stream)
            .map(element -> element.getValue() == null ? null : element.getValue().getCaseLink())
            .filter(Objects::nonNull).map(CaseLink::getCaseReference).filter(Objects::nonNull)
            .forEach(ids::add);
        return ids;
    }

    /**
     * Reads the application once; only if it lists any of the removed documents is an UPDATE_CASE_DATA event
     * submitted, naming all of them in {@code gaDocumentsToRemove}. The event's about-to-submit callback
     * ({@code UpdateGACaseStateCallbackHandler}) removes them: CCD replaces the application's data with that
     * response, whereas emptied or null fields in a submitted event are dropped by the NON_EMPTY object mapper
     * and removing collection items there needs a delete permission the system user does not have.
     *
     * @return the file names of removed documents this application lists but could not be cleared from
     */
    private List<String> removeFromGeneralApplication(String generalApplicationId, List<DocumentToKeep> removed,
                                                      Long parentCaseId) {
        List<DocumentToKeep> listed = null;
        try {
            String gaJson = objectMapper.writeValueAsString(
                coreCaseDataService.getCase(Long.valueOf(generalApplicationId)).getData());
            listed = removed.stream()
                .filter(document -> gaJson.contains(document.getCaseDocumentToKeep().getDocumentUrl()))
                .toList();
            if (listed.isEmpty()) {
                return List.of();
            }
            List<Map<String, Object>> documentsToRemove = listed.stream()
                .map(document -> Map.<String, Object>of(VALUE_KEY, document.getCaseDocumentToKeep().getDocumentUrl()))
                .toList();
            StartEventResponse startEventResponse =
                coreCaseDataService.startGeneralApplicationUpdate(generalApplicationId, UPDATE_CASE_DATA);
            coreCaseDataService.submitGeneralApplicationUpdate(generalApplicationId, CaseDataContent.builder()
                .eventToken(startEventResponse.getToken())
                .event(Event.builder()
                           .id(startEventResponse.getEventId())
                           .summary("Document removed")
                           .description(format("Removed with Remove document on parent case %s", parentCaseId))
                           .build())
                .data(Map.of(GA_DOCUMENTS_TO_REMOVE, documentsToRemove))
                .build());
            log.info("Removed {} document(s) from general application {} (removed from parent case {})",
                listed.size(), generalApplicationId, parentCaseId);
            return List.of();
        } catch (JsonProcessingException | RuntimeException e) {
            log.error("Could not remove documents from general application {} (parent case {})",
                generalApplicationId, parentCaseId, e);
            if (listed == null) {
                // the application could not be read, so which removed documents it lists is unknown
                return List.of(format("general application %s (could not be checked)", generalApplicationId));
            }
            return listed.stream().map(DocumentRemovalService::describe).toList();
        }
    }

    private void deleteDocument(DocumentToKeep documentToKeep, String authorisationToken) {
        String documentUrl = documentToKeep.getCaseDocumentToKeep().getDocumentUrl();
        try {
            log.info(String.format("Deleting doc from DocStore with url %s",
                documentUrl));
            documentManagementService.deleteDocument(authorisationToken, documentUrl);
        } catch (Exception e) {
            if (e.getCause() instanceof FeignException.NotFound) {
                log.warn("Document not found in CDAM for url {} - may have already been deleted. "
                    + "Continuing with case data removal.", documentUrl);
            } else {
                log.error(format(
                    "Failed to delete document url %s",
                    documentUrl), e);
                throw new DocumentDeleteException(e.getMessage(), e);
            }
        }
    }

    private CaseData buildAmendedCaseDataFromRootNode(JsonNode root, Long caseId) {
        CaseData amendedCaseData;
        try {
            log.info(format("Building amendedCaseData for case id %s after deleting document", caseId));
            amendedCaseData = objectMapper.treeToValue(root, CaseData.class);
        } catch (Exception e) {
            log.error(format("Error building amendedCaseData for case id %s after deleting document", caseId), e);
            throw new DocumentDeleteException(e.getMessage(), e);
        }
        return amendedCaseData;
    }
}
