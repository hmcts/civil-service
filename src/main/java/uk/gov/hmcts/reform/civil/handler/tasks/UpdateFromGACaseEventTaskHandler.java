package uk.gov.hmcts.reform.civil.handler.tasks;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.camunda.bpm.client.task.ExternalTask;
import org.springframework.stereotype.Component;
import org.springframework.util.ReflectionUtils;
import org.springframework.util.StringUtils;
import uk.gov.hmcts.reform.ccd.client.model.StartEventResponse;
import uk.gov.hmcts.reform.civil.config.SystemUpdateUserConfiguration;
import uk.gov.hmcts.reform.civil.documentmanagement.DocumentManagementService;
import uk.gov.hmcts.reform.civil.documentmanagement.DocumentNotFoundException;
import uk.gov.hmcts.reform.civil.documentmanagement.model.CaseDocument;
import uk.gov.hmcts.reform.civil.documentmanagement.model.Document;
import uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.exceptions.InvalidCaseDataException;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.ExternalTaskData;
import uk.gov.hmcts.reform.civil.model.common.Element;
import uk.gov.hmcts.reform.civil.model.genapplication.GADetailsRespondentSol;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.reform.civil.service.documentremoval.DocumentRemovalService;
import uk.gov.hmcts.reform.civil.service.data.ExternalTaskInput;
import uk.gov.hmcts.reform.civil.utils.CaseDataContentConverter;

import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.InvocationTargetException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.google.common.collect.Lists.newArrayList;
import static java.lang.Long.parseLong;
import static java.util.Objects.isNull;
import static java.util.Optional.ofNullable;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.service.ExternalTaskCompletionService;

@Component
@Slf4j
public class UpdateFromGACaseEventTaskHandler extends BaseExternalTaskHandler {

    private static final String GA_DOC_SUFFIX = "Document";
    private static final String GA_ADDL_DOC_SUFFIX = "Doc";
    private static final String CIVIL_DOC_STAFF_SUFFIX = "DocStaff";
    private static final String CIVIL_DOC_CLAIMANT_SUFFIX = "DocClaimant";
    private static final String CIVIL_DOC_RESPONDENT_SOL_SUFFIX = "DocRespondentSol";
    private static final String CIVIL_DOC_RESPONDENT_SOL_TWO_SUFFIX = "DocRespondentSolTwo";
    private static final List<String> GA_RESPONDENT_VIEW_DOC_TYPES = List.of("generalOrder", "dismissalOrder", "directionOrder",
                                                                          "hearingNotice", "hearingOrder", "requestForInfo");
    private static final String GA_DRAFT_DOCUMENT = "gaDraftDocument";
    private static final String GA_DRAFT = "gaDraft";
    private static final List<String> DRAFT_DOCUMENT_PREFIXES = List.of("Draft_application_", "Translated_draft_application_");
    private final CoreCaseDataService coreCaseDataService;
    private final CaseDetailsConverter caseDetailsConverter;
    private final ObjectMapper mapper;
    private final DocumentManagementService documentManagementService;
    private final UserService userService;
    private final SystemUpdateUserConfiguration userConfig;
    private final DocumentRemovalService documentRemovalService;

    public UpdateFromGACaseEventTaskHandler(
        ExternalTaskCompletionService externalTaskCompletionService,
        EventProperties eventProperties,
        CoreCaseDataService coreCaseDataService,
        CaseDetailsConverter caseDetailsConverter,
        ObjectMapper mapper,
        DocumentManagementService documentManagementService,
        UserService userService,
        SystemUpdateUserConfiguration userConfig,
        DocumentRemovalService documentRemovalService
    ) {
        super(externalTaskCompletionService, eventProperties);
        this.coreCaseDataService = coreCaseDataService;
        this.caseDetailsConverter = caseDetailsConverter;
        this.mapper = mapper;
        this.documentManagementService = documentManagementService;
        this.userService = userService;
        this.userConfig = userConfig;
        this.documentRemovalService = documentRemovalService;
    }

