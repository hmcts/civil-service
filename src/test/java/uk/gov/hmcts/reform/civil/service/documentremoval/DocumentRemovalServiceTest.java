package uk.gov.hmcts.reform.civil.service.documentremoval;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.module.paramnames.ParameterNamesModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import uk.gov.hmcts.reform.civil.model.genapplication.CaseLink;
import uk.gov.hmcts.reform.civil.model.genapplication.GeneralApplicationsDetails;
import java.util.UUID;
import org.mockito.ArgumentCaptor;
import uk.gov.hmcts.reform.ccd.client.model.CaseDataContent;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.ccd.client.model.StartEventResponse;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.UPDATE_CASE_DATA;
import java.util.HashMap;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.civil.documentmanagement.DocumentManagementService;
import uk.gov.hmcts.reform.civil.documentmanagement.DocumentNotFoundException;
import uk.gov.hmcts.reform.civil.documentmanagement.model.CaseDocument;
import uk.gov.hmcts.reform.civil.documentmanagement.model.CaseDocumentToKeep;
import uk.gov.hmcts.reform.civil.documentmanagement.model.Document;
import uk.gov.hmcts.reform.civil.enums.CaseNoteType;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.model.Bundle;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.IdValue;
import uk.gov.hmcts.reform.civil.model.common.Element;
import uk.gov.hmcts.reform.civil.model.documentremoval.DocumentToKeep;
import uk.gov.hmcts.reform.civil.model.documentremoval.DocumentToKeepCollection;
import uk.gov.hmcts.reform.civil.model.documents.DocumentWithName;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;

import uk.gov.hmcts.reform.civil.documentmanagement.DocumentDownloadException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.utils.ElementUtils.element;
import static uk.gov.hmcts.reform.civil.utils.ElementUtils.wrapElements;

@ExtendWith(MockitoExtension.class)
class DocumentRemovalServiceTest {

    private static final long CASE_ID = 1234567890L;
    private static final String FIRST_DATE = "2024-01-01T00:00:00.000000";
    private static final String SECOND_DATE = "2024-01-02T00:00:00.000000";
    private static final String THIRD_DATE = "2024-01-03T00:00:00.000000";
    private static final String FOURTH_DATE = "2024-01-04T00:00:00.000000";

