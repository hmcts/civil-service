package uk.gov.hmcts.reform.dashboard.services;

import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.reform.dashboard.exceptions.DraftDefendantResponseAlreadyExistsException;
import uk.gov.hmcts.reform.dashboard.exceptions.DraftDefendantResponseNotFoundException;
import uk.gov.hmcts.reform.draftstore.DraftType;
import uk.gov.hmcts.reform.draftstore.entities.DraftStoreEntity;
import uk.gov.hmcts.reform.draftstore.services.DraftStoreService;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class DraftDefendantResponseService {

    private static final DraftType DRAFT_TYPE = DraftType.DRAFT_DEFENDANT_RESPONSE;
    private static final String RESPONSE_USER_CASE_INDEX = "uq_draft_store_response_user_case";

    private final DraftStoreService draftStoreService;

    public DraftDefendantResponseService(DraftStoreService draftStoreService) {
        this.draftStoreService = draftStoreService;
    }

    public DraftStoreEntity createDraftResponse(String userId, String caseId, Map<String, Object> payload) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
        String normalisedCaseId = normaliseCaseId(caseId);
        if (normalisedCaseId == null) {
            throw new IllegalArgumentException("caseId must not be blank");
        }

        Optional<DraftStoreEntity> existingDraft =
            draftStoreService.getDraftForCase(userId, normalisedCaseId, DRAFT_TYPE);
        if (existingDraft.isPresent()) {
            DraftStoreEntity draft = existingDraft.get();
            if (isActive(draft, OffsetDateTime.now(ZoneOffset.UTC))) {
                throw new DraftDefendantResponseAlreadyExistsException();
            }
            draftStoreService.deleteDraftAndFlush(draft);
        }

        try {
            return draftStoreService.createDraft(userId, normalisedCaseId, payload, DRAFT_TYPE);
        } catch (DataIntegrityViolationException ex) {
            if (isResponseUserCaseConflict(ex)) {
                // A concurrent request created the draft for this case first
                throw new DraftDefendantResponseAlreadyExistsException(ex);
            }
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public Optional<DraftStoreEntity> getDraftResponse(UUID draftId, String userId) {
        return draftStoreService.getDraft(draftId, userId, DRAFT_TYPE);
    }

    @Transactional(readOnly = true)
    public Optional<DraftStoreEntity> getDraftResponseForCase(String userId, String caseId) {
        String normalisedCaseId = normaliseCaseId(caseId);
        if (normalisedCaseId == null) {
            return Optional.empty();
        }
        return draftStoreService.getActiveDraftForCase(userId, normalisedCaseId, DRAFT_TYPE);
    }

    public DraftStoreEntity updateResponseDraft(UUID draftId, String userId, Map<String, Object> payload) {
        // caseId is not updatable — moving a draft onto another case would hit
        // uq_draft_store_response_user_case and surface as a 500.
        return draftStoreService.updateDraft(draftId, userId, null, payload, DRAFT_TYPE)
            .orElseThrow(() -> new DraftDefendantResponseNotFoundException(draftId));
    }

    public void deleteDraftResponse(UUID draftId, String userId) {
        if (!draftStoreService.deleteDraft(draftId, userId, DRAFT_TYPE)) {
            throw new DraftDefendantResponseNotFoundException(draftId);
        }
    }

    private static String normaliseCaseId(String caseId) {
        return StringUtils.trimToNull(caseId);
    }

    private static boolean isActive(DraftStoreEntity draft, OffsetDateTime now) {
        return draft.getExpiresAt().isAfter(now);
    }

    private static boolean isResponseUserCaseConflict(DataIntegrityViolationException ex) {
        for (Throwable current = ex; current != null; current = current.getCause()) {
            String message = current.getMessage();
            if (message != null && message.contains(RESPONSE_USER_CASE_INDEX)) {
                return true;
            }
        }
        return false;
    }
}
