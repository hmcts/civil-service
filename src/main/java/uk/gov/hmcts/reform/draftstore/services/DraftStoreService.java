package uk.gov.hmcts.reform.draftstore.services;

import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import uk.gov.hmcts.reform.draftstore.DraftType;
import uk.gov.hmcts.reform.draftstore.entities.DraftStoreEntity;
import uk.gov.hmcts.reform.draftstore.repositories.DraftStoreRepository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Draft store operations. There is no class-level transaction.
 *
 * <p>Writes that must commit on their own (inserts that can lose a unique race, submission claims, case
 * links, releases, deletes) run in {@code REQUIRES_NEW} transactions in {@link DraftStoreTransactionService}.
 * The methods here that call them are not transactional: an outer transaction would hold one pooled
 * connection while the new transaction waited for a second, so a burst of such requests could use up the
 * pool. Only {@link #updateDraft} and {@link #applyPaymentRetention}, which read and then write the same
 * draft, run in a transaction of their own.
 */
@Service
@Slf4j
public class DraftStoreService {

    private static final String USER_ID_NOT_NULL = "userId must not be null";
    private static final String DRAFT_TYPE_NOT_NULL = "draftType must not be null";
    private static final String CASE_ID_NOT_NULL = "caseId must not be null";
    private static final String DRAFT_ID_NOT_NULL = "draftId must not be null";
    private static final String SUBMISSION_ID_NOT_NULL = "submissionId must not be null";
    private static final ZoneId EXPIRY_ZONE = ZoneId.of("Europe/London");
    private static final String USER_CASE_CONSTRAINT = "uq_draft_store_user_case";
    static final String TTL_DAYS_FIELD = "draftClaimCacheTtlDays";

    private final DraftStoreRepository draftStoreRepository;
    private final DraftStoreTransactionService draftStoreTransactionService;
    private DraftStoreService self;

    public DraftStoreService(DraftStoreRepository draftStoreRepository,
                             DraftStoreTransactionService draftStoreTransactionService) {
        this.draftStoreRepository = draftStoreRepository;
        this.draftStoreTransactionService = draftStoreTransactionService;
    }

    /**
     * Internal reads go through this proxy, so their read-only transaction applies. They join the
     * caller's transaction when there is one.
     */
    @Autowired
    public void setSelf(@Lazy DraftStoreService self) {
        this.self = self;
    }

    public DraftStoreEntity createDraft(String userId,
                                        String caseId,
                                        Map<String, Object> payload,
                                        DraftType draftType) {
        return createDraft(userId, caseId, null, payload, draftType);
    }

    public DraftStoreEntity createDraft(String userId,
                                        String caseId,
                                        String applicationId,
                                        Map<String, Object> payload,
                                        DraftType draftType) {
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        Map<String, Object> payloadCopy = copyPayload(payload);
        validatePayloadRetention(payloadCopy, draftType);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        long retentionDays = draftType.getRetentionDays();

        DraftStoreEntity draft = new DraftStoreEntity(
            UUID.randomUUID(),
            userId,
            caseId,
            draftType,
            payloadCopy,
            now,
            now,
            calculateExpiresAt(now, retentionDays),
            null,
            applicationId
        );
        return draftStoreTransactionService.saveInNewTransaction(draft);
    }

    @Transactional(readOnly = true)
    public Optional<DraftStoreEntity> getBlankDraft(String userId, DraftType draftType) {
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        return draftStoreRepository.findByUserIdAndDraftTypeAndCaseIdIsNull(userId, draftType);
    }

    @Transactional(readOnly = true)
    public Optional<DraftStoreEntity> getActiveBlankDraft(String userId, DraftType draftType) {
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        return draftStoreRepository.findByUserIdAndDraftTypeAndCaseIdIsNullAndExpiresAtAfter(
            userId,
            draftType,
            OffsetDateTime.now(ZoneOffset.UTC)
        );
    }

    @Transactional(readOnly = true)
    public Optional<DraftStoreEntity> getActiveDraftForCase(String userId, String caseId, DraftType draftType) {
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(caseId, CASE_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        return draftStoreRepository.findByUserIdAndDraftTypeAndCaseIdAndExpiresAtAfter(
            userId,
            draftType,
            caseId,
            OffsetDateTime.now(ZoneOffset.UTC)
        );
    }

    @Transactional(readOnly = true)
    public List<DraftStoreEntity> listActiveDraftsForCase(String userId, String caseId, DraftType draftType) {
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(caseId, CASE_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        return draftStoreRepository.findAllByUserIdAndDraftTypeAndCaseIdAndExpiresAtAfter(
            userId,
            draftType,
            caseId,
            OffsetDateTime.now(ZoneOffset.UTC)
        );
    }

    @Transactional(readOnly = true)
    public Optional<DraftStoreEntity> getActiveDraftForApplication(String userId,
                                                                   String applicationId,
                                                                   DraftType draftType) {
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(applicationId, "applicationId must not be null");
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        return draftStoreRepository.findByUserIdAndDraftTypeAndApplicationIdAndExpiresAtAfter(
            userId,
            draftType,
            applicationId,
            OffsetDateTime.now(ZoneOffset.UTC)
        );
    }

    @Transactional(readOnly = true)
    public Optional<DraftStoreEntity> getDraftForCase(String userId, String caseId, DraftType draftType) {
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(caseId, CASE_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        return draftStoreRepository.findByUserIdAndDraftTypeAndCaseId(userId, draftType, caseId);
    }

    @Transactional(readOnly = true)
    public Optional<DraftStoreEntity> getDraftForApplication(String userId, String applicationId, DraftType draftType) {
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(applicationId, "applicationId must not be null");
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        return draftStoreRepository.findByUserIdAndDraftTypeAndApplicationId(userId, draftType, applicationId);
    }

    @Transactional(readOnly = true)
    public List<DraftStoreEntity> listActiveDraftsForUser(String userId, DraftType draftType) {
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        return draftStoreRepository.findAllByUserIdAndDraftTypeAndExpiresAtAfter(
            userId,
            draftType,
            OffsetDateTime.now(ZoneOffset.UTC)
        );
    }

    @Transactional(readOnly = true)
    public Optional<DraftStoreEntity> getDraft(UUID draftId, String userId, DraftType draftType) {
        Objects.requireNonNull(draftId, DRAFT_ID_NOT_NULL);
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        return draftStoreRepository.findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
            draftId,
            userId,
            draftType,
            OffsetDateTime.now(ZoneOffset.UTC)
        );
    }

    @Transactional(readOnly = true)
    public Optional<DraftStoreEntity> getDraftBySubmissionId(String submissionId,
                                                             String userId,
                                                             DraftType draftType) {
        Objects.requireNonNull(submissionId, SUBMISSION_ID_NOT_NULL);
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        return draftStoreRepository.findBySubmissionIdAndUserIdAndDraftTypeAndExpiresAtAfter(
            submissionId,
            userId,
            draftType,
            OffsetDateTime.now(ZoneOffset.UTC)
        );
    }

    /**
     * Reads and updates the draft in one transaction, which holds the draft's row lock until it commits.
     * Do not call this and a {@code DraftStoreTransactionService} write on the same draft in one
     * transaction: the {@code REQUIRES_NEW} write would wait for that lock forever.
     */
    @Transactional
    public Optional<DraftStoreEntity> updateDraft(UUID draftId,
                                                  String userId,
                                                  String caseId,
                                                  Map<String, Object> payload,
                                                  DraftType draftType) {
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        return self.getDraft(draftId, userId, draftType)
            .map(existingDraft -> {
                validatePayloadRetention(payload, draftType);
                return applyDraftUpdate(existingDraft, caseId, payload);
            });
    }

    public Optional<DraftStoreEntity> linkCaseId(UUID draftId, String userId, String caseId, DraftType draftType) {
        Objects.requireNonNull(draftId, DRAFT_ID_NOT_NULL);
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(caseId, CASE_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        int linked = draftStoreTransactionService.linkCaseIdInNewTransaction(
            draftId,
            userId,
            draftType,
            caseId,
            OffsetDateTime.now(ZoneOffset.UTC)
        );
        if (linked == 0) {
            return Optional.empty();
        }
        return self.getDraft(draftId, userId, draftType);
    }

    /**
     * Links the draft reserved for {@code submissionId} to the created CCD case.
     * Exact match on submission id and user so a delayed callback cannot attach a newer draft.
     */
    public Optional<DraftStoreEntity> linkDraftBySubmissionId(String userId,
                                                              String caseId,
                                                              String submissionId,
                                                              DraftType draftType) {
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(caseId, CASE_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        if (submissionId == null || submissionId.isBlank()) {
            return Optional.empty();
        }

        Optional<DraftStoreEntity> claimed = self.getDraftBySubmissionId(submissionId, userId, draftType);
        if (claimed.isEmpty() || claimed.get().getCaseId() != null) {
            return Optional.empty();
        }
        DraftStoreEntity draft = claimed.get();
        log.info(
            "Linking claimed draftId={} submissionId={} to caseId={}",
            draft.getId(),
            draft.getSubmissionId(),
            caseId
        );
        return linkCaseId(draft.getId(), userId, caseId, draftType);
    }

    /**
     * Claims the draft for this submission before CCD create. Returns true only for the
     * caller that successfully set {@code submission_id} while {@code case_id} was still null.
     */
    public boolean claimSubmission(UUID draftId, String userId, String submissionId, DraftType draftType) {
        Objects.requireNonNull(draftId, DRAFT_ID_NOT_NULL);
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(submissionId, SUBMISSION_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        return draftStoreTransactionService.claimSubmissionInNewTransaction(
            draftId,
            userId,
            draftType,
            submissionId,
            OffsetDateTime.now(ZoneOffset.UTC)
        ) == 1;
    }

    public boolean releaseSubmission(UUID draftId, String userId, DraftType draftType) {
        Objects.requireNonNull(draftId, DRAFT_ID_NOT_NULL);
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        return draftStoreTransactionService.releaseSubmissionInNewTransaction(
            draftId,
            userId,
            draftType,
            OffsetDateTime.now(ZoneOffset.UTC)
        ) == 1;
    }

    /**
     * After a definitive CCD create failure, free the submission so retry can proceed.
     * Real drafts clear {@code submission_id}. Empty legacy Redis claim receipts are deleted so
     * they do not block the unique active-draft index on the next attempt.
     */
    public void releaseFailedSubmissionClaim(UUID draftId, String userId, DraftType draftType) {
        Objects.requireNonNull(draftId, DRAFT_ID_NOT_NULL);
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);

        Optional<DraftStoreEntity> draft = self.getDraft(draftId, userId, draftType);
        if (draft.isEmpty() || draft.get().getCaseId() != null) {
            return;
        }
        if (isLegacyClaimReceipt(draft.get())) {
            log.info("Deleting legacy claim receipt after failed CCD create draftId={}", draftId);
            deleteDraft(draftId, userId, draftType);
            return;
        }
        releaseSubmission(draftId, userId, draftType);
    }

    public Optional<DraftStoreEntity> claimLegacySubmission(String userId,
                                                            String submissionId,
                                                            DraftType draftType) {
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(submissionId, SUBMISSION_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        DraftStoreEntity claimRow = new DraftStoreEntity(
            UUID.randomUUID(),
            userId,
            null,
            draftType,
            new HashMap<>(),
            now,
            now,
            calculateExpiresAt(now, draftType.getRetentionDays()),
            submissionId,
            null
        );
        try {
            return Optional.of(draftStoreTransactionService.saveInNewTransaction(claimRow));
        } catch (DataIntegrityViolationException _) {
            return reuseBlankDraftForLegacySubmission(userId, submissionId, draftType)
                .or(() -> {
                    log.info(
                        "Lost legacy submission claim for userId={} submissionId={}",
                        userId,
                        submissionId
                    );
                    return Optional.empty();
                });
        }
    }

    private Optional<DraftStoreEntity> reuseBlankDraftForLegacySubmission(String userId,
                                                                          String submissionId,
                                                                          DraftType draftType) {
        Optional<DraftStoreEntity> blank = self.getBlankDraft(userId, draftType);
        if (blank.isEmpty() || blank.get().getCaseId() != null) {
            return Optional.empty();
        }
        UUID draftId = blank.get().getId();
        if (submissionId.equals(blank.get().getSubmissionId())) {
            return Optional.empty();
        }
        if (blank.get().getSubmissionId() != null) {
            return Optional.empty();
        }
        if (!claimSubmission(draftId, userId, submissionId, draftType)) {
            return Optional.empty();
        }
        log.info("Reused blank draft receipt draftId={} for legacy submissionId={}", draftId, submissionId);
        return self.getDraft(draftId, userId, draftType);
    }

    private static boolean isLegacyClaimReceipt(DraftStoreEntity draft) {
        Map<String, Object> payload = draft.getPayload();
        return payload == null || payload.isEmpty();
    }

    /**
     * Shortens the draft's expiry to the payment window with one targeted UPDATE of
     * {@code expires_at} and {@code updated_at}, in the caller's transaction. That UPDATE clears the
     * persistence context, so the loaded draft is detached and the values set on it for the response are
     * not written again. Changing the managed draft instead would flush every column on commit, including
     * a payload that a concurrent PUT may have replaced since it was read.
     */
    @Transactional
    public Optional<DraftStoreEntity> applyPaymentRetention(UUID draftId, String userId, DraftType draftType) {
        Objects.requireNonNull(draftId, DRAFT_ID_NOT_NULL);
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);

        return self.getDraft(draftId, userId, draftType).map(draft -> {
            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
            OffsetDateTime paymentExpiresAt = calculateExpiresAt(now, draftType.getPaymentRetentionDays());
            if (!paymentExpiresAt.isBefore(draft.getExpiresAt())) {
                return draft;
            }
            log.info("Updating expiresAt for draft type={} draftId={}", draftType, draftId);
            draftStoreRepository.updateExpiresAt(draftId, userId, draftType, paymentExpiresAt, now);
            draft.setExpiresAt(paymentExpiresAt);
            draft.setUpdatedAt(now);
            return draft;
        });
    }

    public boolean deleteDraft(UUID draftId, String userId, DraftType draftType) {
        Objects.requireNonNull(draftId, DRAFT_ID_NOT_NULL);
        Objects.requireNonNull(userId, USER_ID_NOT_NULL);
        Objects.requireNonNull(draftType, DRAFT_TYPE_NOT_NULL);
        log.info("Deleting draft type={} draftId={}", draftType, draftId);
        return draftStoreTransactionService.deleteByIdInNewTransaction(
            draftId,
            userId,
            draftType
        ) > 0;
    }

    public void deleteDraftAndFlush(DraftStoreEntity draft) {
        draftStoreTransactionService.deleteInNewTransaction(draft);
    }

    /**
     * Updates the draft in the caller's transaction, where {@code existingDraft} is already managed, so the
     * change is written with a single UPDATE. Saving it through {@code saveInNewTransaction} instead merged it
     * into a second persistence context (a SELECT and an UPDATE) and then the outer transaction flushed the
     * same dirty entity again: two SELECTs and two full-payload UPDATEs per save.
     */
    private DraftStoreEntity applyDraftUpdate(DraftStoreEntity existingDraft,
                                              String caseId,
                                              Map<String, Object> payload) {
        log.info("Updating draft type={} draftId={}", existingDraft.getDraftType(), existingDraft.getId());
        try {
            if (caseId != null) {
                linkToCase(existingDraft, caseId);
            }
            existingDraft.setPayload(copyPayload(payload));
            existingDraft.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
            return draftStoreRepository.saveAndFlush(existingDraft);
        } catch (DataIntegrityViolationException ex) {
            if (violates(ex, USER_CASE_CONSTRAINT)) {
                throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Another draft for this user is already linked to the case",
                    ex
                );
            }
            throw ex;
        }
    }

    /**
     * Callers send the case id on every save once the case exists, so the same id again is a no-op. A
     * draft already linked to one case is never moved to another: {@code linkCaseId} has the same rule.
     *
     * <p>A draft this request read as unlinked is linked by a conditional UPDATE, not by the entity's UPDATE.
     * Another request may have linked it since the read. The conditional UPDATE waits for that request's row
     * lock and then checks the case id it committed. It also matches no row if the draft was deleted since the
     * read, which returns 409 as well. Once it succeeds, this transaction holds the row lock until it commits,
     * so the entity's UPDATE writing the same case id again cannot overwrite another request's link.
     */
    private void linkToCase(DraftStoreEntity draft, String caseId) {
        if (caseId.equals(draft.getCaseId())) {
            return;
        }
        if (draft.getCaseId() != null || draftStoreRepository.linkCaseIdUnlessLinkedElsewhere(
            draft.getId(),
            draft.getUserId(),
            draft.getDraftType(),
            caseId
        ) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Draft is already linked to a different case");
        }
        draft.setCaseId(caseId);
    }

    private static boolean violates(DataIntegrityViolationException ex, String constraintName) {
        return ex.getCause() instanceof ConstraintViolationException violation
            && constraintName.equalsIgnoreCase(violation.getConstraintName());
    }

    private Map<String, Object> copyPayload(Map<String, Object> payload) {
        return new HashMap<>(Objects.requireNonNull(payload, "payload must not be null"));
    }

    private static void validatePayloadRetention(Map<String, Object> payload, DraftType draftType) {
        Objects.requireNonNull(payload, "payload must not be null");
        if (!payload.containsKey(TTL_DAYS_FIELD)) {
            return;
        }
        Object value = payload.get(TTL_DAYS_FIELD);
        Long ttlDays = parseTtlDays(value);
        long expectedDays = draftType.getRetentionDays();
        if (ttlDays == null || ttlDays != expectedDays) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                TTL_DAYS_FIELD + " must be " + expectedDays + " for draft type " + draftType
            );
        }
    }

    private static Long parseTtlDays(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException _) {
                return null;
            }
        }
        return null;
    }

    public static OffsetDateTime calculateExpiresAt(OffsetDateTime createdAt, long ttlDays) {
        LocalDate expiryDate = createdAt
            .atZoneSameInstant(EXPIRY_ZONE)
            .toLocalDate()
            .plusDays(ttlDays + 1);
        return expiryDate.atStartOfDay(EXPIRY_ZONE).toOffsetDateTime();
    }
}
