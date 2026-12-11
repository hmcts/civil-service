package uk.gov.hmcts.reform.draftstore.repositories;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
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

    List<DraftStoreEntity> findByUserIdAndDraftType(String userId, DraftType draftType);

    Optional<DraftStoreEntity> findByUserIdAndDraftTypeAndCaseIdIsNull(String userId, DraftType draftType);

    Optional<DraftStoreEntity> findByUserIdAndDraftTypeAndCaseIdIsNullAndExpiresAtAfter(
        String userId,
        DraftType draftType,
        OffsetDateTime now
    );

    Optional<DraftStoreEntity> findByUserIdAndDraftTypeAndCaseIdAndExpiresAtAfter(
        String userId,
        DraftType draftType,
        String caseId,
        OffsetDateTime now
    );

    Optional<DraftStoreEntity> findByUserIdAndDraftTypeAndCaseId(
        String userId,
        DraftType draftType,
        String caseId
    );

    List<DraftStoreEntity> findAllByUserIdAndDraftTypeAndCaseIdAndExpiresAtAfter(
        String userId,
        DraftType draftType,
        String caseId,
        OffsetDateTime now
    );

    Optional<DraftStoreEntity> findByUserIdAndDraftTypeAndApplicationId(
        String userId,
        DraftType draftType,
        String applicationId
    );

    Optional<DraftStoreEntity> findByUserIdAndDraftTypeAndApplicationIdAndExpiresAtAfter(
        String userId,
        DraftType draftType,
        String applicationId,
        OffsetDateTime now
    );

    List<DraftStoreEntity> findAllByUserIdAndDraftTypeAndExpiresAtAfter(
        String userId,
        DraftType draftType,
        OffsetDateTime now
    );

    Optional<DraftStoreEntity> findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
        UUID id,
        String userId,
        DraftType draftType,
        OffsetDateTime now
    );

    Optional<DraftStoreEntity> findBySubmissionIdAndUserIdAndDraftTypeAndExpiresAtAfter(
        String submissionId,
        String userId,
        DraftType draftType,
        OffsetDateTime now
    );

    long deleteByIdAndUserIdAndDraftType(UUID id, String userId, DraftType draftType);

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
        """)
    int releaseSubmission(
        @Param("id") UUID id,
        @Param("userId") String userId,
        @Param("draftType") DraftType draftType,
        @Param("updatedAt") OffsetDateTime updatedAt
    );
}