    @Override
    public ExternalTaskData handleTask(ExternalTask externalTask) {
        ExternalTaskInput variables = toExternalTaskInput(externalTask, mapper);

        String generalAppCaseId =
            ofNullable(variables.getCaseId())
                .orElseThrow(() -> new InvalidCaseDataException("The caseId was not provided"));
        String civilCaseId =
            ofNullable(variables.getGeneralAppParentCaseLink())
                .orElseThrow(() -> new InvalidCaseDataException(
                    "General application parent case link not found"));

        var generalAppCaseData = caseDetailsConverter.toGACaseData(coreCaseDataService
            .getCase(toGeneralAppCaseReference(generalAppCaseId)));

        StartEventResponse startEventResponse = coreCaseDataService.startUpdate(
            civilCaseId,
            variables.getCaseEvent()
        );
        var caseData = caseDetailsConverter.toCaseData(startEventResponse.getCaseDetails());

        coreCaseDataService.submitUpdate(
            civilCaseId,
            CaseDataContentConverter.caseDataContentFromStartEventResponse(
                startEventResponse,
                getUpdatedCaseData(caseData, generalAppCaseData)
            )
        );
        return new ExternalTaskData().setCaseData(caseData).setGeneralApplicationData(generalAppCaseData);
    }

    private static long toGeneralAppCaseReference(String generalAppCaseId) {
        try {
            return parseLong(generalAppCaseId);
        } catch (NumberFormatException ne) {
            throw new InvalidCaseDataException(
                "Conversion to long datatype failed for general application for a case ", ne
            );
        }
    }

    private Map<String, Object> getUpdatedCaseData(CaseData civilCaseData, CaseData generalAppCaseData) {
        Map<String, Object> output = civilCaseData.toMap(mapper);
        generalAppCaseData = withoutRemovedDocuments(generalAppCaseData, civilCaseData);
        try {
            updateDocCollectionField(output, civilCaseData, generalAppCaseData, "generalOrder");
            updateDocCollectionField(output, civilCaseData, generalAppCaseData, "dismissalOrder");
            updateDocCollectionField(output, civilCaseData, generalAppCaseData, "directionOrder");
            updateDocCollectionField(output, civilCaseData, generalAppCaseData, "hearingNotice");
            updateDocCollectionField(output, civilCaseData, generalAppCaseData, "generalAppEvidence");
            updateDocCollectionField(output, civilCaseData, generalAppCaseData, "hearingOrder");
            updateDocCollectionField(output, civilCaseData, generalAppCaseData, "requestForInformation");
            updateDocCollectionField(output, civilCaseData, generalAppCaseData, "writtenRepSequential");
            updateDocCollectionField(output, civilCaseData, generalAppCaseData, "writtenRepConcurrent");
            updateDocCollectionField(output, civilCaseData, generalAppCaseData, "consentOrder");
            updateDocCollectionField(output, civilCaseData, generalAppCaseData, GA_DRAFT);
            updateDocCollectionField(output, civilCaseData, generalAppCaseData, "gaResp");
            updateDocCollection(output, generalAppCaseData, "gaRespondDoc", civilCaseData, "gaRespondDoc");
            generalAppCaseData = mergeBundle(generalAppCaseData);
            updateDocCollectionField(output, civilCaseData, generalAppCaseData, "gaAddl");
            if (civilCaseData.isClaimantBilingual() || civilCaseData.isRespondentResponseBilingual()) {
                if (generalAppCaseData.getParentClaimantIsApplicant() == YES) {
                    updateDocCollection(output, generalAppCaseData, "preTranslationGaDocsApplicant", civilCaseData, "gaAddlDocClaimant");
                } else {
                    updateDocCollection(output, generalAppCaseData, "preTranslationGaDocsRespondent", civilCaseData, "gaAddlDocRespondentSol");
                }
            }
        } catch (Exception e) {
            log.info("civilCaseData case Id {} and generalAppCaseData case Id {} ", civilCaseData.getCcdCaseReference(), generalAppCaseData.getCcdCaseReference());
            log.error(e.getMessage());
        }
        return output;
    }

