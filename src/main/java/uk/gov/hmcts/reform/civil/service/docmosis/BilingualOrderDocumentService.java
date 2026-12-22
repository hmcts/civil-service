package uk.gov.hmcts.reform.civil.service.docmosis;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.civil.documentmanagement.model.CaseDocument;
import uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType;
import uk.gov.hmcts.reform.civil.enums.dq.Language;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.common.Element;
import uk.gov.hmcts.reform.civil.model.documents.DocumentMetaData;
import uk.gov.hmcts.reform.civil.stitch.service.CivilStitchService;
import uk.gov.hmcts.reform.civil.utils.LanguageUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import static java.util.Objects.nonNull;
import static uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType.FINAL_ORDER_BILINGUAL_DOCUMENT;
import static uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType.FINAL_ORDER_TRANSLATED_DOCUMENT;
import static uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType.HEARING_NOTICE_BILINGUAL_DOCUMENT;
import static uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType.JUDGE_FINAL_ORDER;
import static uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType.SDO_BILINGUAL_DOCUMENT;
import static uk.gov.hmcts.reform.civil.utils.ElementUtils.element;

/**
 * OCCC-827: resolve EN / CY / stitched-BOTH documents for LiP dashboard links,
 * and create stitched bilingual PDFs (English then Welsh) after translation upload.
 * Bilingual PDFs are tagged with EN+CY source document IDs so a corrected translation
 * restitches instead of reusing a stale stitch.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BilingualOrderDocumentService {

    private static final String ENGLISH_LABEL = "English document";
    private static final String WELSH_LABEL = "Welsh document";
    private static final String SOURCE_PAIR_MARKER = "__en-";
    private static final String SOURCE_PAIR_CY = "__cy-";
    private static final String DOCUMENTS_PATH = "/documents/";

    private final CivilStitchService civilStitchService;

    public Optional<String> resolveSdoDocumentUrl(CaseData caseData, boolean isClaimant, boolean welshEnabled) {
        Language language = LanguageUtils.determineLanguageForBulkPrint(caseData, isClaimant, welshEnabled);
        return switch (language) {
            case ENGLISH -> binaryUrl(caseData.getSDODocument());
            case WELSH -> binaryUrl(caseData.getTranslatedSDODocument());
            case BOTH -> binaryUrl(bilingualForCurrentPair(
                caseData.getSystemGeneratedCaseDocuments(),
                SDO_BILINGUAL_DOCUMENT,
                caseData.getSDODocument(),
                caseData.getTranslatedSDODocument()
            ));
        };
    }

    public Optional<String> resolveFinalOrderDocumentUrl(CaseData caseData, boolean isClaimant, boolean welshEnabled) {
        Language language = LanguageUtils.determineLanguageForBulkPrint(caseData, isClaimant, welshEnabled);
        return switch (language) {
            case ENGLISH -> binaryUrl(latestFinalOrderOfType(caseData, JUDGE_FINAL_ORDER));
            case WELSH -> binaryUrl(latestFinalOrderOfType(caseData, FINAL_ORDER_TRANSLATED_DOCUMENT));
            case BOTH -> binaryUrl(bilingualForCurrentPair(
                caseData.getFinalOrderDocumentCollection(),
                FINAL_ORDER_BILINGUAL_DOCUMENT,
                latestFinalOrderOfType(caseData, JUDGE_FINAL_ORDER),
                latestFinalOrderOfType(caseData, FINAL_ORDER_TRANSLATED_DOCUMENT)
            ));
        };
    }

    public Optional<String> resolveHearingNoticeDocumentUrl(CaseData caseData, boolean isClaimant, boolean welshEnabled) {
        Language language = LanguageUtils.determineLanguageForBulkPrint(caseData, isClaimant, welshEnabled);
        return switch (language) {
            case ENGLISH -> binaryUrl(caseData.getHearingFormDocument());
            case WELSH -> binaryUrl(caseData.getTranslatedHearingNoticeDocument());
            case BOTH -> binaryUrl(bilingualForCurrentPair(
                caseData.getHearingDocuments(),
                HEARING_NOTICE_BILINGUAL_DOCUMENT,
                caseData.getHearingFormDocument(),
                caseData.getTranslatedHearingNoticeDocument()
            ));
        };
    }

    /**
     * When at least one party prefers BOTH, stitch EN then CY SDO into a bilingual document
     * and append it to systemGeneratedCaseDocuments (unless a stitch for this EN+CY pair exists).
     */
    public void stitchSdoIfRequired(CaseData caseData, String authorisation) {
        if (!anyPartyPrefersBoth(caseData)) {
            return;
        }
        Optional<Element<CaseDocument>> english = caseData.getSDODocument();
        Optional<Element<CaseDocument>> welsh = caseData.getTranslatedSDODocument();
        if (english.isEmpty() || welsh.isEmpty()) {
            return;
        }
        if (bilingualForCurrentPair(
            caseData.getSystemGeneratedCaseDocuments(),
            SDO_BILINGUAL_DOCUMENT,
            english,
            welsh
        ).isPresent()) {
            return;
        }
        CaseDocument stitched = stitch(
            english.get().getValue(),
            welsh.get().getValue(),
            caseData,
            authorisation,
            SDO_BILINGUAL_DOCUMENT,
            "Bilingual_SDO.pdf"
        );
        List<Element<CaseDocument>> docs = nonNull(caseData.getSystemGeneratedCaseDocuments())
            ? new ArrayList<>(caseData.getSystemGeneratedCaseDocuments())
            : new ArrayList<>();
        docs.add(element(stitched));
        caseData.setSystemGeneratedCaseDocuments(docs);
    }

    /**
     * When at least one party prefers BOTH, stitch EN then CY final order into a bilingual document
     * and append it to finalOrderDocumentCollection (unless a stitch for this EN+CY pair exists).
     */
    public void stitchFinalOrderIfRequired(CaseData caseData, String authorisation) {
        if (!anyPartyPrefersBoth(caseData)) {
            return;
        }
        Optional<Element<CaseDocument>> english = latestFinalOrderOfType(caseData, JUDGE_FINAL_ORDER);
        Optional<Element<CaseDocument>> welsh = latestFinalOrderOfType(caseData, FINAL_ORDER_TRANSLATED_DOCUMENT);
        if (english.isEmpty() || welsh.isEmpty()) {
            return;
        }
        if (bilingualForCurrentPair(
            caseData.getFinalOrderDocumentCollection(),
            FINAL_ORDER_BILINGUAL_DOCUMENT,
            english,
            welsh
        ).isPresent()) {
            return;
        }
        CaseDocument stitched = stitch(
            english.get().getValue(),
            welsh.get().getValue(),
            caseData,
            authorisation,
            FINAL_ORDER_BILINGUAL_DOCUMENT,
            "Bilingual_Final_Order.pdf"
        );
        List<Element<CaseDocument>> docs = nonNull(caseData.getFinalOrderDocumentCollection())
            ? new ArrayList<>(caseData.getFinalOrderDocumentCollection())
            : new ArrayList<>();
        docs.add(element(stitched));
        caseData.setFinalOrderDocumentCollection(docs);
    }

    /**
     * When at least one party prefers BOTH, stitch EN then CY hearing notice into a bilingual document
     * and append it to hearingDocuments (unless a stitch for this EN+CY pair exists).
     */
    public void stitchHearingNoticeIfRequired(CaseData caseData, String authorisation) {
        if (!anyPartyPrefersBoth(caseData)) {
            return;
        }
        Optional<Element<CaseDocument>> english = caseData.getHearingFormDocument();
        Optional<Element<CaseDocument>> welsh = caseData.getTranslatedHearingNoticeDocument();
        if (english.isEmpty() || welsh.isEmpty()) {
            return;
        }
        if (bilingualForCurrentPair(
            caseData.getHearingDocuments(),
            HEARING_NOTICE_BILINGUAL_DOCUMENT,
            english,
            welsh
        ).isPresent()) {
            return;
        }
        CaseDocument stitched = stitch(
            english.get().getValue(),
            welsh.get().getValue(),
            caseData,
            authorisation,
            HEARING_NOTICE_BILINGUAL_DOCUMENT,
            "Bilingual_Hearing_Notice.pdf"
        );
        List<Element<CaseDocument>> docs = nonNull(caseData.getHearingDocuments())
            ? new ArrayList<>(caseData.getHearingDocuments())
            : new ArrayList<>();
        docs.add(element(stitched));
        caseData.setHearingDocuments(docs);
    }

    private CaseDocument stitch(CaseDocument english,
                                CaseDocument welsh,
                                CaseData caseData,
                                String authorisation,
                                DocumentType documentType,
                                String documentName) {
        List<DocumentMetaData> metaData = new ArrayList<>();
        metaData.add(new DocumentMetaData(english.getDocumentLink(), ENGLISH_LABEL, LocalDate.now().toString()));
        metaData.add(new DocumentMetaData(welsh.getDocumentLink(), WELSH_LABEL, LocalDate.now().toString()));
        log.info("Stitching bilingual {} for case {}", documentType, caseData.getCcdCaseReference());
        CaseDocument stitched = civilStitchService.generateStitchedCaseDocument(
            metaData,
            documentName,
            caseData.getCcdCaseReference(),
            documentType,
            authorisation
        );
        stitched.setDocumentName(taggedDocumentName(documentName, english, welsh));
        return stitched;
    }

    private Optional<Element<CaseDocument>> bilingualForCurrentPair(
        List<Element<CaseDocument>> collection,
        DocumentType bilingualType,
        Optional<Element<CaseDocument>> english,
        Optional<Element<CaseDocument>> welsh
    ) {
        if (english.isEmpty() || welsh.isEmpty() || collection == null) {
            return Optional.empty();
        }
        CaseDocument en = english.get().getValue();
        CaseDocument cy = welsh.get().getValue();
        return collection.stream()
            .filter(doc -> doc.getValue() != null && bilingualType.equals(doc.getValue().getDocumentType()))
            .filter(doc -> matchesSourcePair(doc.getValue(), en, cy))
            .max(Comparator.comparing(doc -> doc.getValue().getCreatedDatetime()));
    }

    public static String taggedDocumentName(String baseFileName, CaseDocument english, CaseDocument welsh) {
        String enId = documentId(english);
        String cyId = documentId(welsh);
        String stem = baseFileName.endsWith(".pdf")
            ? baseFileName.substring(0, baseFileName.length() - 4)
            : baseFileName;
        return stem + SOURCE_PAIR_MARKER + enId + SOURCE_PAIR_CY + cyId + ".pdf";
    }

    static boolean matchesSourcePair(CaseDocument bilingual, CaseDocument english, CaseDocument welsh) {
        String name = bilingual.getDocumentName();
        if (name == null) {
            return false;
        }
        String expected = SOURCE_PAIR_MARKER + documentId(english) + SOURCE_PAIR_CY + documentId(welsh);
        return name.contains(expected);
    }

    static String documentId(CaseDocument document) {
        if (document == null || document.getDocumentLink() == null
            || document.getDocumentLink().getDocumentBinaryUrl() == null) {
            return "";
        }
        String binaryUrl = document.getDocumentLink().getDocumentBinaryUrl();
        int documentsIdx = binaryUrl.indexOf(DOCUMENTS_PATH);
        if (documentsIdx >= 0) {
            String after = binaryUrl.substring(documentsIdx + DOCUMENTS_PATH.length());
            int slash = after.indexOf('/');
            return slash >= 0 ? after.substring(0, slash) : after;
        }
        return binaryUrl;
    }

    private boolean anyPartyPrefersBoth(CaseData caseData) {
        return LanguageUtils.determineLanguageForBulkPrint(caseData, true, true) == Language.BOTH
            || LanguageUtils.determineLanguageForBulkPrint(caseData, false, true) == Language.BOTH;
    }

    private Optional<String> binaryUrl(Optional<Element<CaseDocument>> document) {
        return document.map(doc -> doc.getValue().getDocumentLink().getDocumentBinaryUrl());
    }

    private Optional<Element<CaseDocument>> latestFinalOrderOfType(CaseData caseData, DocumentType documentType) {
        if (caseData.getFinalOrderDocumentCollection() == null) {
            return Optional.empty();
        }
        return caseData.getFinalOrderDocumentCollection().stream()
            .filter(doc -> doc.getValue() != null && documentType.equals(doc.getValue().getDocumentType()))
            .max(Comparator.comparing(doc -> doc.getValue().getCreatedDatetime()));
    }
}
