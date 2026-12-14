package uk.gov.hmcts.reform.draftstore.repositories;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import uk.gov.hmcts.reform.draftstore.DraftType;
import uk.gov.hmcts.reform.draftstore.entities.DraftStoreEntity;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface DraftStoreRepository extends JpaRepository<DraftStoreEntity, UUID> {

    @Query("""
        SELECT d FROM DraftStoreEntity d
        WHERE d.userId = :userId
          AND d.draftType = :draftType
          AND d.deletedAt IS NULL
        """)
    List<DraftStoreEntity> findByUserIdAndDraftType(
        @Param("userId") String userId,
        @Param("draftType") DraftType draftType
    );

    @Query("""
        SELECT d FROM DraftStoreEntity d
        WHERE d.userId = :userId
          AND d.draftType = :draftType
          AND d.caseId IS NULL
          AND d.deletedAt IS NULL
        """)
    Optional<DraftStoreEntity> findByUserIdAndDraftTypeAndCaseIdIsNull(
        @Param("userId") String userId,
        @Param("draftType") DraftType draftType
    );

    @Query("""
        SELECT d FROM DraftStoreEntity d
        WHERE d.userId = :userId
          AND d.draftType = :draftType
          AND d.caseId IS NULL
          AND d.expiresAt > :now
          AND d.deletedAt IS NULL
        """)
    Optional<DraftStoreEntity> findByUserIdAndDraftTypeAndCaseIdIsNullAndExpiresAtAfter(
        @Param("userId") String userId,
        @Param("draftType") DraftType draftType,
        @Param("now") OffsetDateTime now
    );

    @Query("""
        SELECT d FROM DraftStoreEntity d
        WHERE d.userId = :userId
          AND d.draftType = :draftType
          AND d.caseId = :caseId
          AND d.expiresAt > :now
          AND d.deletedAt IS NULL
        """)
    Optional<DraftStoreEntity> findByUserIdAndDraftTypeAndCaseIdAndExpiresAtAfter(
        @Param("userId") String userId,
        @Param("draftType") DraftType draftType,
        @Param("caseId") String caseId,
        @Param("now") OffsetDateTime now
    );

    @Query("""
        SELECT d FROM DraftStoreEntity d
        WHERE d.id = :id
          AND d.userId = :userId
          AND d.draftType = :draftType
          AND d.expiresAt > :now
          AND d.deletedAt IS NULL
        """)
    Optional<DraftStoreEntity> findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
        @Param("id") UUID id,
        @Param("userId") String userId,
        @Param("draftType") DraftType draftType,
        @Param("now") OffsetDateTime now
    );

    /**
     * Locks the active draft for the caller's transaction. A soft delete that commits first matches no row,
     * so the caller does not write over {@code deleted_at}. A delete that arrives later waits for this lock.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT d FROM DraftStoreEntity d
        WHERE d.id = :id
          AND d.userId = :userId
          AND d.draftType = :draftType
          AND d.expiresAt > :now
          AND d.deletedAt IS NULL
        """)
    Optional<DraftStoreEntity> findActiveByIdForUpdate(
        @Param("id") UUID id,
        @Param("userId") String userId,
        @Param("draftType") DraftType draftType,
        @Param("now") OffsetDateTime now
    );

    @Query("""
        SELECT d FROM DraftStoreEntity d
        WHERE d.submissionId = :submissionId
          AND d.userId = :userId
          AND d.draftType = :draftType
          AND d.expiresAt > :now
          AND d.deletedAt IS NULL
        """)
    Optional<DraftStoreEntity> findBySubmissionIdAndUserIdAndDraftTypeAndExpiresAtAfter(
        @Param("submissionId") String submissionId,
        @Param("userId") String userId,
        @Param("draftType") DraftType draftType,
        @Param("now") OffsetDateTime now
    );

    /**
     * Marks the draft deleted without removing the row. Clears the persistence context so a managed
     * copy is not flushed back over {@code deleted_at}. Already-deleted rows are left unchanged.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE DraftStoreEntity d
        SET d.deletedAt = :deletedAt, d.updatedAt = :updatedAt
        WHERE d.id = :id
          AND d.userId = :userId
          AND d.draftType = :draftType
          AND d.deletedAt IS NULL
        """)
    int softDeleteByIdAndUserIdAndDraftType(
        @Param("id") UUID id,
        @Param("userId") String userId,
        @Param("draftType") DraftType draftType,
        @Param("deletedAt") OffsetDateTime deletedAt,
        @Param("updatedAt") OffsetDateTime updatedAt
    );

    /**
     * Removes the row. Used by the migration task, which has to be able to drop a draft and its payload
     * immediately rather than wait for {@code expires_at}.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        DELETE FROM DraftStoreEntity d
        WHERE d.id = :id
          AND d.userId = :userId
          AND d.draftType = :draftType
        """)
    int hardDeleteByIdAndUserIdAndDraftType(
        @Param("id") UUID id,
        @Param("userId") String userId,
        @Param("draftType") DraftType draftType
    );

    /**
     * Drafts past {@code expires_at}, including soft-deleted ones. The expired-draft scheduler
     * hard-deletes these. That purge is what removes a soft-deleted row.
     */
    @Query("SELECT d.id FROM DraftStoreEntity d WHERE d.expiresAt < :now ORDER BY d.id ASC")
    List<UUID> findExpiredIds(@Param("now") OffsetDateTime now, Pageable pageable);

    @Modifying
    @Query("DELETE FROM DraftStoreEntity d WHERE d.id IN :ids")
    int deleteByIds(@Param("ids") List<UUID> ids);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE DraftStoreEntity d
        SET d.expiresAt = :expiresAt, d.updatedAt = :updatedAt
        WHERE d.id = :id AND d.userId = :userId AND d.draftType = :draftType
          AND d.deletedAt IS NULL
        """)
    int updateExpiresAt(
        @Param("id") UUID id,
        @Param("userId") String userId,
        @Param("draftType") DraftType draftType,
        @Param("expiresAt") OffsetDateTime expiresAt,
        @Param("updatedAt") OffsetDateTime updatedAt
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE DraftStoreEntity d
        SET d.submissionId = :submissionId, d.updatedAt = :updatedAt
        WHERE d.id = :id
          AND d.userId = :userId
          AND d.draftType = :draftType
          AND d.caseId IS NULL
          AND d.submissionId IS NULL
          AND d.deletedAt IS NULL
        """)
    int claimSubmission(
        @Param("id") UUID id,
        @Param("userId") String userId,
        @Param("draftType") DraftType draftType,
        @Param("submissionId") String submissionId,
        @Param("updatedAt") OffsetDateTime updatedAt
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE DraftStoreEntity d
        SET d.caseId = :caseId, d.updatedAt = :updatedAt
        WHERE d.id = :id
          AND d.userId = :userId
          AND d.draftType = :draftType
          AND d.caseId IS NULL
          AND d.deletedAt IS NULL
        """)
    int linkCaseId(
        @Param("id") UUID id,
        @Param("userId") String userId,
        @Param("draftType") DraftType draftType,
        @Param("caseId") String caseId,
        @Param("updatedAt") OffsetDateTime updatedAt
    );

    /**
     * Links the draft to the case in the caller's transaction unless it is linked to a different case. A draft
     * already linked to this case matches too, so a request that loses a race to link the same case still
     * succeeds. It leaves the persistence context alone, because the caller goes on to update the draft it
     * loaded.
     */
    @Modifying
    @Query("""
        UPDATE DraftStoreEntity d
        SET d.caseId = :caseId
        WHERE d.id = :id
          AND d.userId = :userId
          AND d.draftType = :draftType
          AND d.deletedAt IS NULL
          AND (d.caseId IS NULL OR d.caseId = :caseId)
        """)
    int linkCaseIdUnlessLinkedElsewhere(
        @Param("id") UUID id,
        @Param("userId") String userId,
        @Param("draftType") DraftType draftType,
        @Param("caseId") String caseId
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE DraftStoreEntity d
        SET d.submissionId = null, d.updatedAt = :updatedAt
        WHERE d.id = :id
          AND d.userId = :userId
          AND d.draftType = :draftType
          AND d.caseId IS NULL
          AND d.submissionId IS NOT NULL
          AND d.deletedAt IS NULL
        """)
    int releaseSubmission(
        @Param("id") UUID id,
        @Param("userId") String userId,
        @Param("draftType") DraftType draftType,
        @Param("updatedAt") OffsetDateTime updatedAt
    );
}