    /**
     * Never copies back a document that Remove document took off the claim. The application may still list it,
     * for example when this sync runs before the submitted callback has cleaned the application, or if cleaning
     * it failed; the claim's {@code removedDocumentUrls} is the record of what was removed. Only the application's
     * documents are filtered, before they are merged: the claim's own data is left as it is.
     *
     * <p>The application's draft list ({@code gaDraftDocument}) is left whole, because which drafts are superseded
     * is worked out from it: filtering out a removed newest draft would make the previous draft current again and
     * copy it back. A removed draft is instead skipped when deciding what to add.</p>
     */
    protected CaseData withoutRemovedDocuments(CaseData generalAppCaseData, CaseData civilCaseData) {
        List<String> removedUrls = Optional.ofNullable(civilCaseData.getRemovedDocumentUrls()).orElse(List.of())
            .stream().map(Element::getValue).filter(Objects::nonNull).toList();
        if (removedUrls.isEmpty()) {
            return generalAppCaseData;
        }
        log.info("Not copying document(s) removed with Remove document from general application {} back to case {}",
            generalAppCaseData.getCcdCaseReference(), civilCaseData.getCcdCaseReference());
        Map<String, Object> gaData = generalAppCaseData.toMap(mapper);
        Object drafts = gaData.remove(GA_DRAFT_DOCUMENT);
        Map<String, Object> filtered = documentRemovalService.removeDocumentUrls(gaData, removedUrls);
        if (drafts != null) {
            filtered.put(GA_DRAFT_DOCUMENT, drafts);
        }
        CaseData result = mapper.convertValue(filtered, CaseData.class);
        // not serialised (WRITE_ONLY / JsonIgnore), so lost in the round trip; the merge needs the reference
        result.setCcdCaseReference(generalAppCaseData.getCcdCaseReference());
        result.setCcdState(generalAppCaseData.getCcdState());
        result.setCcdCaseType(generalAppCaseData.getCcdCaseType());
        return result;
    }

    protected CaseData mergeBundle(CaseData generalAppCaseData) {
        if (Objects.nonNull(generalAppCaseData.getGaAddlDocBundle())) {
            List<Element<CaseDocument>> newGaAddlDoc = generalAppCaseData.getGaAddlDoc();
            if (Objects.isNull(newGaAddlDoc)) {
                newGaAddlDoc = new ArrayList<>();
            }
            newGaAddlDoc.addAll(generalAppCaseData.getGaAddlDocBundle());
            return generalAppCaseData.setGaAddlDoc(newGaAddlDoc);
        }
        return generalAppCaseData;
    }

    protected <T> int checkIfDocumentExists(List<Element<T>> civilCaseDocumentList,
                                            List<Element<T>> gaCaseDocumentlist) {
        return countExistingDocuments(
            civilCaseDocumentList,
            gaCaseDocumentlist,
            getDocumentUrlExtractor(gaCaseDocumentlist)
        );
    }

    protected void updateDocCollectionField(Map<String, Object> output, CaseData civilCaseData, CaseData generalAppCaseData, String docFieldName)
        throws ReflectiveOperationException {
        String civilDocPrefix = getCivilDocPrefix(docFieldName);
        String fromGaList = getFromGaList(docFieldName, civilDocPrefix);

        updateDocCollection(output, generalAppCaseData, fromGaList, civilCaseData, civilDocPrefix + CIVIL_DOC_STAFF_SUFFIX);
        updateClaimantCollection(output, civilCaseData, generalAppCaseData, civilDocPrefix, fromGaList);
        updateRespondentCollection(output, civilCaseData, generalAppCaseData, civilDocPrefix, fromGaList, "1", CIVIL_DOC_RESPONDENT_SOL_SUFFIX);
        updateRespondentCollection(output, civilCaseData, generalAppCaseData, civilDocPrefix, fromGaList, "2", CIVIL_DOC_RESPONDENT_SOL_TWO_SUFFIX);
    }

    private String getCivilDocPrefix(String docFieldName) {
        return switch (docFieldName) {
            case "generalAppEvidence" -> "gaEvidence";
            case "requestForInformation" -> "requestForInfo";
            case "writtenRepSequential" -> "writtenRepSeq";
            case "writtenRepConcurrent" -> "writtenRepCon";
            default -> docFieldName;
        };
    }

    private String getFromGaList(String docFieldName, String civilDocPrefix) {
        return civilDocPrefix.equals("gaAddl") ? docFieldName + GA_ADDL_DOC_SUFFIX : docFieldName + GA_DOC_SUFFIX;
    }

    private void updateClaimantCollection(
        Map<String, Object> output,
        CaseData civilCaseData,
        CaseData generalAppCaseData,
        String civilDocPrefix,
        String fromGaList
    ) throws ReflectiveOperationException {
        if (canViewClaimant(civilCaseData, generalAppCaseData, civilDocPrefix)) {
            updateDocCollection(output, generalAppCaseData, fromGaList, civilCaseData, civilDocPrefix + CIVIL_DOC_CLAIMANT_SUFFIX);
        }
    }

