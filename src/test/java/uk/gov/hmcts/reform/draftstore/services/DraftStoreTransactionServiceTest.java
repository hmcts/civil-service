package uk.gov.hmcts.reform.draftstore.services;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import uk.gov.hmcts.reform.draftstore.DraftType;
import uk.gov.hmcts.reform.draftstore.entities.DraftStoreEntity;
import uk.gov.hmcts.reform.draftstore.repositories.DraftStoreRepository;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DraftStoreTransactionServiceTest {

    @Mock
    private DraftStoreRepository draftStoreRepository;

    @Mock
    private EntityManager entityManager;

    @InjectMocks
    private DraftStoreTransactionService draftStoreTransactionService;

    @Test
    void shouldJoinTransactionBeforeSaveAndFlush() {
        DraftStoreEntity draft = draft();
        when(draftStoreRepository.saveAndFlush(draft)).thenReturn(draft);

        DraftStoreEntity result = draftStoreTransactionService.saveInNewTransaction(draft);

        assertThat(result).isSameAs(draft);
        InOrder order = inOrder(entityManager, draftStoreRepository);
        order.verify(entityManager).joinTransaction();
        order.verify(draftStoreRepository).saveAndFlush(draft);
    }

    @Test
    void shouldPropagateUniqueViolationFromSave() {
        DraftStoreEntity draft = draft();
        DataIntegrityViolationException violation = new DataIntegrityViolationException("duplicate");
        when(draftStoreRepository.saveAndFlush(draft)).thenThrow(violation);

        assertThatThrownBy(() -> draftStoreTransactionService.saveInNewTransaction(draft))
            .isSameAs(violation);
    }

    @Test
    void shouldSoftDeleteAndClearPersistenceContextWhenDeletingEntity() {
        DraftStoreEntity draft = draft();
        when(draftStoreRepository.softDeleteByIdAndUserIdAndDraftType(
            eq(draft.getId()),
            eq(draft.getUserId()),
            eq(draft.getDraftType()),
            any(OffsetDateTime.class),
            any(OffsetDateTime.class)
        )).thenReturn(1);

        draftStoreTransactionService.deleteInNewTransaction(draft);

        InOrder order = inOrder(entityManager, draftStoreRepository);
        order.verify(entityManager).joinTransaction();
        order.verify(draftStoreRepository).softDeleteByIdAndUserIdAndDraftType(
            eq(draft.getId()),
            eq(draft.getUserId()),
            eq(draft.getDraftType()),
            any(OffsetDateTime.class),
            any(OffsetDateTime.class)
        );
        order.verify(entityManager).clear();
        verify(draftStoreRepository, never()).delete(any(DraftStoreEntity.class));
        verify(draftStoreRepository, never()).deleteByIds(any());
    }

    @Test
    void shouldSoftDeleteAndClearPersistenceContextWhenDeletingById() {
        UUID draftId = UUID.randomUUID();
        when(draftStoreRepository.softDeleteByIdAndUserIdAndDraftType(
            eq(draftId),
            eq("user"),
            eq(DraftType.DRAFT_CLAIM),
            any(OffsetDateTime.class),
            any(OffsetDateTime.class)
        )).thenReturn(1);

        long deleted = draftStoreTransactionService.deleteByIdInNewTransaction(
            draftId, "user", DraftType.DRAFT_CLAIM);

        assertThat(deleted).isEqualTo(1L);
        InOrder order = inOrder(entityManager, draftStoreRepository);
        order.verify(entityManager).joinTransaction();
        order.verify(draftStoreRepository).softDeleteByIdAndUserIdAndDraftType(
            eq(draftId),
            eq("user"),
            eq(DraftType.DRAFT_CLAIM),
            any(OffsetDateTime.class),
            any(OffsetDateTime.class)
        );
        order.verify(entityManager).clear();
        verify(draftStoreRepository, never()).delete(any(DraftStoreEntity.class));
    }

    @Test
    void shouldReturnZeroWhenDraftIsAlreadySoftDeleted() {
        UUID draftId = UUID.randomUUID();
        when(draftStoreRepository.softDeleteByIdAndUserIdAndDraftType(
            eq(draftId),
            eq("user"),
            eq(DraftType.DRAFT_CLAIM),
            any(OffsetDateTime.class),
            any(OffsetDateTime.class)
        )).thenReturn(0);

        long deleted = draftStoreTransactionService.deleteByIdInNewTransaction(
            draftId, "user", DraftType.DRAFT_CLAIM);

        assertThat(deleted).isZero();
        verify(entityManager).clear();
        verify(draftStoreRepository, never()).delete(any(DraftStoreEntity.class));
    }

    @Test
    void shouldHardDeleteRowAndClearPersistenceContext() {
        UUID draftId = UUID.randomUUID();
        when(draftStoreRepository.hardDeleteByIdAndUserIdAndDraftType(
            draftId, "user", DraftType.DRAFT_CLAIM))
            .thenReturn(1);

        long deleted = draftStoreTransactionService.hardDeleteByIdInNewTransaction(
            draftId, "user", DraftType.DRAFT_CLAIM);

        assertThat(deleted).isEqualTo(1L);
        InOrder order = inOrder(entityManager, draftStoreRepository);
        order.verify(entityManager).joinTransaction();
        order.verify(draftStoreRepository).hardDeleteByIdAndUserIdAndDraftType(
            draftId, "user", DraftType.DRAFT_CLAIM);
        order.verify(entityManager).clear();
        verify(draftStoreRepository, never()).softDeleteByIdAndUserIdAndDraftType(
            any(), any(), any(), any(), any());
    }

    @Test
    void shouldJoinTransactionBeforeBulkDeleteByIds() {
        List<UUID> draftIds = List.of(UUID.randomUUID(), UUID.randomUUID());
        when(draftStoreRepository.deleteByIds(draftIds)).thenReturn(2);

        int deleted = draftStoreTransactionService.deleteByIdsInNewTransaction(draftIds);

        assertThat(deleted).isEqualTo(2);
        InOrder order = inOrder(entityManager, draftStoreRepository);
        order.verify(entityManager).joinTransaction();
        order.verify(draftStoreRepository).deleteByIds(draftIds);
    }

    @Test
    void shouldSkipBulkDeleteWhenNoIds() {
        int deleted = draftStoreTransactionService.deleteByIdsInNewTransaction(List.of());

        assertThat(deleted).isZero();
        verifyNoInteractions(entityManager, draftStoreRepository);
    }

    @Test
    void shouldJoinTransactionBeforeClaimSubmission() {
        UUID draftId = UUID.randomUUID();
        OffsetDateTime updatedAt = OffsetDateTime.now();
        when(draftStoreRepository.claimSubmission(
            draftId, "user", DraftType.DRAFT_CLAIM, "submission-1", updatedAt))
            .thenReturn(1);

        int claimed = draftStoreTransactionService.claimSubmissionInNewTransaction(
            draftId, "user", DraftType.DRAFT_CLAIM, "submission-1", updatedAt);

        assertThat(claimed).isEqualTo(1);
        InOrder order = inOrder(entityManager, draftStoreRepository);
        order.verify(entityManager).joinTransaction();
        order.verify(draftStoreRepository).claimSubmission(
            draftId, "user", DraftType.DRAFT_CLAIM, "submission-1", updatedAt);
    }

    @Test
    void shouldJoinTransactionBeforeLinkCaseId() {
        UUID draftId = UUID.randomUUID();
        OffsetDateTime updatedAt = OffsetDateTime.now();
        when(draftStoreRepository.linkCaseId(
            draftId, "user", DraftType.DRAFT_CLAIM, "99", updatedAt))
            .thenReturn(1);

        int linked = draftStoreTransactionService.linkCaseIdInNewTransaction(
            draftId, "user", DraftType.DRAFT_CLAIM, "99", updatedAt);

        assertThat(linked).isEqualTo(1);
        InOrder order = inOrder(entityManager, draftStoreRepository);
        order.verify(entityManager).joinTransaction();
        order.verify(draftStoreRepository).linkCaseId(
            draftId, "user", DraftType.DRAFT_CLAIM, "99", updatedAt);
    }

    @Test
    void shouldJoinTransactionBeforeReleaseSubmission() {
        UUID draftId = UUID.randomUUID();
        OffsetDateTime updatedAt = OffsetDateTime.now();
        when(draftStoreRepository.releaseSubmission(
            draftId, "user", DraftType.DRAFT_CLAIM, updatedAt))
            .thenReturn(1);

        int released = draftStoreTransactionService.releaseSubmissionInNewTransaction(
            draftId, "user", DraftType.DRAFT_CLAIM, updatedAt);

        assertThat(released).isEqualTo(1);
        InOrder order = inOrder(entityManager, draftStoreRepository);
        order.verify(entityManager).joinTransaction();
        order.verify(draftStoreRepository).releaseSubmission(
            draftId, "user", DraftType.DRAFT_CLAIM, updatedAt);
    }

    private DraftStoreEntity draft() {
        OffsetDateTime now = OffsetDateTime.now();
        return new DraftStoreEntity(UUID.randomUUID(), "user", null, DraftType.DRAFT_CLAIM,
                                    new HashMap<>(), now, now, now.plusDays(30), null, null);
    }
}
