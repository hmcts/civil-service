package uk.gov.hmcts.reform.civil.service.documentremoval;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.module.paramnames.ParameterNamesModule;
import feign.FeignException;
import feign.Request;
import feign.Request.HttpMethod;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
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

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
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
        documentRemovalService = new DocumentRemovalService(objectMapper, documentManagementService, true);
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
            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L, "Auth");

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

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L, "Auth");

            assertNull(result.getCaseData().getDecisionOnReconsiderationDocument().getDocumentLink());
            assertNotNull(result.getCaseData().getRespondent1GeneratedResponseDocument());
            assertEquals(" Respondent1 Generated Response Doc.pdf",
                result.getCaseData().getRespondent1GeneratedResponseDocument().getDocumentLink().getDocumentFileName());
            assertNull(result.getCaseData().getDocumentToKeepCollection());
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

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L, "Auth");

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

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L, "Auth");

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

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L, "Auth");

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

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L, "Auth");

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

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, 1L, "Auth");

            assertEquals(1, result.getDocumentsMarkedForDelete().size());
            assertEquals("1234", result.getDocumentsMarkedForDelete().get(0).getDocumentId());
            assertEquals(YesOrNo.YES, result.getDocumentsMarkedForDelete().get(0).getSystemGenerated());
            assertNotNull(result.getCaseData().getRespondent1GeneratedResponseDocument());
            assertEquals("Respondent1 Generated Response Doc.pdf",
                result.getCaseData().getRespondent1GeneratedResponseDocument().getDocumentLink().getDocumentFileName());
            assertNull(result.getCaseData().getDocumentToKeepCollection());
        }

        @Test
        void shouldContinueWhenCdamReturns404ForDocument() {
            FeignException.NotFound notFoundException = new FeignException.NotFound(
                "not found",
                Request.create(HttpMethod.DELETE, "", Map.of(), new byte[]{}, StandardCharsets.UTF_8, null),
                "not found".getBytes(StandardCharsets.UTF_8),
                Collections.emptyMap());

            doThrow(new DocumentDownloadException("https://example1.com/123", notFoundException))
                .when(documentManagementService).deleteDocument(anyString(), anyString());

            CaseData caseData = CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .decisionOnReconsiderationDocument(buildCaseDocument(
                    "https://example1.com/123", "Decision.pdf", "https://example1.com/binary", null, "user"))
                .documentToKeepCollection(List.of())
                .build();

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, CASE_ID, "Auth");

            assertNull(result.getCaseData().getDecisionOnReconsiderationDocument().getDocumentLink());
            assertNull(result.getCaseData().getDocumentToKeepCollection());
        }

        @Test
        void shouldKeepTheBinaryOfADocumentOwnedByAnotherCase() {
            when(documentManagementService.getDocumentMetaData("Auth", "https://example1.com/123"))
                .thenReturn(cdamMetadata("1784301185875517", "GENERALAPPLICATION"));

            CaseData caseData = caseWithOneDocumentToRemove();

            DocumentRemovalCaseDataDTO result = documentRemovalService.removeDocuments(caseData, CASE_ID, "Auth");

            verify(documentManagementService, never()).deleteDocument(anyString(), anyString());
            assertNull(result.getCaseData().getDecisionOnReconsiderationDocument().getDocumentLink());
        }

        @Test
        void shouldDeleteTheBinaryOfADocumentOwnedByThisCase() {
            when(documentManagementService.getDocumentMetaData("Auth", "https://example1.com/123"))
                .thenReturn(cdamMetadata(String.valueOf(CASE_ID), "CIVIL"));

            DocumentRemovalCaseDataDTO result =
                documentRemovalService.removeDocuments(caseWithOneDocumentToRemove(), CASE_ID, "Auth");

            verify(documentManagementService).deleteDocument("Auth", "https://example1.com/123");
            assertNull(result.getCaseData().getDecisionOnReconsiderationDocument().getDocumentLink());
        }

        @Test
        void shouldKeepTheBinaryWhenOwnershipCannotBeRead() {
            when(documentManagementService.getDocumentMetaData("Auth", "https://example1.com/123"))
                .thenThrow(new IllegalStateException("CDAM unavailable"));

            DocumentRemovalCaseDataDTO result =
                documentRemovalService.removeDocuments(caseWithOneDocumentToRemove(), CASE_ID, "Auth");

            verify(documentManagementService, never()).deleteDocument(anyString(), anyString());
            assertNull(result.getCaseData().getDecisionOnReconsiderationDocument().getDocumentLink());
        }

        @Test
        void shouldStillRemoveTheReferenceWhenTheDocumentIsAlreadyGone() {
            when(documentManagementService.getDocumentMetaData("Auth", "https://example1.com/123"))
                .thenThrow(new DocumentNotFoundException("https://example1.com/123", null));

            DocumentRemovalCaseDataDTO result =
                documentRemovalService.removeDocuments(caseWithOneDocumentToRemove(), CASE_ID, "Auth");

            verify(documentManagementService).deleteDocument("Auth", "https://example1.com/123");
            assertNull(result.getCaseData().getDecisionOnReconsiderationDocument().getDocumentLink());
        }

        private CaseData caseWithOneDocumentToRemove() {
            return CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .decisionOnReconsiderationDocument(buildCaseDocument(
                    "https://example1.com/123", "Decision.pdf", "https://example1.com/binary", null, "user"))
                .documentToKeepCollection(List.of())
                .build();
        }

        private uk.gov.hmcts.reform.ccd.document.am.model.Document cdamMetadata(String caseId, String caseTypeId) {
            return uk.gov.hmcts.reform.ccd.document.am.model.Document.builder()
                .metadata(Map.of("case_id", caseId, "case_type_id", caseTypeId, "jurisdiction", "CIVIL"))
                .build();
        }

        @Test
        void shouldThrowWhenCdamReturnsNon404Error() {
            doThrow(new DocumentDownloadException("https://example1.com/123", new RuntimeException("server error")))
                .when(documentManagementService).deleteDocument(anyString(), anyString());

            CaseData caseData = CaseData.builder()
                .ccdCaseReference(CASE_ID)
                .decisionOnReconsiderationDocument(buildCaseDocument(
                    "https://example1.com/123", "Decision.pdf", "https://example1.com/binary", null, "user"))
                .documentToKeepCollection(List.of())
                .build();

            assertThrows(DocumentDeleteException.class,
                () -> documentRemovalService.removeDocuments(caseData, CASE_ID, "Auth"));
        }

    }
}