    private void updateRespondentCollection(
        Map<String, Object> output,
        CaseData civilCaseData,
        CaseData generalAppCaseData,
        String civilDocPrefix,
        String fromGaList,
        String respondent,
        String civilSuffix
    ) throws ReflectiveOperationException {
        if (canViewResp(civilCaseData, generalAppCaseData, civilDocPrefix, respondent)) {
            updateDocCollection(output, generalAppCaseData, fromGaList, civilCaseData, civilDocPrefix + civilSuffix);
        }
    }

    /**
     * Update GA document collection at civil case.
     *
     * @param output             output map for update civil case.
     * @param civilCaseData      civil case data.
     * @param generalAppCaseData GA case data.
     * @param fromGaList         base ga field name.
     *                           when get from GA data,
     *                           add 'get' to the name then call getter to access related GA document field.
     * @param toCivilList        base civil field name.
     *                           when get from Civil data,
     *                           add 'get' to the name then call getter to access related Civil document field.
     *                           when update output, use name as key to hold to-be-update collection
     */
    @SuppressWarnings("java:S3776")
    protected void updateDocCollection(Map<String, Object> output, CaseData generalAppCaseData, String fromGaList,
                                       CaseData civilCaseData, String toCivilList) throws ReflectiveOperationException {
        Method gaGetter = getCaseDataGetter(fromGaList);
        Method civilGetter = getCaseDataGetter(toCivilList);
        Method referenceGetter = getReferenceGetter(gaGetter, civilGetter);

        if (referenceGetter == null) {
            output.put(toCivilList, null);
            return;
        }

        if (isCaseDocumentCollection(referenceGetter)) {
            updateCaseDocumentCollection(output, generalAppCaseData, fromGaList, civilCaseData, toCivilList, gaGetter, civilGetter);
        } else {
            updateDocumentCollection(output, generalAppCaseData, fromGaList, civilCaseData, toCivilList, gaGetter, civilGetter);
        }
    }

    /**
     * Syncs a GA's draft application documents into a main case collection.
     *
     * <p>Only drafts this GA has superseded (older drafts in its own list with the same name prefix) are removed
     * from the main case. Every other main case document, including the GA's current draft and drafts belonging
     * to other GAs, is kept, because the document store checks access against the main case and a draft missing
     * from it can no longer be opened from either case. Current GA drafts not yet on the main case are added.</p>
     */
    protected <T> List<Element<T>> checkDraftDocumentsInMainCase(List<Element<T>> civilDocs, List<Element<T>> gaDocs) {
        return checkDraftDocumentsInMainCase(civilDocs, gaDocs, null, Set.of());
    }

    /**
     * As above. {@code gaDocs} is the application's whole draft list, including any draft removed from the claim,
     * so a removed newest draft still supersedes the older ones; the removed draft itself is not added back.
     */
    protected <T> List<Element<T>> checkDraftDocumentsInMainCase(List<Element<T>> civilDocs, List<Element<T>> gaDocs,
                                                                 Long gaCaseReference, Set<String> removedUrls) {
        Set<UUID> supersededIds = findSupersededDraftIds(gaDocs);
        civilDocs.removeIf(civilDoc -> supersededIds.contains(civilDoc.getId()));

        Set<UUID> civilIds = civilDocs.stream().map(Element::getId).collect(Collectors.toSet());
        for (Element<T> gaDoc : gaDocs) {
            if (!supersededIds.contains(gaDoc.getId()) && !civilIds.contains(gaDoc.getId())
                && !isRemovedFromClaim(gaDoc.getValue(), removedUrls)
                && !isMissingFromDocumentStore(gaDoc.getValue(), gaCaseReference)) {
                civilDocs.add(gaDoc);
            }
        }

        return civilDocs;
    }

    private <T> Set<UUID> findSupersededDraftIds(List<Element<T>> gaDocs) {
        Set<UUID> supersededIds = new HashSet<>();
        for (String prefix : DRAFT_DOCUMENT_PREFIXES) {
            List<Element<T>> draftsNewestFirst = gaDocs.stream()
                .filter(gaDoc -> gaDoc.getValue() instanceof CaseDocument caseDocument
                    && caseDocument.getDocumentName() != null
                    && caseDocument.getDocumentName().startsWith(prefix))
                .sorted(Comparator.comparing(
                    (Element<T> gaDoc) -> ((CaseDocument) gaDoc.getValue()).getCreatedDatetime(),
                    Comparator.nullsFirst(Comparator.<LocalDateTime>naturalOrder())
                ).reversed())
                .toList();
            draftsNewestFirst.stream().skip(1).map(Element::getId).forEach(supersededIds::add);
        }
        return supersededIds;
    }

