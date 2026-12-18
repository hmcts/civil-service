package uk.gov.hmcts.reform.draftstore.services;

import jakarta.persistence.EntityManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.reform.draftstore.DraftType;
import uk.gov.hmcts.reform.draftstore.entities.DraftStoreEntity;
import uk.gov.hmcts.reform.draftstore.repositories.DraftStoreRepository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@Slf4j
public class DraftStoreTransactionService {

    private static final String DRAFT_ID_NOT_NULL = "draftId must not be null";
    private static final String USER_ID_NOT_NULL = "userId must not be null";
    private static final String DRAFT_TYPE_NOT_NULL = "draftType must not be null";
    private static final String UPDATED_AT_NOT_NULL = "updatedAt must not be null";

    private final DraftStoreRepository draftStoreRepository;
    private final EntityManager entityManager;

    public DraftStoreTransactionService(DraftStoreRepository draftStoreRepository,
                                        EntityManager entityManager) {
        this.draftStoreRepository = draftStoreRepository;
        this.entityManager = entityManager;
    }

    /**
     * Inserts the draft and flushes in a new, independent transaction so that a unique-constraint
     * violation from a concurrent request surfaces here as a {@code DataIntegrityViolationException}
     * and only rolls back this transaction, leaving the caller free to re-read the winning draft.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public DraftStoreEntity saveInNewTransaction(DraftStoreEntity draft) {
        Objects.requireNonNull(draft, "draft must not be null");
        entityManager.joinTransaction();
        log.info("Creating draft type={} draftId={}", draft.getDraftType(), draft.getId());
        return draftStoreRepository.saveAndFlush(draft);
    }

    /**
     * Soft-deletes the draft in its own transaction. Used when an expired blank draft is replaced.
     * The persistence context is cleared so the session cache cannot serve or overwrite the deleted row.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void deleteInNewTransaction(DraftStoreEntity draft) {
        Objects.requireNonNull(draft, "draft must not be null");
        entityManager.joinTransaction();
        log.info("Soft-deleting draft type={} draftId={}", draft.getDraftType(), draft.getId());
        softDelete(draft.getId(), draft.getUserId(), draft.getDraftType());
    }

    /**
     * Soft-deletes one draft. Returns the number of rows marked deleted (1, or 0 when it is already
     * deleted or not owned by this user). Does not remove the row.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public long deleteByIdInNewTransaction(UUID draftId, String userId, DraftType draftType) {
        Objects.requireNonNull(draftId, DRAFT_ID_NOT_NULL);
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        entityManager.joinTransaction();
        log.info("Soft-deleting draft type={} draftId={} with userId={}", draftType, draftId, userId);
        return softDelete(draftId, userId, draftType);
    }

    private int softDelete(UUID draftId, String userId, DraftType draftType) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        int updated = draftStoreRepository.softDeleteByIdAndUserIdAndDraftType(
            draftId,
            userId,
            draftType,
            now,
            now
        );
        // The bulk update clears the context as well. Clear again so this transaction cannot flush a
        // managed copy that still has deleted_at null back over the row.
        entityManager.clear();
        return updated;
    }

    /**
     * Removes the row. Returns 1 when a matching draft was deleted, or 0 when none matched.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public long hardDeleteByIdInNewTransaction(UUID draftId, String userId, DraftType draftType) {
        Objects.requireNonNull(draftId, DRAFT_ID_NOT_NULL);
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        entityManager.joinTransaction();
        log.info("Hard-deleting draft type={} draftId={}", draftType, draftId);
        int deleted = draftStoreRepository.hardDeleteByIdAndUserIdAndDraftType(draftId, userId, draftType);
        entityManager.clear();
        return deleted;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int deleteByIdsInNewTransaction(List<UUID> draftIds) {
        Objects.requireNonNull(draftIds, "draftIds must not be null");
        if (draftIds.isEmpty()) {
            return 0;
        }
        entityManager.joinTransaction();
        int deleted = draftStoreRepository.deleteByIds(draftIds);
        log.info("Purged {} expired drafts", deleted);
        return deleted;
    }

    /**
     * Atomically claims a blank draft for the given submission ID. Returns 1 when this caller
     * won the claim and may proceed to CCD create; 0 when another submission already claimed
     * or the draft is already linked.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int claimSubmissionInNewTransaction(UUID draftId,
                                               String userId,
                                               DraftType draftType,
                                               String submissionId,
                                               OffsetDateTime updatedAt) {
        Objects.requireNonNull(draftId, DRAFT_ID_NOT_NULL);
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        Objects.requireNonNull(submissionId, "submissionId must not be null");
        Objects.requireNonNull(updatedAt, UPDATED_AT_NOT_NULL);
        entityManager.joinTransaction();
        log.info("Claiming submission for draft type={} draftId={}", draftType, draftId);
        return draftStoreRepository.claimSubmission(draftId, userId, draftType, submissionId, updatedAt);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int linkCaseIdInNewTransaction(UUID draftId,
                                          String userId,
                                          DraftType draftType,
                                          String caseId,
                                          OffsetDateTime updatedAt) {
        Objects.requireNonNull(draftId, DRAFT_ID_NOT_NULL);
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        Objects.requireNonNull(caseId, "caseId must not be null");
        Objects.requireNonNull(updatedAt, UPDATED_AT_NOT_NULL);
        entityManager.joinTransaction();
        log.info("Linking caseId for draft type={} draftId={} caseId={}", draftType, draftId, caseId);
        return draftStoreRepository.linkCaseId(draftId, userId, draftType, caseId, updatedAt);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int releaseSubmissionInNewTransaction(UUID draftId,
                                                 String userId,
                                                 DraftType draftType,
                                                 OffsetDateTime updatedAt) {
        Objects.requireNonNull(draftId, DRAFT_ID_NOT_NULL);
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        Objects.requireNonNull(updatedAt, UPDATED_AT_NOT_NULL);
        entityManager.joinTransaction();
        log.info("Releasing submission claim for draft type={} draftId={}", draftType, draftId);
        return draftStoreRepository.releaseSubmission(draftId, userId, draftType, updatedAt);
    }
}