    private DocumentRemovalService documentRemovalService;
    @Mock
    private DocumentManagementService documentManagementService;
    @Mock
    private CoreCaseDataService coreCaseDataService;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper
            .builder()
            .addModule(new JavaTimeModule())
            .addModule(new ParameterNamesModule(JsonCreator.Mode.PROPERTIES))
            .addModule(new com.fasterxml.jackson.datatype.jdk8.Jdk8Module())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();
        documentRemovalService = new DocumentRemovalService(
            objectMapper, documentManagementService, coreCaseDataService, true);
    }

    private CaseDocument buildCaseDocument(String url, String fileName, String binaryUrl, String uploadTimeStamp, String createdBy) {
        return new CaseDocument()
            .setDocumentLink(new Document()
                .setDocumentUrl(url)
                .setDocumentFileName(fileName)
                .setDocumentBinaryUrl(binaryUrl)
                .setUploadTimestamp(uploadTimeStamp))
            .setCreatedBy(createdBy);
    }

    private CaseDocumentToKeep buildCaseDocumentToKeep(String url, String fileName, String binaryUrl, LocalDateTime uploadTimeStamp) {
        CaseDocumentToKeep caseDocumentToKeep = new CaseDocumentToKeep();
        caseDocumentToKeep.setDocumentUrl(url);
        caseDocumentToKeep.setDocumentFilename(fileName);
        caseDocumentToKeep.setDocumentBinaryUrl(binaryUrl);
        caseDocumentToKeep.setUploadTimestamp(uploadTimeStamp);
        return caseDocumentToKeep;
    }

    private Document buildDocument(String url, String fileName, String binaryUrl, String uploadTimeStamp) {
        return
            new Document()
                .setDocumentUrl(url)
                .setDocumentFileName(fileName)
                .setDocumentBinaryUrl(binaryUrl)
                .setUploadTimestamp(uploadTimeStamp);
    }

    @Nested
    class GetCaseDocumentList {

        @Test
        void testGetCaseDocumentsList_EmptyObject() {
            List<DocumentToKeepCollection> result = documentRemovalService.getCaseDocumentsList(CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .build());
            assertEquals(0, result.size());
        }

        @Test
        void testGetCaseDocumentsList_RootDocument() {
            List<DocumentToKeepCollection> result = documentRemovalService.getCaseDocumentsList(CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .decisionOnReconsiderationDocument(buildCaseDocument(
                    "https://example.com/123", "Form-C.pdf", "https://example.com/binary", FIRST_DATE, "user"))
                .build());

            assertEquals(1, result.size());
            assertEquals("https://example.com/123", result.get(0).getValue().getCaseDocumentToKeep().getDocumentUrl());
            assertEquals("Form-C.pdf", result.get(0).getValue().getCaseDocumentToKeep().getDocumentFilename());
            assertEquals("https://example.com/binary", result.get(0).getValue().getCaseDocumentToKeep().getDocumentBinaryUrl());
            assertEquals("123", result.get(0).getValue().getDocumentId());
        }

        @Test
        void testGetCaseDocumentsList_withDuplicateDocument() {
            List<DocumentToKeepCollection> result = documentRemovalService.getCaseDocumentsList(CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .decisionOnReconsiderationDocument(buildCaseDocument(
                    "https://example.com/123", "Form-C.pdf", "https://example.com/binary", FIRST_DATE, "user"))
                .requestForReconsiderationDocumentRes(buildCaseDocument(
                    "https://example.com/123", "Form-C.pdf", "https://example.com/binary", FIRST_DATE, "user"))
                .build());

            assertEquals(1, result.size());
            assertEquals("https://example.com/123", result.get(0).getValue().getCaseDocumentToKeep().getDocumentUrl());
            assertEquals("Form-C.pdf", result.get(0).getValue().getCaseDocumentToKeep().getDocumentFilename());
            assertEquals("https://example.com/binary", result.get(0).getValue().getCaseDocumentToKeep().getDocumentBinaryUrl());
            assertEquals("123", result.get(0).getValue().getDocumentId());
        }

        @Test
        void testGetCaseDocumentsList_NestedObjectWithinArrayWithDocumentUrl() {
            List<Element<CaseDocument>> claimantResponseDocuments = new ArrayList<>();
            claimantResponseDocuments.add(element(buildCaseDocument(
                "https://example1.com/123", "Form-C.pdf", "https://example1.com/binary", null, "user")));

            claimantResponseDocuments.add(element(buildCaseDocument(
                "https://example2.com/456", "Form-D.pdf", "https://example2.com/binary", null, "user")));

            List<DocumentToKeepCollection> result = documentRemovalService.getCaseDocumentsList(CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .claimantResponseDocuments(claimantResponseDocuments)
                .build());

            assertEquals(2, result.size());

            assertEquals("https://example1.com/123", result.get(1).getValue().getCaseDocumentToKeep().getDocumentUrl());
            assertEquals("Form-C.pdf", result.get(1).getValue().getCaseDocumentToKeep().getDocumentFilename());
            assertEquals("https://example1.com/binary", result.get(1).getValue().getCaseDocumentToKeep().getDocumentBinaryUrl());
            assertEquals("123", result.get(1).getValue().getDocumentId());

            assertEquals("https://example2.com/456", result.get(0).getValue().getCaseDocumentToKeep().getDocumentUrl());
            assertEquals("Form-D.pdf", result.get(0).getValue().getCaseDocumentToKeep().getDocumentFilename());
            assertEquals("https://example2.com/binary", result.get(0).getValue().getCaseDocumentToKeep().getDocumentBinaryUrl());
            assertEquals("456", result.get(0).getValue().getDocumentId());
        }

        @Test
        void testGetCaseDocumentsList_NestedObjectWithDocumentUrl() {
            Document document1 = buildDocument(
                "https://example1.com/123", "Form-A.pdf", "https://example1.com/binary", FIRST_DATE);
            DocumentWithName documentWithName1 =
                new DocumentWithName().setDocumentName("testDocument1").setDocument(document1).setCreatedBy("bill bob");

            Document document2 = buildDocument(
                "https://example2.com/456", "Form-B.pdf", "https://example2.com/binary", SECOND_DATE);
            DocumentWithName documentWithName2 =
                new DocumentWithName().setDocumentName("testDocument2").setDocument(document2).setCreatedBy("bill bob");

            Document document3 = buildDocument(
                "https://example3.com/789", "Form-C.pdf", "https://example3.com/binary", THIRD_DATE);
            DocumentWithName documentWithName3 =
                new DocumentWithName().setDocumentName("testDocument3").setDocument(document3).setCreatedBy("bill bob");

            List<Element<DocumentWithName>> documentsList = wrapElements(documentWithName1, documentWithName2, documentWithName3);

            CaseData caseData = CaseDataBuilder.builder().atStateNotificationAcknowledged().build().toBuilder()
                .caseNoteType(CaseNoteType.DOCUMENT_ONLY)
                .documentAndNameToAdd(documentsList)
                .build();

            List<DocumentToKeepCollection> result = documentRemovalService.getCaseDocumentsList(caseData);

            assertEquals(3, result.size());

            assertEquals("https://example1.com/123", result.get(2).getValue().getCaseDocumentToKeep().getDocumentUrl());
            assertEquals("Form-A.pdf", result.get(2).getValue().getCaseDocumentToKeep().getDocumentFilename());
            assertEquals("https://example1.com/binary", result.get(2).getValue().getCaseDocumentToKeep().getDocumentBinaryUrl());
            assertEquals("123", result.get(2).getValue().getDocumentId());

            assertEquals("https://example2.com/456", result.get(1).getValue().getCaseDocumentToKeep().getDocumentUrl());
            assertEquals("Form-B.pdf", result.get(1).getValue().getCaseDocumentToKeep().getDocumentFilename());
            assertEquals("https://example2.com/binary", result.get(1).getValue().getCaseDocumentToKeep().getDocumentBinaryUrl());
            assertEquals("456", result.get(1).getValue().getDocumentId());

            assertEquals("https://example3.com/789", result.get(0).getValue().getCaseDocumentToKeep().getDocumentUrl());
            assertEquals("Form-C.pdf", result.get(0).getValue().getCaseDocumentToKeep().getDocumentFilename());
            assertEquals("https://example3.com/binary", result.get(0).getValue().getCaseDocumentToKeep().getDocumentBinaryUrl());
            assertEquals("789", result.get(0).getValue().getDocumentId());
        }

        @Test
        void testGetCaseDocumentsList_SortingIsCorrect() {

            Document document1 = buildDocument(
                "https://example3.com/789", "ThirdDoc.pdf", "https://example3.com/binary", THIRD_DATE);
            DocumentWithName documentWithName =
                new DocumentWithName().setDocumentName("testDocument3").setDocument(document1).setCreatedBy("bill bob");

            List<Element<DocumentWithName>> documentsList = wrapElements(documentWithName);

            List<Element<CaseDocument>> claimantResponseDocuments = new ArrayList<>();
            claimantResponseDocuments.add(element(buildCaseDocument(
                "https://example1.com/123", "FirstDoc.pdf", "https://example1.com/binary", FIRST_DATE, "user")));

            claimantResponseDocuments.add(element(buildCaseDocument(
                "https://example4.com/101112", "FourthDoc.pdf", "https://example4.com/binary", FOURTH_DATE, "user")));

            claimantResponseDocuments.add(element(buildCaseDocument(
                "https://example5.com/131415", "NullDoc.pdf", "https://example5.com/binary", null, "user")));

            List<DocumentToKeepCollection> result = documentRemovalService.getCaseDocumentsList(CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .documentAndName(documentsList)
                .claimantResponseDocuments(claimantResponseDocuments)
                .decisionOnReconsiderationDocument(
                    buildCaseDocument("https://example2.com/456", "SecondDoc.pdf", "https://example2.com/binary", SECOND_DATE, "user"))
                .build());

            assertEquals(5, result.size());

            assertEquals("https://example4.com/101112", result.get(0).getValue().getCaseDocumentToKeep().getDocumentUrl());
            assertEquals("FourthDoc.pdf", result.get(0).getValue().getCaseDocumentToKeep().getDocumentFilename());

            assertEquals("https://example3.com/789", result.get(1).getValue().getCaseDocumentToKeep().getDocumentUrl());
            assertEquals("ThirdDoc.pdf", result.get(1).getValue().getCaseDocumentToKeep().getDocumentFilename());

            assertEquals("https://example2.com/456", result.get(2).getValue().getCaseDocumentToKeep().getDocumentUrl());
            assertEquals("SecondDoc.pdf", result.get(2).getValue().getCaseDocumentToKeep().getDocumentFilename());

            assertEquals("https://example1.com/123", result.get(3).getValue().getCaseDocumentToKeep().getDocumentUrl());
            assertEquals("FirstDoc.pdf", result.get(3).getValue().getCaseDocumentToKeep().getDocumentFilename());

            assertEquals("https://example5.com/131415", result.get(4).getValue().getCaseDocumentToKeep().getDocumentUrl());
            assertEquals("NullDoc.pdf", result.get(4).getValue().getCaseDocumentToKeep().getDocumentFilename());
        }
    }

    @Nested
    class GetSystemGeneratedDocuments {
        @Test
        void nonSystemGeneratedFlagShouldReturnFalse() {
            List<Element<CaseDocument>> claimantResponseDocuments = new ArrayList<>();
            claimantResponseDocuments.add(element(buildCaseDocument(
                "https://example1.com/123", "Form-C.pdf", "https://example1.com/binary", null, "user")));

            List<DocumentToKeepCollection> result = documentRemovalService.getCaseDocumentsList(CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .claimantResponseDocuments(claimantResponseDocuments)
                .build());

            DocumentToKeep documentToKeep1 = result.get(0).getValue();
            assertNotEquals(YesOrNo.YES, documentToKeep1.getSystemGenerated());
        }

        @Test
        void systemGeneratedFlagShouldReturnTrue() {
            List<Element<CaseDocument>> claimantResponseDocuments = new ArrayList<>();
            claimantResponseDocuments.add(element(buildCaseDocument(
                "https://example1.com/123", "Form-C.pdf", "https://example1.com/binary", null, "Civil")));

            List<DocumentToKeepCollection> result = documentRemovalService.getCaseDocumentsList(CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .claimantResponseDocuments(claimantResponseDocuments)
                .build());

            DocumentToKeep documentToKeep1 = result.get(0).getValue();
            assertEquals(YesOrNo.YES, documentToKeep1.getSystemGenerated());
        }
    }

    @Nested
    class RemoveDocuments {
        @Test
        void testRemoveDocuments_NoDocuments() {
            CaseData caseData = CaseData.builder()
                .allPartyNames("Some Name")
                .build();
            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L);

            assertEquals(caseData.getAllPartyNames(), result.getCaseData().getAllPartyNames());
            assertNull(result.getCaseData().getDocumentToKeepCollection());
        }

        @Test
        void testRemoveDocuments_TopLevelDoc() {
            CaseData caseData = CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .decisionOnReconsiderationDocument(buildCaseDocument(
                    "https://example1.com/123", "Decision On Reconsideration Doc.pdf", "https://example1.com/binary", null, "user"))
                .respondent1GeneratedResponseDocument(buildCaseDocument(
                    "https://example2.com/456", " Respondent1 Generated Response Doc.pdf", "https://example2.com/binary", null, "user"))
                .documentToKeepCollection(List.of(new DocumentToKeepCollection()
                    .setValue(new DocumentToKeep()
                        .setDocumentId("456")
                        .setCaseDocumentToKeep(buildCaseDocumentToKeep(
                            "https://example2.com/456", "Respondent1 Generated Response Doc.pdf", "https://example2.com/binary", null)))))
                .build();

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L);

            assertNull(result.getCaseData().getDecisionOnReconsiderationDocument().getDocumentLink());
            assertNotNull(result.getCaseData().getRespondent1GeneratedResponseDocument());
            assertEquals(" Respondent1 Generated Response Doc.pdf",
                result.getCaseData().getRespondent1GeneratedResponseDocument().getDocumentLink().getDocumentFileName());
            assertNull(result.getCaseData().getDocumentToKeepCollection());
        }

        @Test
        void shouldRecordTheRemovedUrlsOnTheClaim() {
            CaseData caseData = CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .decisionOnReconsiderationDocument(buildCaseDocument(
                    "https://example1.com/123", "Decision.pdf", "https://example1.com/binary", null, "user"))
                .removedDocumentUrls(List.of(new Element<String>().setId(UUID.randomUUID()).setValue("https://earlier.com/9")))
                .documentToKeepCollection(List.of())
                .build();

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L);

            assertThat(result.getCaseData().getRemovedDocumentUrls()).extracting(Element::getValue)
                .containsExactly("https://earlier.com/9", "https://example1.com/123");
        }

        @Test
        void shouldNotRemoveADocumentTheCaseworkerKeptUnderAnotherField() {
            String sharedUrl = "https://example1.com/123";
            CaseData caseData = CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .decisionOnReconsiderationDocument(buildCaseDocument(sharedUrl, "Decision.pdf", sharedUrl + "/binary", null, "user"))
                .respondent1GeneratedResponseDocument(buildCaseDocument(sharedUrl, "Same file.pdf", sharedUrl + "/binary", null, "user"))
                .documentToKeepCollection(List.of(new DocumentToKeepCollection()
                    .setValue(new DocumentToKeep()
                        .setDocumentId("123")
                        .setCaseDocumentToKeep(buildCaseDocumentToKeep(sharedUrl, "Same file.pdf", sharedUrl + "/binary", null)))))
                .build();

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L);

            assertNotNull(result.getCaseData().getDecisionOnReconsiderationDocument().getDocumentLink());
            assertNotNull(result.getCaseData().getRespondent1GeneratedResponseDocument().getDocumentLink());
            assertThat(result.getDocumentsMarkedForDelete()).isEmpty();
            assertThat(result.getCaseData().getRemovedDocumentUrls()).isNull();
        }

        @Test
        void testRemoveDocuments_KeepAllDocuments() {

            List<Element<CaseDocument>> claimantResponseDocuments = new ArrayList<>();
            claimantResponseDocuments.add(element(buildCaseDocument(
                "https://example1.com/123", "Form-C.pdf", "https://example1.com/binary", null, "user")));

            claimantResponseDocuments.add(element(buildCaseDocument(
                "https://example2.com/456", "Form-D.pdf", "https://example2.com/binary", null, "user")));
            CaseData caseData = CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .claimantResponseDocuments(claimantResponseDocuments)
                .documentToKeepCollection(List.of(new DocumentToKeepCollection()
                        .setValue(new DocumentToKeep()
                            .setDocumentId("123")
                            .setCaseDocumentToKeep(buildCaseDocumentToKeep("https://example1.com/123", "Form-C.pdf", "https://example1.com/binary", null))),
                    new DocumentToKeepCollection()
                        .setValue(new DocumentToKeep()
                            .setDocumentId("456")
                            .setCaseDocumentToKeep(
                                buildCaseDocumentToKeep("https://example2.com/456", "Form-D.pdf", "https://example2.com/binary", null)))))
                .build();

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L);

            assertEquals(2, result.getCaseData().getClaimantResponseDocuments().size());
            assertNull(result.getCaseData().getDocumentToKeepCollection());
        }

        @Test
        void testRemoveDocuments_RemoveDocFromList() {
            List<Element<CaseDocument>> claimantResponseDocuments = new ArrayList<>();
            claimantResponseDocuments.add(element(buildCaseDocument(
                "https://example1.com/123", "Form-C.pdf", "https://example1.com/binary", null, "user")));

            claimantResponseDocuments.add(element(buildCaseDocument(
                "https://example2.com/456", "Form-D.pdf", "https://example2.com/binary", null, "user")));
            CaseData caseData = CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .claimantResponseDocuments(claimantResponseDocuments)
                .documentToKeepCollection(
                    List.of(new DocumentToKeepCollection()
                        .setValue(new DocumentToKeep()
                            .setDocumentId("123")
                            .setCaseDocumentToKeep(
                                buildCaseDocumentToKeep("https://example1.com/123", "Form-C.pdf", "https://example1.com/binary", null)))))
                .build();

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L);

            assertEquals(1, result.getCaseData().getClaimantResponseDocuments().size());
            assertEquals("Form-C.pdf", result.getCaseData().getClaimantResponseDocuments().get(0).getValue().getDocumentLink().getDocumentFileName());
            assertNull(result.getCaseData().getDocumentToKeepCollection());
        }

        @Test
        void testRemoveDocuments_NestedObjectInDocumentList() {
            Document document1 = buildDocument(
                "https://example1.com/123", "Approved Order1.pdf", "https://example1.com/binary", null);
            DocumentWithName documentWithName1 =
                new DocumentWithName().setDocumentName("Approved Order1.pdf").setDocument(document1).setCreatedBy("bill bob");

            Document document2 = buildDocument(
                "https://example2.com/456", "Additional Hearing Doc.pdf", "https://example2.com/binary", null);
            DocumentWithName documentWithName2 =
                new DocumentWithName().setDocumentName("Additional Hearing Doc.pdf").setDocument(document2).setCreatedBy("bill bob");

            List<Element<DocumentWithName>> documentsList = wrapElements(documentWithName1, documentWithName2);

            CaseData caseData = CaseDataBuilder.builder().atStateNotificationAcknowledged().build().toBuilder()
                .caseNoteType(CaseNoteType.DOCUMENT_ONLY)
                .documentAndNameToAdd(documentsList)
                .documentToKeepCollection(List.of(new DocumentToKeepCollection()
                    .setValue(new DocumentToKeep()
                        .setDocumentId("456")
                        .setCaseDocumentToKeep(
                            buildCaseDocumentToKeep("https://example2.com/456", "Additional Hearing Doc.pdf", "https://example2.com/binary", null)))))
                .build();

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L);

            assertEquals(1, result.getCaseData().getDocumentAndNameToAdd().size());
            assertEquals("Additional Hearing Doc.pdf",
                result.getCaseData().getDocumentAndNameToAdd().get(0).getValue().getDocument().getDocumentFileName());
            assertNull(result.getCaseData().getDocumentToKeepCollection());
        }

        @Test
        void shouldFlagSystemGeneratedRemoveDocuments_TopLevelDoc() {
            CaseData caseData = CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .decisionOnReconsiderationDocument(buildCaseDocument(
                    "https://example1.com/123", "Decision On Reconsideration Doc.pdf", "https://example1.com/binary", null, "Civil"))
                .respondent1GeneratedResponseDocument(buildCaseDocument(
                    "https://example2.com/456", "Respondent1 Generated Response Doc.pdf", "https://example2.com/binary", null, "user"))
                .documentToKeepCollection(List.of(new DocumentToKeepCollection()
                    .setValue(new DocumentToKeep()
                        .setDocumentId("456")
                        .setCaseDocumentToKeep(buildCaseDocumentToKeep(
                            "https://example2.com/456", "Respondent1 Generated Response Doc.pdf", "https://example2.com/binary", null)))))
                .build();

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L);

            assertEquals(1, result.getDocumentsMarkedForDelete().size());
            assertEquals("123", result.getDocumentsMarkedForDelete().get(0).getDocumentId());
            assertEquals(YesOrNo.YES, result.getDocumentsMarkedForDelete().get(0).getSystemGenerated());
            assertNull(result.getCaseData().getDecisionOnReconsiderationDocument().getDocumentLink());
            assertNotNull(result.getCaseData().getRespondent1GeneratedResponseDocument());
            assertEquals("Respondent1 Generated Response Doc.pdf",
                result.getCaseData().getRespondent1GeneratedResponseDocument().getDocumentLink().getDocumentFileName());
            assertNull(result.getCaseData().getDocumentToKeepCollection());
        }

        @Test
        void shouldFlagBundlesAsSystemGeneratedRemoveDocuments_TopLevelDoc() {

            List<IdValue<Bundle>> bundles = List.of(
                new IdValue<>("1", new Bundle().setStitchStatus(Optional.of("NEW")).setDescription("Trial Bundle")
                    .setStitchedDocument(Optional.of(new Document()
                        .setDocumentUrl("https://example1.com/1234")
                        .setDocumentBinaryUrl("https://example1.com/1234/binary")
                        .setDocumentFileName("Trial-Bundle.pdf")))));

            CaseData caseData = CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .caseBundles(bundles)
                .documentToKeepCollection(List.of(new DocumentToKeepCollection()
                    .setValue(new DocumentToKeep()
                        .setDocumentId("456")
                        .setCaseDocumentToKeep(buildCaseDocumentToKeep(
                            "https://example1.com/456", "Respondent1 Generated Response Doc.pdf", "https://example2.com/binary", null)))))
                .respondent1GeneratedResponseDocument(buildCaseDocument(
                    "https://example1.com/456", "Respondent1 Generated Response Doc.pdf", "https://example2.com/binary", null, "Civil"))
                .build();

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L);

            assertEquals(1, result.getDocumentsMarkedForDelete().size());
            assertEquals("1234", result.getDocumentsMarkedForDelete().get(0).getDocumentId());
            assertEquals(YesOrNo.YES, result.getDocumentsMarkedForDelete().get(0).getSystemGenerated());
            assertNotNull(result.getCaseData().getRespondent1GeneratedResponseDocument());
            assertEquals("Respondent1 Generated Response Doc.pdf",
                result.getCaseData().getRespondent1GeneratedResponseDocument().getDocumentLink().getDocumentFileName());
            assertNull(result.getCaseData().getDocumentToKeepCollection());
        }

        @Test
        void shouldOnlyRemoveTheReferenceAndNotDeleteBeforeTheEventCommits() {
            DocumentRemovalCaseDataDTO result =
                documentRemovalService.removeDocuments(caseWithDecisionDocument(), CASE_ID);

            assertNull(result.getCaseData().getDecisionOnReconsiderationDocument().getDocumentLink());
            verify(documentManagementService, never()).deleteDocument(anyString(), anyString());
        }
    }

    @Nested
    class RemoveDocumentUrls {

        @Test
        @SuppressWarnings("unchecked")
        void shouldRemoveEveryReferenceIncludingAdjacentDuplicatesAndKeepEverythingElse() {
            String url = "https://example1.com/123";
            Map<String, Object> kept = Map.of("id", "3", "value", Map.of("documentLink", Map.of("document_url", "https://example1.com/456")));
            Map<String, Object> data = new HashMap<>();
            data.put("gaAddlDoc", List.of(
                Map.of("id", "1", "value", Map.of("documentLink", Map.of("document_url", url))),
                Map.of("id", "2", "value", Map.of("documentLink", Map.of("document_url", url))),
                kept));
            data.put("gaAddlDocStaff", List.of(Map.of("id", "4", "value", Map.of("documentLink", Map.of("document_url", url)))));
            data.put("gaOrderDocument", Map.of("document_url", url, "document_filename", "Order.pdf"));
            data.put("applicationType", "SUMMARY_JUDGEMENT");

            Map<String, Object> result = documentRemovalService.removeDocumentUrls(data, List.of(url));

            assertThat((List<Object>) result.get("gaAddlDoc")).containsExactly(kept);
            assertThat((List<Object>) result.get("gaAddlDocStaff")).isEmpty();
            assertThat(result).doesNotContainKey("gaOrderDocument").containsEntry("applicationType", "SUMMARY_JUDGEMENT");
        }
    }

    @Nested
    class PurgeRemovedDocuments {

        private static final String URL = "https://example1.com/123";
        private static final String OTHER_URL = "https://example1.com/456";

        @Test
        void shouldDeleteADocumentOwnedByThisCase() {

            assertThat(purge(claimWithoutApplications())).isEmpty();
            verify(documentManagementService).deleteDocument("Auth", URL);
            verify(coreCaseDataService, never()).startGeneralApplicationUpdate(anyString(), any());
        }

        @Test
        void shouldAskALinkedApplicationToRemoveTheDocumentThenDeleteIt() {
            Map<String, Object> gaData = new HashMap<>();
            gaData.put("gaAddlDoc", List.of(listElement("1", URL)));
            givenApplication("888", gaData);

            assertThat(purge(claimLinkedTo("888"))).isEmpty();

            assertThat(submittedTo("888")).containsOnlyKeys(DocumentRemovalService.GA_DOCUMENTS_TO_REMOVE);
            assertThat(urlsToRemove(submittedTo("888"))).containsExactly(URL);
            verify(documentManagementService).deleteDocument("Auth", URL);
        }

        @Test
        void shouldNameAllRemovedDocumentsAnApplicationListsInOneUpdate() {
            final CaseData before = CaseData.builder().ccdCaseReference(CASE_ID)
                .decisionOnReconsiderationDocument(buildCaseDocument(URL, "Decision.pdf", URL + "/binary", null, "user"))
                .respondent1GeneratedResponseDocument(buildCaseDocument(OTHER_URL, "Response.pdf", OTHER_URL + "/binary", null, "user"))
                .build();
            Map<String, Object> gaData = new HashMap<>();
            gaData.put("gaAddlDoc", List.of(listElement("1", URL), listElement("2", OTHER_URL)));
            givenApplication("888", gaData);

            assertThat(documentRemovalService.purgeRemovedDocuments(before, claimLinkedTo("888"), CASE_ID, "Auth")).isEmpty();

            assertThat(urlsToRemove(submittedTo("888"))).containsExactlyInAnyOrder(URL, OTHER_URL);
            verify(coreCaseDataService, times(1)).startGeneralApplicationUpdate("888", UPDATE_CASE_DATA);
        }

        @Test
        void shouldNotUpdateALinkedApplicationThatDoesNotListTheDocument() {
            when(coreCaseDataService.getCase(888L)).thenReturn(CaseDetails.builder()
                .data(Map.of("gaAddlDoc", List.of(listElement("2", OTHER_URL)))).build());

            assertThat(purge(claimLinkedTo("888"))).isEmpty();
            verify(coreCaseDataService, never()).startGeneralApplicationUpdate(anyString(), any());
            verify(documentManagementService).deleteDocument("Auth", URL);
        }

        @Test
        void shouldStillDeleteTheFileButReportItWhenAnApplicationCannotBeUpdated() {
            when(coreCaseDataService.getCase(888L)).thenReturn(CaseDetails.builder()
                .data(Map.of("gaAddlDoc", List.of(listElement("1", URL)))).build());
            when(coreCaseDataService.startGeneralApplicationUpdate("888", UPDATE_CASE_DATA))
                .thenThrow(new IllegalStateException("CCD unavailable"));

            assertThat(purge(claimLinkedTo("888"))).singleElement().asString().startsWith("Decision.pdf (");
            verify(documentManagementService).deleteDocument("Auth", URL);
        }

        @Test
        void shouldStillUpdateApplicationsWhenNothingWasClearedForDeletion() {
            givenApplication("888", new HashMap<>(Map.of("gaAddlDoc", List.of(listElement("1", URL)))));

            assertThat(purge(claimLinkedTo("888").setDocumentsToPurge(null))).isEmpty();
            verify(coreCaseDataService).submitGeneralApplicationUpdate(eq("888"), any());
            verify(documentManagementService, never()).deleteDocument(anyString(), anyString());
        }

        @Test
        void shouldStillUpdateApplicationsWhenDocumentStoreRemovalIsDisabled() {
            DocumentRemovalService disabled = new DocumentRemovalService(
                objectMapper, documentManagementService, coreCaseDataService, false);
            givenApplication("888", new HashMap<>(Map.of("gaAddlDoc", List.of(listElement("1", URL)))));

            assertThat(disabled.purgeRemovedDocuments(caseWithDecisionDocument(), claimLinkedTo("888"), CASE_ID, "Auth")).isEmpty();
            verify(coreCaseDataService).submitGeneralApplicationUpdate(eq("888"), any());
            verify(documentManagementService, never()).getDocumentMetaData(anyString(), anyString());
            verify(documentManagementService, never()).deleteDocument(anyString(), anyString());
        }

        @Test
        void shouldOnlyPurgeDocumentsRecordedAsRemoved() {
            // removing the decision dropped its whole collection item, so the response document in the same item
            // also left the claim, but the caseworker only chose the decision
            final CaseData before = CaseData.builder().ccdCaseReference(CASE_ID)
                .decisionOnReconsiderationDocument(buildCaseDocument(URL, "Decision.pdf", URL + "/binary", null, "user"))
                .respondent1GeneratedResponseDocument(buildCaseDocument(OTHER_URL, "Response.pdf", OTHER_URL + "/binary", null, "user"))
                .build();
            Map<String, Object> gaData = new HashMap<>();
            gaData.put("gaAddlDoc", List.of(listElement("1", URL), listElement("2", OTHER_URL)));
            givenApplication("888", gaData);

            assertThat(documentRemovalService.purgeRemovedDocuments(before, claimLinkedTo("888", URL), CASE_ID, "Auth"))
                .isEmpty();

            assertThat(urlsToRemove(submittedTo("888"))).containsExactly(URL);
            verify(documentManagementService).deleteDocument("Auth", URL);
            verify(documentManagementService, never()).deleteDocument("Auth", OTHER_URL);
        }

        @Test
        void shouldOnlyDeleteDocumentsTheAboutToSubmitCallbackClearedForDeletion() {
            // documentsToPurge lists another document (for example left by an earlier event): it is not deleted,
            // and the removed document, not cleared for deletion, is kept too
            assertThat(purge(claimWithoutApplications().setDocumentsToPurge(recorded("https://example1.com/999"))))
                .isEmpty();
            verify(documentManagementService, never()).deleteDocument(anyString(), anyString());
            verify(documentManagementService, never()).getDocumentMetaData(anyString(), anyString());
        }

        @Test
        void shouldReportTheApplicationNotEveryDocumentWhenItCannotBeRead() {
            when(coreCaseDataService.getCase(888L)).thenThrow(new IllegalStateException("CCD unavailable"));

            assertThat(purge(claimLinkedTo("888"))).containsExactly("general application 888 (could not be checked)");
            verify(documentManagementService).deleteDocument("Auth", URL);
        }

        @Test
        void shouldReportADocumentThatCannotBeDeleted() {
            doThrow(new DocumentDownloadException(URL, new RuntimeException("server error")))
                .when(documentManagementService).deleteDocument(anyString(), anyString());

            assertThat(purge(claimWithoutApplications())).singleElement().asString().startsWith("Decision.pdf (");
        }

        @Test
        void shouldNotTouchDocumentsStillOnTheCase() {
            CaseData caseData = caseWithDecisionDocument();

            assertThat(documentRemovalService.purgeRemovedDocuments(caseData, caseData, CASE_ID, "Auth")).isEmpty();
            verify(documentManagementService, never()).getDocumentMetaData(anyString(), anyString());
            verify(coreCaseDataService, never()).getCase(any(Long.class));
        }

        private List<String> purge(CaseData after) {
            return documentRemovalService.purgeRemovedDocuments(caseWithDecisionDocument(), after, CASE_ID, "Auth");
        }

        private CaseData claimWithoutApplications() {
            return CaseData.builder().ccdCaseReference(CASE_ID).removedDocumentUrls(recorded(URL, OTHER_URL))
                .documentsToPurge(recorded(URL, OTHER_URL)).build();
        }

        private CaseData claimLinkedTo(String generalApplicationId) {
            return claimLinkedTo(generalApplicationId, URL, OTHER_URL);
        }

        private CaseData claimLinkedTo(String generalApplicationId, String... recordedAsRemoved) {
            return CaseData.builder().ccdCaseReference(CASE_ID)
                .gaDetailsMasterCollection(List.of(new Element<GeneralApplicationsDetails>()
                    .setId(UUID.randomUUID())
                    .setValue(new GeneralApplicationsDetails().setCaseLink(new CaseLink(generalApplicationId)))))
                .removedDocumentUrls(recorded(recordedAsRemoved))
                .documentsToPurge(recorded(URL, OTHER_URL))
                .build();
        }

        private List<Element<String>> recorded(String... urls) {
            return java.util.Arrays.stream(urls)
                .map(url -> new Element<String>().setId(UUID.randomUUID()).setValue(url)).toList();
        }

        private Map<String, Object> listElement(String id, String url) {
            return Map.of("id", id, "value", Map.of("documentLink", Map.of("document_url", url)));
        }

        private void givenApplication(String id, Map<String, Object> data) {
            when(coreCaseDataService.getCase(Long.valueOf(id))).thenReturn(CaseDetails.builder().data(data).build());
            when(coreCaseDataService.startGeneralApplicationUpdate(id, UPDATE_CASE_DATA))
                .thenReturn(StartEventResponse.builder().token("token").eventId("UPDATE_CASE_DATA")
                                .caseDetails(CaseDetails.builder().data(data).build()).build());
        }

        @SuppressWarnings("unchecked")
        private List<Object> urlsToRemove(Map<String, Object> submitted) {
            return ((List<Map<String, Object>>) submitted.get(DocumentRemovalService.GA_DOCUMENTS_TO_REMOVE)).stream()
                .map(element -> element.get("value")).toList();
        }

        @SuppressWarnings("unchecked")
        private Map<String, Object> submittedTo(String id) {
            ArgumentCaptor<CaseDataContent> content = ArgumentCaptor.forClass(CaseDataContent.class);
            verify(coreCaseDataService).submitGeneralApplicationUpdate(eq(id), content.capture());
            return (Map<String, Object>) content.getValue().getData();
        }

    }

    @Nested
    class OwnerCheckBeforeTheEventCommits {

        private static final String URL = "https://example1.com/123";

        @Test
        void shouldClearADocumentOwnedByThisClaimForDeletion() {
            givenOwner(String.valueOf(CASE_ID));

            DocumentRemovalCaseDataDTO result = remove(caseWithDecisionDocument());

            assertThat(result.getCaseData().getDocumentsToPurge()).extracting(Element::getValue).containsExactly(URL);
            assertThat(result.getDocumentsNotCheckable()).isEmpty();
            verify(documentManagementService, never()).deleteDocument(anyString(), anyString());
        }

        @Test
        void shouldClearADocumentOwnedByALinkedGeneralApplicationForDeletion() {
            givenOwner("888");

            DocumentRemovalCaseDataDTO result = remove(linkedTo("888"));

            assertThat(result.getCaseData().getDocumentsToPurge()).extracting(Element::getValue).containsExactly(URL);
        }

        @Test
        void shouldKeepADocumentOwnedByAnotherCase() {
            givenOwner("555");

            DocumentRemovalCaseDataDTO result = remove(linkedTo("888"));

            assertThat(result.getCaseData().getDocumentsToPurge()).isNull();
            assertThat(result.getDocumentsNotCheckable()).isEmpty();
        }

        @Test
        void shouldNotClearButWarnAboutADocumentWhoseOwnerCannotBeRead() {
            when(documentManagementService.getDocumentMetaData("Auth", URL))
                .thenThrow(new IllegalStateException("CDAM unavailable"));

            DocumentRemovalCaseDataDTO result = remove(caseWithDecisionDocument());

            assertThat(result.getCaseData().getDocumentsToPurge()).isNull();
            assertThat(result.getDocumentsNotCheckable()).extracting(d -> d.getCaseDocumentToKeep().getDocumentUrl())
                .containsExactly(URL);
        }

        @Test
        void shouldNotClearButWarnAboutADocumentWithNoOwningCase() {
            when(documentManagementService.getDocumentMetaData("Auth", URL))
                .thenReturn(uk.gov.hmcts.reform.ccd.document.am.model.Document.builder().metadata(Map.of()).build());

            DocumentRemovalCaseDataDTO result = remove(caseWithDecisionDocument());

            assertThat(result.getCaseData().getDocumentsToPurge()).isNull();
            assertThat(result.getDocumentsNotCheckable()).hasSize(1);
        }

        @Test
        void shouldNotClearADocumentTheDocumentStoreDoesNotReturn() {
            when(documentManagementService.getDocumentMetaData("Auth", URL))
                .thenThrow(new DocumentNotFoundException(URL, null));

            DocumentRemovalCaseDataDTO result = remove(caseWithDecisionDocument());

            assertThat(result.getCaseData().getDocumentsToPurge()).isNull();
            assertThat(result.getDocumentsNotCheckable()).isEmpty();
        }

        @Test
        void shouldReplaceAnEarlierEventsList() {
            givenOwner("555");
            CaseData caseData = caseWithDecisionDocument();
            caseData.setDocumentsToPurge(List.of(new Element<String>().setId(UUID.randomUUID()).setValue("old")));

            assertThat(remove(caseData).getCaseData().getDocumentsToPurge()).isNull();
        }

        @Test
        void shouldNotReadOwnersWhenDocumentStoreRemovalIsDisabled() {
            DocumentRemovalService disabled = new DocumentRemovalService(
                objectMapper, documentManagementService, coreCaseDataService, false);

            assertThat(disabled.removeDocuments(caseWithDecisionDocument(), CASE_ID, "Auth").getCaseData()
                           .getDocumentsToPurge()).isNull();
            verify(documentManagementService, never()).getDocumentMetaData(anyString(), anyString());
        }

        private DocumentRemovalCaseDataDTO remove(CaseData caseData) {
            return documentRemovalService.removeDocuments(caseData, CASE_ID, "Auth");
        }

        private CaseData linkedTo(String generalApplicationId) {
            CaseData caseData = caseWithDecisionDocument();
            caseData.setGaDetailsMasterCollection(List.of(new Element<GeneralApplicationsDetails>()
                .setId(UUID.randomUUID())
                .setValue(new GeneralApplicationsDetails().setCaseLink(new CaseLink(generalApplicationId)))));
            return caseData;
        }

        private void givenOwner(String caseId) {
            when(documentManagementService.getDocumentMetaData("Auth", URL))
                .thenReturn(uk.gov.hmcts.reform.ccd.document.am.model.Document.builder()
                                .metadata(Map.of("case_id", caseId)).build());
        }
    }

    private CaseData caseWithDecisionDocument() {
        return CaseData.builder()
            .ccdCaseReference(CASE_ID)
            .decisionOnReconsiderationDocument(buildCaseDocument(
                "https://example1.com/123", "Decision.pdf", "https://example1.com/binary", null, "user"))
            .documentToKeepCollection(List.of())
            .build();
    }
}