    private Method getCaseDataGetter(String fieldName) {
        return ReflectionUtils.findMethod(CaseData.class, "get" + StringUtils.capitalize(fieldName));
    }

    private Method getReferenceGetter(Method gaGetter, Method civilGetter) {
        return gaGetter != null ? gaGetter : civilGetter;
    }

    private boolean isCaseDocumentCollection(Method getter) {
        Type returnType = getter.getGenericReturnType();
        if (returnType instanceof ParameterizedType listType) {
            Type elementType = listType.getActualTypeArguments()[0];
            if (elementType instanceof ParameterizedType parameterizedElementType) {
                return CaseDocument.class.equals(parameterizedElementType.getActualTypeArguments()[0]);
            }
        }
        return false;
    }

    private void updateCaseDocumentCollection(
        Map<String, Object> output,
        CaseData generalAppCaseData,
        String fromGaList,
        CaseData civilCaseData,
        String toCivilList,
        Method gaGetter,
        Method civilGetter
    ) throws ReflectiveOperationException {
        List<Element<CaseDocument>> gaDocs = getCaseDocumentCollection(gaGetter, generalAppCaseData);
        List<Element<CaseDocument>> civilDocs = getCaseDocumentCollectionOrEmpty(civilGetter, civilCaseData);

        if (gaDocs != null && !fromGaList.equals(GA_DRAFT_DOCUMENT)) {
            addMissingCaseDocuments(generalAppCaseData, toCivilList, civilDocs, gaDocs);
        } else if (gaDocs != null && isDraftDocumentUpdate(civilCaseData, fromGaList)) {
            checkDraftDocumentsInMainCase(civilDocs, gaDocs, generalAppCaseData.getCcdCaseReference(),
                removedDocumentUrls(civilCaseData));
        } else if (gaDocs != null && gaDocs.size() == 1 && checkIfDocumentExists(civilDocs, gaDocs) < 1
            && !isRemovedFromClaim(gaDocs.getFirst().getValue(), removedDocumentUrls(civilCaseData))
            && !isMissingFromDocumentStore(gaDocs.getFirst().getValue(), generalAppCaseData.getCcdCaseReference())) {
            civilDocs.addAll(gaDocs);
        }

        output.put(toCivilList, civilDocs.isEmpty() ? null : civilDocs);
    }

    private void updateDocumentCollection(
        Map<String, Object> output,
        CaseData generalAppCaseData,
        String fromGaList,
        CaseData civilCaseData,
        String toCivilList,
        Method gaGetter,
        Method civilGetter
    ) throws ReflectiveOperationException {
        List<Element<Document>> gaDocs = getDocumentCollection(gaGetter, generalAppCaseData);
        List<Element<Document>> civilDocs = getDocumentCollectionOrEmpty(civilGetter, civilCaseData);

        if (gaDocs != null && !fromGaList.equals(GA_DRAFT_DOCUMENT)) {
            addMissingDocumentsById(civilDocs, gaDocs, generalAppCaseData.getCcdCaseReference());
        } else if (gaDocs != null && isDraftDocumentUpdate(civilCaseData, fromGaList)) {
            checkDraftDocumentsInMainCase(civilDocs, gaDocs, generalAppCaseData.getCcdCaseReference(),
                removedDocumentUrls(civilCaseData));
        } else if (gaDocs != null && gaDocs.size() == 1 && checkIfDocumentExists(civilDocs, gaDocs) < 1
            && !isRemovedFromClaim(gaDocs.getFirst().getValue(), removedDocumentUrls(civilCaseData))
            && !isMissingFromDocumentStore(gaDocs.getFirst().getValue(), generalAppCaseData.getCcdCaseReference())) {
            civilDocs.addAll(gaDocs);
        }

        output.put(toCivilList, civilDocs.isEmpty() ? null : civilDocs);
    }

    private boolean isDraftDocumentUpdate(CaseData civilCaseData, String fromGaList) {
        return (civilCaseData.isRespondent1LiP() || civilCaseData.isRespondent2LiP() || civilCaseData.isApplicantNotRepresented())
            && fromGaList.equals(GA_DRAFT_DOCUMENT);
    }

    private void addMissingCaseDocuments(
        CaseData generalAppCaseData,
        String toCivilList,
        List<Element<CaseDocument>> civilDocs,
        List<Element<CaseDocument>> gaDocs
    ) {
        List<UUID> ids = civilDocs.stream().map(Element::getId).toList();
        String gaRespondentMainClaimUser = generalAppCaseData.getParentClaimantIsApplicant() == YES ? "Respondent" : "Claimant";
        for (Element<CaseDocument> gaDoc : gaDocs) {
            CaseDocument caseDocument = gaDoc.getValue();
            if (!ids.contains(gaDoc.getId())
                && (!toCivilList.contains(gaRespondentMainClaimUser)
                || caseDocument == null
                || caseDocument.getDocumentType() != DocumentType.SEND_APP_TO_OTHER_PARTY)
                && !isMissingFromDocumentStore(caseDocument, generalAppCaseData.getCcdCaseReference())) {
                civilDocs.add(gaDoc);
            }
        }
    }

    private <T> void addMissingDocumentsById(List<Element<T>> civilDocs, List<Element<T>> gaDocs, Long gaCaseReference) {
        List<UUID> ids = civilDocs.stream().map(Element::getId).toList();
        for (Element<T> gaDoc : gaDocs) {
            if (!ids.contains(gaDoc.getId()) && !isMissingFromDocumentStore(gaDoc.getValue(), gaCaseReference)) {
                civilDocs.add(gaDoc);
            }
        }
    }

    /**
     * A general application can still list a document that has since been deleted from the document store (for
     * example removed from the parent claim with Remove document). Adding it to the parent claim makes CCD ask CDAM
     * to attach a document that does not exist, which fails the whole event. Only a definite not-found skips the
     * document; if the check itself fails, the document is added as before so a real outage still fails the step.
     */
    private boolean isMissingFromDocumentStore(Object document, Long gaCaseReference) {
        String documentUrl = documentUrlOf(document);
        if (documentUrl == null) {
            return false;
        }
        try {
            documentManagementService.getDocumentMetaData(systemUpdateUserToken(), documentUrl);
            return false;
        } catch (DocumentNotFoundException _) {
            log.warn("Not adding document {} from general application {} to the parent case: it no longer exists "
                + "in the document store", documentUrl, gaCaseReference);
            return true;
        } catch (RuntimeException e) {
            log.warn("Could not check document {} from general application {} in the document store; adding it to the "
                + "parent case as before", documentUrl, gaCaseReference, e);
            return false;
        }
    }

    private static Set<String> removedDocumentUrls(CaseData civilCaseData) {
        return Optional.ofNullable(civilCaseData.getRemovedDocumentUrls()).orElse(List.of()).stream()
            .map(Element::getValue).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private boolean isRemovedFromClaim(Object document, Set<String> removedUrls) {
        String documentUrl = documentUrlOf(document);
        return documentUrl != null && removedUrls.contains(documentUrl);
    }

    private String documentUrlOf(Object document) {
        if (document instanceof CaseDocument caseDocument) {
            return caseDocument.getDocumentLink() == null ? null : caseDocument.getDocumentLink().getDocumentUrl();
        }
        if (document instanceof Document doc) {
            return doc.getDocumentUrl();
        }
        return null;
    }

    private String systemUpdateUserToken() {
        return userService.getAccessToken(userConfig.getUserName(), userConfig.getPassword());
    }

    @SuppressWarnings("unchecked")
    private List<Element<CaseDocument>> getCaseDocumentCollection(Method getter, CaseData caseData)
        throws IllegalAccessException, InvocationTargetException {
        return (List<Element<CaseDocument>>) (getter != null ? getter.invoke(caseData) : null);
    }

    private List<Element<CaseDocument>> getCaseDocumentCollectionOrEmpty(Method getter, CaseData caseData)
        throws IllegalAccessException, InvocationTargetException {
        return ofNullable(getCaseDocumentCollection(getter, caseData)).orElse(newArrayList());
    }

    @SuppressWarnings("unchecked")
    private List<Element<Document>> getDocumentCollection(Method getter, CaseData caseData)
        throws IllegalAccessException, InvocationTargetException {
        return (List<Element<Document>>) (getter != null ? getter.invoke(caseData) : null);
    }

    private List<Element<Document>> getDocumentCollectionOrEmpty(Method getter, CaseData caseData)
        throws IllegalAccessException, InvocationTargetException {
        return ofNullable(getDocumentCollection(getter, caseData)).orElse(newArrayList());
    }

    private <T> int countExistingDocuments(
        List<Element<T>> civilCaseDocumentList,
        List<Element<T>> gaCaseDocumentList,
        Function<T, String> documentUrlExtractor
    ) {
        return (int) civilCaseDocumentList.stream()
            .filter(civilDocument -> gaCaseDocumentList.parallelStream()
                .anyMatch(gaDocument -> documentUrlExtractor.apply(gaDocument.getValue())
                    .equals(documentUrlExtractor.apply(civilDocument.getValue()))))
            .count();
    }

    private <T> Function<T, String> getDocumentUrlExtractor(List<Element<T>> gaCaseDocumentList) {
        if (gaCaseDocumentList.getFirst().getValue().getClass().equals(CaseDocument.class)) {
            return this::getCaseDocumentUrl;
        }
        return this::getDocumentUrl;
    }

    private <T> String getCaseDocumentUrl(T document) {
        return ((CaseDocument) document).getDocumentLink().getDocumentUrl();
    }

    private <T> String getDocumentUrl(T document) {
        return ((Document) document).getDocumentUrl();
    }

    protected boolean canViewClaimant(CaseData civilCaseData, CaseData generalAppCaseData, String civilDocPrefix) {
        return isRespondentViewDocumentType(civilDocPrefix)
            || isVisibleToClaimantByNoticeOrAgreement(generalAppCaseData)
            || hasMatchingCaseReference(
            civilCaseData.getClaimantGaAppDetails(),
            generalAppCaseData.getCcdCaseReference(),
            claimantDetails -> claimantDetails.getCaseLink().getCaseReference()
        );
    }

    protected boolean canViewResp(CaseData civilCaseData, CaseData generalAppCaseData, String civilDocPrefix, String respondent) {
        return isRespondentViewDocumentType(civilDocPrefix)
            || isVisibleToRespondentByNoticeOrAgreement(generalAppCaseData)
            || hasMatchingCaseReference(
            getRespondentGaAppDetails(civilCaseData, respondent),
            generalAppCaseData.getCcdCaseReference(),
            respondentDetails -> respondentDetails.getCaseLink().getCaseReference()
        );
    }

    private boolean isRespondentViewDocumentType(String civilDocPrefix) {
        return GA_RESPONDENT_VIEW_DOC_TYPES.contains(civilDocPrefix);
    }

    private boolean isVisibleToClaimantByNoticeOrAgreement(CaseData generalAppCaseData) {
        return generalAppCaseData.getParentClaimantIsApplicant() == NO && isWithNoticeOrAgreed(generalAppCaseData);
    }

    private boolean isVisibleToRespondentByNoticeOrAgreement(CaseData generalAppCaseData) {
        return generalAppCaseData.getParentClaimantIsApplicant() == YesOrNo.YES && isWithNoticeOrAgreed(generalAppCaseData);
    }

    private boolean isWithNoticeOrAgreed(CaseData generalAppCaseData) {
        return (generalAppCaseData.getGeneralAppInformOtherParty() != null
            && YES.equals(generalAppCaseData.getGeneralAppInformOtherParty().getIsWithNotice()))
            || (generalAppCaseData.getGeneralAppRespondentAgreement() != null
            && generalAppCaseData.getGeneralAppRespondentAgreement().getHasAgreed().equals(YES));
    }

    private List<Element<GADetailsRespondentSol>> getRespondentGaAppDetails(CaseData civilCaseData, String respondent) {
        return respondent.equals("2") ? civilCaseData.getRespondentSolTwoGaAppDetails() : civilCaseData.getRespondentSolGaAppDetails();
    }

    private <T> boolean hasMatchingCaseReference(
        List<Element<T>> gaAppDetails,
        Long ccdCaseReference,
        Function<T, String> caseReferenceExtractor
    ) {
        if (isNull(gaAppDetails)) {
            return false;
        }

        return gaAppDetails.stream()
            .anyMatch(civilGaData -> ccdCaseReference.equals(parseLong(caseReferenceExtractor.apply(civilGaData.getValue()))));
    }
}
