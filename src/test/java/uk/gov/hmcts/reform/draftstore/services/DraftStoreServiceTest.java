package uk.gov.hmcts.reform.draftstore.services;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.server.ResponseStatusException;
import uk.gov.hmcts.reform.draftstore.DraftType;
import uk.gov.hmcts.reform.draftstore.entities.DraftStoreEntity;
import uk.gov.hmcts.reform.draftstore.repositories.DraftStoreRepository;

import java.sql.SQLException;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;

@ExtendWith(MockitoExtension.class)
class DraftStoreServiceTest {

    private static final String USER_ID = "user1";
    private static final String CASE_ID = "ccd1";
    private static final String NEW_CASE_ID = "ccd2";
    private static final UUID DRAFT_ID = UUID.randomUUID();
    private static final DraftType DRAFT_TYPE = DraftType.DRAFT_CLAIM;
    private static final long RETENTION_DAYS = DRAFT_TYPE.getRetentionDays();

    @Mock
    private DraftStoreRepository draftStoreRepository;

    @Mock
    private DraftStoreTransactionService draftStoreTransactionService;

    @InjectMocks
    private DraftStoreService draftStoreService;

    @BeforeEach
    void useDirectSelfInvocation() {
        draftStoreService.setSelf(draftStoreService);
    }

    @Nested
    class CreateDraftTests {

        @Test
        void shouldCreateDraftWithExpiryFromDraftTypeRetention() {
            Map<String, Object> payload = new HashMap<>(Map.of(
                "step", "claimant-details",
                "draftClaimCacheTtlDays", RETENTION_DAYS
            ));
            when(draftStoreTransactionService.saveInNewTransaction(any(DraftStoreEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

            DraftStoreEntity result = draftStoreService.createDraft(USER_ID, CASE_ID, payload, DRAFT_TYPE);

            ArgumentCaptor<DraftStoreEntity> captor = ArgumentCaptor.forClass(DraftStoreEntity.class);
            verify(draftStoreTransactionService).saveInNewTransaction(captor.capture());
            DraftStoreEntity savedDraft = captor.getValue();
            assertThat(result).isSameAs(savedDraft);
            assertThat(savedDraft.getId()).isNotNull();
            assertThat(savedDraft.getUserId()).isEqualTo(USER_ID);
            assertThat(savedDraft.getCaseId()).isEqualTo(CASE_ID);
            assertThat(savedDraft.getDraftType()).isEqualTo(DRAFT_TYPE);
            assertThat(savedDraft.getPayload()).isEqualTo(payload).isNotSameAs(payload);
            assertThat(savedDraft.getCreatedAt()).isNotNull();
            assertThat(savedDraft.getUpdatedAt()).isEqualTo(savedDraft.getCreatedAt());
            assertThat(savedDraft.getExpiresAt()).isEqualTo(
                DraftStoreService.calculateExpiresAt(savedDraft.getCreatedAt(), RETENTION_DAYS)
            );
        }

        @Test
        void shouldCreateDraftWhenPayloadOmitsTtlField() {
            Map<String, Object> payload = new HashMap<>(Map.of("step", "claimant-details"));
            when(draftStoreTransactionService.saveInNewTransaction(any(DraftStoreEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

            DraftStoreEntity result = draftStoreService.createDraft(USER_ID, CASE_ID, payload, DRAFT_TYPE);

            assertThat(result.getExpiresAt()).isEqualTo(
                DraftStoreService.calculateExpiresAt(result.getCreatedAt(), RETENTION_DAYS)
            );
        }

        @ParameterizedTest
        @MethodSource("uk.gov.hmcts.reform.draftstore.services.DraftStoreServiceTest#outOfPolicyPayloadTtlValues")
        void shouldRejectOutOfPolicyPayloadDraftClaimCacheTtlDays(Object payloadTtl) {
            Map<String, Object> payload = new HashMap<>();
            payload.put("step", "claimant-details");
            payload.put("draftClaimCacheTtlDays", payloadTtl);

            assertThatThrownBy(() -> draftStoreService.createDraft(USER_ID, CASE_ID, payload, DRAFT_TYPE))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException statusEx = (ResponseStatusException) ex;
                    assertThat(statusEx.getStatusCode()).isEqualTo(BAD_REQUEST);
                    assertThat(statusEx.getReason()).contains("draftClaimCacheTtlDays must be " + RETENTION_DAYS);
                });

            verifyNoInteractions(draftStoreTransactionService);
            verifyNoInteractions(draftStoreRepository);
        }

        @Test
        void shouldRejectCreationWhenUserIdIsNull() {
            assertThatNullPointerException()
                .isThrownBy(() -> draftStoreService.createDraft(null, CASE_ID, Map.of(), DRAFT_TYPE))
                .withMessage("userId must not be null");

            verifyNoInteractions(draftStoreRepository);
        }

        @Test
        void shouldRejectCreationWhenPayloadIsNull() {
            assertThatNullPointerException()
                .isThrownBy(() -> draftStoreService.createDraft(USER_ID, CASE_ID, null, DRAFT_TYPE))
                .withMessage("payload must not be null");

            verifyNoInteractions(draftStoreRepository);
        }

        @Test
        void shouldPropagateUniqueConstraintViolationWithoutReturningAnotherDraft() {
            Map<String, Object> payload = new HashMap<>(Map.of("step", "claimant-details"));
            DataIntegrityViolationException uniqueViolation =
                new DataIntegrityViolationException("uq_draft_store_user_case");
            when(draftStoreTransactionService.saveInNewTransaction(any(DraftStoreEntity.class))).thenThrow(uniqueViolation);

            assertThatThrownBy(() -> draftStoreService.createDraft(USER_ID, CASE_ID, payload, DRAFT_TYPE))
                .isSameAs(uniqueViolation);
            verifyNoInteractions(draftStoreRepository);
        }

        @Test
        void shouldRejectCreationWhenDraftTypeIsNull() {
            assertThatNullPointerException()
                .isThrownBy(() -> draftStoreService.createDraft(USER_ID, CASE_ID, Map.of(), null))
                .withMessage("draftType must not be null");

            verifyNoInteractions(draftStoreRepository);
        }
    }

    @Nested
    class CalculateExpiresAtTests {

        private static final ZoneId LONDON = ZoneId.of("Europe/London");

        @Test
        void shouldExpireAtLondonStartOfDayAfterTtlPlusOneDay() {
            // 12:00 BST on 1 Oct 2026
            OffsetDateTime createdAt = OffsetDateTime.parse("2026-10-01T11:00:00Z");

            OffsetDateTime expiresAt = DraftStoreService.calculateExpiresAt(createdAt, 30);

            // Displayed deadline day is 31 Oct; access until end of that day → 1 Nov 00:00 London (GMT)
            assertThat(expiresAt).isEqualTo(OffsetDateTime.parse("2026-11-01T00:00:00Z"));
            assertThat(expiresAt.atZoneSameInstant(LONDON).toLocalTime()).isEqualTo(LocalTime.MIDNIGHT);
        }

        @Test
        void shouldExpireAtLondonMidnightAcrossSpringDstTransition() {
            // UK clocks go forward on 29 Mar 2026; creation still on GMT
            OffsetDateTime createdAt = OffsetDateTime.parse("2026-03-28T12:00:00Z");

            OffsetDateTime expiresAt = DraftStoreService.calculateExpiresAt(createdAt, 1);

            // 28 Mar + 2 days = 30 Mar 00:00 Europe/London (BST, UTC+1)
            assertThat(expiresAt.atZoneSameInstant(LONDON).toLocalDate()).hasToString("2026-03-30");
            assertThat(expiresAt.atZoneSameInstant(LONDON).toLocalTime()).isEqualTo(LocalTime.MIDNIGHT);
            assertThat(expiresAt).isEqualTo(OffsetDateTime.parse("2026-03-29T23:00:00Z"));
        }

        @Test
        void shouldExpireAtLondonMidnightAcrossAutumnDstTransition() {
            // UK clocks go back on 25 Oct 2026
            OffsetDateTime createdAt = OffsetDateTime.parse("2026-10-24T12:00:00+01:00");

            OffsetDateTime expiresAt = DraftStoreService.calculateExpiresAt(createdAt, 1);

            // 24 Oct + 2 days = 26 Oct 00:00 Europe/London (GMT)
            assertThat(expiresAt.atZoneSameInstant(LONDON).toLocalDate()).hasToString("2026-10-26");
            assertThat(expiresAt.atZoneSameInstant(LONDON).toLocalTime()).isEqualTo(LocalTime.MIDNIGHT);
            assertThat(expiresAt).isEqualTo(OffsetDateTime.parse("2026-10-26T00:00:00Z"));
        }
    }

    @Nested
    class GetDraftTests {

        @Test
        void shouldReturnBlankDraftIncludingExpired() {
            DraftStoreEntity draft = draft();
            when(draftStoreRepository.findByUserIdAndDraftTypeAndCaseIdIsNull(USER_ID, DRAFT_TYPE))
                .thenReturn(Optional.of(draft));

            Optional<DraftStoreEntity> result = draftStoreService.getBlankDraft(USER_ID, DRAFT_TYPE);

            assertThat(result).contains(draft);
        }

        @Test
        void shouldReturnActiveBlankDraft() {
            DraftStoreEntity draft = draft();
            when(draftStoreRepository.findByUserIdAndDraftTypeAndCaseIdIsNullAndExpiresAtAfter(
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(draft));

            Optional<DraftStoreEntity> result = draftStoreService.getActiveBlankDraft(USER_ID, DRAFT_TYPE);

            assertThat(result).contains(draft);
        }

        @Test
        void shouldReturnActiveDraftForCase() {
            DraftStoreEntity draft = draft();
            when(draftStoreRepository.findByUserIdAndDraftTypeAndCaseIdAndExpiresAtAfter(
                eq(USER_ID),
                eq(DRAFT_TYPE),
                eq(CASE_ID),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(draft));

            Optional<DraftStoreEntity> result = draftStoreService.getActiveDraftForCase(USER_ID, CASE_ID, DRAFT_TYPE);

            assertThat(result).contains(draft);
        }

        @Test
        void shouldListActiveDraftsForCase() {
            DraftStoreEntity draft = draft();
            when(draftStoreRepository.findAllByUserIdAndDraftTypeAndCaseIdAndExpiresAtAfter(
                eq(USER_ID),
                eq(DRAFT_TYPE),
                eq(CASE_ID),
                any(OffsetDateTime.class)
            )).thenReturn(List.of(draft));

            List<DraftStoreEntity> result = draftStoreService.listActiveDraftsForCase(USER_ID, CASE_ID, DRAFT_TYPE);

            assertThat(result).containsExactly(draft);
        }

        @Test
        void shouldReturnActiveDraftForApplication() {
            DraftStoreEntity draft = draft();
            String applicationId = "9876543210987654";
            when(draftStoreRepository.findByUserIdAndDraftTypeAndApplicationIdAndExpiresAtAfter(
                eq(USER_ID),
                eq(DRAFT_TYPE),
                eq(applicationId),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(draft));

            Optional<DraftStoreEntity> result = draftStoreService.getActiveDraftForApplication(
                USER_ID,
                applicationId,
                DRAFT_TYPE
            );

            assertThat(result).contains(draft);
        }

        @Test
        void shouldReturnDraftForCaseIncludingExpired() {
            DraftStoreEntity draft = draft();
            when(draftStoreRepository.findByUserIdAndDraftTypeAndCaseId(USER_ID, DRAFT_TYPE, CASE_ID))
                .thenReturn(Optional.of(draft));

            Optional<DraftStoreEntity> result = draftStoreService.getDraftForCase(USER_ID, CASE_ID, DRAFT_TYPE);

            assertThat(result).contains(draft);
        }

        @Test
        void shouldReturnDraftForApplicationIncludingExpired() {
            DraftStoreEntity draft = draft();
            String applicationId = "9876543210987654";
            when(draftStoreRepository.findByUserIdAndDraftTypeAndApplicationId(USER_ID, DRAFT_TYPE, applicationId))
                .thenReturn(Optional.of(draft));

            Optional<DraftStoreEntity> result = draftStoreService.getDraftForApplication(
                USER_ID,
                applicationId,
                DRAFT_TYPE
            );

            assertThat(result).contains(draft);
        }

        @Test
        void shouldListActiveDraftsForUser() {
            DraftStoreEntity draft = draft();
            when(draftStoreRepository.findAllByUserIdAndDraftTypeAndExpiresAtAfter(
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(List.of(draft));

            List<DraftStoreEntity> result = draftStoreService.listActiveDraftsForUser(USER_ID, DRAFT_TYPE);

            assertThat(result).containsExactly(draft);
        }

        @Test
        void shouldReturnDraftWhenOwnedUnexpiredDraftExists() {
            DraftStoreEntity draft = draft();
            when(draftStoreRepository.findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(draft));

            Optional<DraftStoreEntity> result = draftStoreService.getDraft(DRAFT_ID, USER_ID, DRAFT_TYPE);

            assertThat(result).contains(draft);
        }

        @Test
        void shouldRejectLookupWhenDraftIdIsNull() {
            assertThatNullPointerException()
                .isThrownBy(() -> draftStoreService.getDraft(null, USER_ID, DRAFT_TYPE))
                .withMessage("draftId must not be null");

            verifyNoInteractions(draftStoreRepository);
        }
    }

    @Nested
    class ApplyPaymentRetentionTests {

        @Test
        void shouldShortenExpiryToPaymentRetentionWhenDraftExists() {
            DraftStoreEntity existingDraft = draft();
            OffsetDateTime originalExpiry = existingDraft.getExpiresAt();
            when(draftStoreRepository.findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(existingDraft));
            when(draftStoreRepository.updateExpiresAt(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class),
                any(OffsetDateTime.class)
            )).thenReturn(1);

            Optional<DraftStoreEntity> result = draftStoreService.applyPaymentRetention(
                DRAFT_ID,
                USER_ID,
                DRAFT_TYPE
            );

            assertThat(result).isPresent();
            assertThat(result.get().getExpiresAt()).isBefore(originalExpiry);
            assertThat(result.get().getExpiresAt()).isEqualTo(
                DraftStoreService.calculateExpiresAt(
                    result.get().getUpdatedAt(),
                    DRAFT_TYPE.getPaymentRetentionDays()
                )
            );
            verify(draftStoreRepository).updateExpiresAt(
                DRAFT_ID,
                USER_ID,
                DRAFT_TYPE,
                result.get().getExpiresAt(),
                result.get().getUpdatedAt()
            );
            verify(draftStoreRepository, never()).saveAndFlush(any(DraftStoreEntity.class));
            verifyNoInteractions(draftStoreTransactionService);
        }

        @Test
        void shouldNotExtendExpiryWhenPaymentWindowIsLaterThanCurrentExpiry() {
            OffsetDateTime createdAt = OffsetDateTime.now(java.time.ZoneOffset.UTC).minusDays(1);
            // Still active, but ends sooner than the 7-day payment window from now
            OffsetDateTime soonExpiry = OffsetDateTime.now(java.time.ZoneOffset.UTC).plusDays(2);
            DraftStoreEntity existingDraft = new DraftStoreEntity(
                DRAFT_ID,
                USER_ID,
                CASE_ID,
                DRAFT_TYPE,
                new HashMap<>(Map.of("step", "existing")),
                createdAt,
                createdAt,
                soonExpiry,
                null,
                null);
            when(draftStoreRepository.findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(existingDraft));

            Optional<DraftStoreEntity> result = draftStoreService.applyPaymentRetention(
                DRAFT_ID,
                USER_ID,
                DRAFT_TYPE
            );

            assertThat(result).contains(existingDraft);
            assertThat(existingDraft.getExpiresAt()).isEqualTo(soonExpiry);
            verify(draftStoreRepository, never()).updateExpiresAt(any(), any(), any(), any(), any());
            verifyNoInteractions(draftStoreTransactionService);
        }

        @Test
        void shouldReturnEmptyWhenDraftMissing() {
            when(draftStoreRepository.findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.empty());

            Optional<DraftStoreEntity> result = draftStoreService.applyPaymentRetention(
                DRAFT_ID,
                USER_ID,
                DRAFT_TYPE
            );

            assertThat(result).isEmpty();
            verifyNoInteractions(draftStoreTransactionService);
        }
    }

    @Nested
    class UpdateDraftTests {

        @Test
        void shouldUpdateDraftAndLinkCaseWhenOwnedUnexpiredBlankDraftExists() {
            DraftStoreEntity existingDraft = draft();
            existingDraft.setCaseId(null);
            Map<String, Object> payload = new HashMap<>(Map.of("step", "updated"));
            when(draftStoreRepository.findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(existingDraft));
            when(draftStoreRepository.linkCaseIdUnlessLinkedElsewhere(DRAFT_ID, USER_ID, DRAFT_TYPE, NEW_CASE_ID))
                .thenReturn(1);
            when(draftStoreRepository.saveAndFlush(any(DraftStoreEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

            Optional<DraftStoreEntity> result = draftStoreService.updateDraft(
                DRAFT_ID,
                USER_ID,
                NEW_CASE_ID,
                payload,
                DRAFT_TYPE
            );

            assertThat(result).contains(existingDraft);
            assertThat(existingDraft.getCaseId()).isEqualTo(NEW_CASE_ID);
            assertThat(existingDraft.getPayload()).isEqualTo(payload).isNotSameAs(payload);
            assertThat(existingDraft.getUpdatedAt()).isNotNull();
            InOrder inOrder = inOrder(draftStoreRepository);
            inOrder.verify(draftStoreRepository)
                .linkCaseIdUnlessLinkedElsewhere(DRAFT_ID, USER_ID, DRAFT_TYPE, NEW_CASE_ID);
            inOrder.verify(draftStoreRepository).saveAndFlush(existingDraft);
            verify(draftStoreTransactionService, never()).saveInNewTransaction(any(DraftStoreEntity.class));
        }

        @Test
        void shouldKeepCaseIdWhenUpdateCaseIdIsNull() {
            DraftStoreEntity existingDraft = draft();
            when(draftStoreRepository.findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(existingDraft));
            when(draftStoreRepository.saveAndFlush(any(DraftStoreEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

            Optional<DraftStoreEntity> result = draftStoreService.updateDraft(
                DRAFT_ID,
                USER_ID,
                null,
                Map.of("step", "updated"),
                DRAFT_TYPE
            );

            assertThat(result).contains(existingDraft);
            assertThat(existingDraft.getCaseId()).isEqualTo(CASE_ID);
        }

        @Test
        void shouldSaveDraftWhenUpdateSendsTheCaseItIsAlreadyLinkedTo() {
            DraftStoreEntity existingDraft = draft();
            givenOwnedDraft(existingDraft);
            when(draftStoreRepository.saveAndFlush(any(DraftStoreEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

            Optional<DraftStoreEntity> result = draftStoreService.updateDraft(
                DRAFT_ID,
                USER_ID,
                CASE_ID,
                Map.of("step", "updated"),
                DRAFT_TYPE
            );

            assertThat(result).contains(existingDraft);
            assertThat(existingDraft.getCaseId()).isEqualTo(CASE_ID);
            assertThat(existingDraft.getPayload()).containsEntry("step", "updated");
            verify(draftStoreRepository, never()).linkCaseIdUnlessLinkedElsewhere(any(), any(), any(), any());
        }

        @Test
        void shouldRejectUpdateThatMovesDraftToDifferentCase() {
            DraftStoreEntity existingDraft = draft();
            givenOwnedDraft(existingDraft);

            assertThatThrownBy(() -> draftStoreService.updateDraft(
                DRAFT_ID,
                USER_ID,
                NEW_CASE_ID,
                Map.of("step", "updated"),
                DRAFT_TYPE
            ))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex ->
                    assertThat(ex.getStatusCode()).isEqualTo(CONFLICT));

            assertThat(existingDraft.getCaseId()).isEqualTo(CASE_ID);
            assertThat(existingDraft.getPayload()).containsEntry("step", "existing");
            verify(draftStoreRepository, never()).linkCaseIdUnlessLinkedElsewhere(any(), any(), any(), any());
            verify(draftStoreRepository, never()).saveAndFlush(any(DraftStoreEntity.class));
        }

        @Test
        void shouldReturnConflictWhenAnotherRequestLinksTheDraftToDifferentCaseFirst() {
            DraftStoreEntity existingDraft = draft();
            existingDraft.setCaseId(null);
            givenOwnedDraft(existingDraft);
            when(draftStoreRepository.linkCaseIdUnlessLinkedElsewhere(DRAFT_ID, USER_ID, DRAFT_TYPE, NEW_CASE_ID))
                .thenReturn(0);

            assertThatThrownBy(() -> draftStoreService.updateDraft(
                DRAFT_ID,
                USER_ID,
                NEW_CASE_ID,
                Map.of("step", "updated"),
                DRAFT_TYPE
            ))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex ->
                    assertThat(ex.getStatusCode()).isEqualTo(CONFLICT));

            assertThat(existingDraft.getCaseId()).isNull();
            assertThat(existingDraft.getPayload()).containsEntry("step", "existing");
            verify(draftStoreRepository, never()).saveAndFlush(any(DraftStoreEntity.class));
        }

        @Test
        void shouldReturnConflictWhenCaseIsAlreadyLinkedToAnotherDraft() {
            DraftStoreEntity existingDraft = draft();
            existingDraft.setCaseId(null);
            givenOwnedDraft(existingDraft);
            DataIntegrityViolationException violation = integrityViolation("uq_draft_store_user_case");
            when(draftStoreRepository.linkCaseIdUnlessLinkedElsewhere(DRAFT_ID, USER_ID, DRAFT_TYPE, CASE_ID))
                .thenThrow(violation);

            assertThatThrownBy(() -> draftStoreService.updateDraft(
                DRAFT_ID,
                USER_ID,
                CASE_ID,
                Map.of("step", "updated"),
                DRAFT_TYPE
            ))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(CONFLICT);
                    assertThat(ex.getCause()).isSameAs(violation);
                });
        }

        @Test
        void shouldRethrowOtherIntegrityViolationsWhenUpdatingDraft() {
            DraftStoreEntity existingDraft = draft();
            givenOwnedDraft(existingDraft);
            DataIntegrityViolationException violation = integrityViolation("some_other_constraint");
            when(draftStoreRepository.saveAndFlush(existingDraft)).thenThrow(violation);

            assertThatThrownBy(() -> draftStoreService.updateDraft(
                DRAFT_ID,
                USER_ID,
                null,
                Map.of("step", "updated"),
                DRAFT_TYPE
            )).isSameAs(violation);
        }

        private void givenOwnedDraft(DraftStoreEntity draft) {
            when(draftStoreRepository.findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(draft));
        }

        private DataIntegrityViolationException integrityViolation(String constraintName) {
            return new DataIntegrityViolationException(
                "could not execute statement",
                new ConstraintViolationException("duplicate key", new SQLException("duplicate key"), constraintName)
            );
        }

        @Test
        void shouldReturnEmptyWhenUpdatingMissingDraft() {
            when(draftStoreRepository.findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.empty());

            Optional<DraftStoreEntity> result = draftStoreService.updateDraft(
                DRAFT_ID,
                USER_ID,
                CASE_ID,
                Map.of(),
                DRAFT_TYPE
            );

            assertThat(result).isEmpty();
            verify(draftStoreRepository, never()).saveAndFlush(any(DraftStoreEntity.class));
            verifyNoInteractions(draftStoreTransactionService);
        }
    }

    @Nested
    class DeleteDraftTests {

        @Test
        void shouldReturnTrueWhenDraftIsDeleted() {
            when(draftStoreTransactionService.deleteByIdInNewTransaction(
                DRAFT_ID,
                USER_ID,
                DRAFT_TYPE
            )).thenReturn(1L);

            boolean result = draftStoreService.deleteDraft(DRAFT_ID, USER_ID, DRAFT_TYPE);

            assertThat(result).isTrue();
            verify(draftStoreTransactionService).deleteByIdInNewTransaction(
                DRAFT_ID,
                USER_ID,
                DRAFT_TYPE);
        }

        @Test
        void shouldReturnFalseWhenDraftDoesNotExist() {
            when(draftStoreTransactionService.deleteByIdInNewTransaction(
                DRAFT_ID,
                USER_ID,
                DRAFT_TYPE
            )).thenReturn(0L);

            boolean result = draftStoreService.deleteDraft(DRAFT_ID, USER_ID, DRAFT_TYPE);

            assertThat(result).isFalse();
            verify(draftStoreTransactionService).deleteByIdInNewTransaction(
                DRAFT_ID,
                USER_ID,
                DRAFT_TYPE);
        }

        @Test
        void shouldDeleteAndFlushWhenReplacingExpiredDraft() {
            DraftStoreEntity draft = draft();

            draftStoreService.deleteDraftAndFlush(draft);

            verify(draftStoreTransactionService).deleteInNewTransaction(draft);
        }
    }

    static Stream<Arguments> outOfPolicyPayloadTtlValues() {
        return Stream.of(
            Arguments.of(1L),
            Arguments.of(14),
            Arguments.of(9999L),
            Arguments.of("60"),
            Arguments.of("not-a-number"),
            Arguments.of(0L),
            Arguments.of(-5L)
        );
    }

    @Nested
    class ClaimSubmissionTests {

        private static final String SUBMISSION_ID = "user1:draft:2026-10-12T10:00:00Z";

        @Test
        void shouldReturnTrueWhenClaimWins() {
            when(draftStoreTransactionService.claimSubmissionInNewTransaction(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                eq(SUBMISSION_ID),
                any(OffsetDateTime.class)
            )).thenReturn(1);

            boolean claimed = draftStoreService.claimSubmission(
                DRAFT_ID,
                USER_ID,
                SUBMISSION_ID,
                DRAFT_TYPE
            );

            assertThat(claimed).isTrue();
        }

        @Test
        void shouldReturnFalseWhenClaimLoses() {
            when(draftStoreTransactionService.claimSubmissionInNewTransaction(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                eq(SUBMISSION_ID),
                any(OffsetDateTime.class)
            )).thenReturn(0);

            boolean claimed = draftStoreService.claimSubmission(
                DRAFT_ID,
                USER_ID,
                SUBMISSION_ID,
                DRAFT_TYPE
            );

            assertThat(claimed).isFalse();
        }

        @Test
        void shouldReturnTrueWhenReleaseSubmissionSucceeds() {
            when(draftStoreTransactionService.releaseSubmissionInNewTransaction(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(1);

            boolean released = draftStoreService.releaseSubmission(DRAFT_ID, USER_ID, DRAFT_TYPE);

            assertThat(released).isTrue();
        }

        @Test
        void shouldReturnFalseWhenReleaseSubmissionDoesNotUpdate() {
            when(draftStoreTransactionService.releaseSubmissionInNewTransaction(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(0);

            boolean released = draftStoreService.releaseSubmission(DRAFT_ID, USER_ID, DRAFT_TYPE);

            assertThat(released).isFalse();
        }

        @Test
        void shouldClearSubmissionIdWhenReleasingFailedRealDraft() {
            DraftStoreEntity draft = draft();
            draft.setCaseId(null);
            draft.setSubmissionId(SUBMISSION_ID);
            when(draftStoreRepository.findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(draft));
            when(draftStoreTransactionService.releaseSubmissionInNewTransaction(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(1);

            draftStoreService.releaseFailedSubmissionClaim(DRAFT_ID, USER_ID, DRAFT_TYPE);

            verify(draftStoreTransactionService).releaseSubmissionInNewTransaction(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            );
            verify(draftStoreTransactionService, never()).deleteByIdInNewTransaction(any(), any(), any());
        }

        @Test
        void shouldDeleteLegacyClaimReceiptWhenReleasingFailedSubmission() {
            DraftStoreEntity receipt = draft();
            receipt.setCaseId(null);
            receipt.setPayload(new HashMap<>());
            receipt.setSubmissionId(SUBMISSION_ID);
            when(draftStoreRepository.findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(receipt));
            when(draftStoreTransactionService.deleteByIdInNewTransaction(DRAFT_ID, USER_ID, DRAFT_TYPE))
                .thenReturn(1L);

            draftStoreService.releaseFailedSubmissionClaim(DRAFT_ID, USER_ID, DRAFT_TYPE);

            verify(draftStoreTransactionService).deleteByIdInNewTransaction(DRAFT_ID, USER_ID, DRAFT_TYPE);
            verify(draftStoreTransactionService, never()).releaseSubmissionInNewTransaction(
                any(), any(), any(), any()
            );
        }

        @Test
        void shouldReuseBlankDraftWhenLegacyInsertHitsActiveDraftUniqueConstraint() {
            DraftStoreEntity blank = draft();
            blank.setCaseId(null);
            blank.setSubmissionId(null);
            blank.setPayload(new HashMap<>());
            when(draftStoreTransactionService.saveInNewTransaction(any(DraftStoreEntity.class)))
                .thenThrow(new DataIntegrityViolationException("uq_draft_store_active_draft"));
            when(draftStoreRepository.findByUserIdAndDraftTypeAndCaseIdIsNull(USER_ID, DRAFT_TYPE))
                .thenReturn(Optional.of(blank));
            when(draftStoreTransactionService.claimSubmissionInNewTransaction(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                eq(SUBMISSION_ID),
                any(OffsetDateTime.class)
            )).thenReturn(1);
            when(draftStoreRepository.findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(blank));

            Optional<DraftStoreEntity> result = draftStoreService.claimLegacySubmission(
                USER_ID,
                SUBMISSION_ID,
                DRAFT_TYPE
            );

            assertThat(result).contains(blank);
            verify(draftStoreTransactionService).claimSubmissionInNewTransaction(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                eq(SUBMISSION_ID),
                any(OffsetDateTime.class)
            );
        }

        @Test
        void shouldInsertClaimRowForLegacySubmission() {
            when(draftStoreTransactionService.saveInNewTransaction(any(DraftStoreEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

            Optional<DraftStoreEntity> result = draftStoreService.claimLegacySubmission(
                USER_ID,
                SUBMISSION_ID,
                DRAFT_TYPE
            );

            assertThat(result).isPresent();
            ArgumentCaptor<DraftStoreEntity> captor = ArgumentCaptor.forClass(DraftStoreEntity.class);
            verify(draftStoreTransactionService).saveInNewTransaction(captor.capture());
            DraftStoreEntity saved = captor.getValue();
            assertThat(saved.getUserId()).isEqualTo(USER_ID);
            assertThat(saved.getSubmissionId()).isEqualTo(SUBMISSION_ID);
            assertThat(saved.getCaseId()).isNull();
            assertThat(saved.getDraftType()).isEqualTo(DRAFT_TYPE);
            assertThat(saved.getPayload()).isEmpty();
        }

        @Test
        void shouldReturnEmptyWhenLegacySubmissionClaimLosesUniqueRace() {
            when(draftStoreTransactionService.saveInNewTransaction(any(DraftStoreEntity.class)))
                .thenThrow(new DataIntegrityViolationException("uq_draft_store_submission_id"));

            Optional<DraftStoreEntity> result = draftStoreService.claimLegacySubmission(
                USER_ID,
                SUBMISSION_ID,
                DRAFT_TYPE
            );

            assertThat(result).isEmpty();
        }

        @Test
        void shouldReturnEmptyWhenLegacyInsertLosesToSameSubmissionAlreadyClaimed() {
            DraftStoreEntity claimed = draft();
            claimed.setCaseId(null);
            claimed.setSubmissionId(SUBMISSION_ID);
            claimed.setPayload(new HashMap<>());
            when(draftStoreTransactionService.saveInNewTransaction(any(DraftStoreEntity.class)))
                .thenThrow(new DataIntegrityViolationException("uq_draft_store_submission_id"));
            when(draftStoreRepository.findByUserIdAndDraftTypeAndCaseIdIsNull(USER_ID, DRAFT_TYPE))
                .thenReturn(Optional.of(claimed));

            Optional<DraftStoreEntity> result = draftStoreService.claimLegacySubmission(
                USER_ID,
                SUBMISSION_ID,
                DRAFT_TYPE
            );

            assertThat(result).isEmpty();
            verify(draftStoreTransactionService, never()).claimSubmissionInNewTransaction(
                any(), any(), any(), any(), any()
            );
        }

        @Test
        void shouldFindDraftBySubmissionId() {
            DraftStoreEntity draft = draft();
            draft.setSubmissionId(SUBMISSION_ID);
            when(draftStoreRepository.findBySubmissionIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(SUBMISSION_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(draft));

            Optional<DraftStoreEntity> result = draftStoreService.getDraftBySubmissionId(
                SUBMISSION_ID,
                USER_ID,
                DRAFT_TYPE
            );

            assertThat(result).contains(draft);
        }

    }

    @Nested
    class LinkCaseIdTests {

        private static final String SUBMISSION_ID = "user1:draft:2026-10-12T10:00:00Z";

        @Test
        void shouldReturnDraftWhenLinkSucceeds() {
            DraftStoreEntity linked = draft();
            linked.setCaseId(CASE_ID);
            when(draftStoreTransactionService.linkCaseIdInNewTransaction(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                eq(CASE_ID),
                any(OffsetDateTime.class)
            )).thenReturn(1);
            when(draftStoreRepository.findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(linked));

            Optional<DraftStoreEntity> result = draftStoreService.linkCaseId(
                DRAFT_ID,
                USER_ID,
                CASE_ID,
                DRAFT_TYPE
            );

            assertThat(result).contains(linked);
        }

        @Test
        void shouldReturnEmptyWhenLinkDoesNotUpdate() {
            when(draftStoreTransactionService.linkCaseIdInNewTransaction(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                eq(CASE_ID),
                any(OffsetDateTime.class)
            )).thenReturn(0);

            Optional<DraftStoreEntity> result = draftStoreService.linkCaseId(
                DRAFT_ID,
                USER_ID,
                CASE_ID,
                DRAFT_TYPE
            );

            assertThat(result).isEmpty();
            verifyNoInteractions(draftStoreRepository);
        }

        @Test
        void shouldLinkDraftBySubmissionId() {
            DraftStoreEntity claimed = draft();
            claimed.setCaseId(null);
            claimed.setSubmissionId(SUBMISSION_ID);
            DraftStoreEntity linked = draft();
            linked.setCaseId(CASE_ID);
            linked.setSubmissionId(SUBMISSION_ID);
            when(draftStoreRepository.findBySubmissionIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(SUBMISSION_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(claimed));
            when(draftStoreTransactionService.linkCaseIdInNewTransaction(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                eq(CASE_ID),
                any(OffsetDateTime.class)
            )).thenReturn(1);
            when(draftStoreRepository.findByIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(linked));

            Optional<DraftStoreEntity> result = draftStoreService.linkDraftBySubmissionId(
                USER_ID,
                CASE_ID,
                SUBMISSION_ID,
                DRAFT_TYPE
            );

            assertThat(result).contains(linked);
            verify(draftStoreTransactionService).linkCaseIdInNewTransaction(
                eq(DRAFT_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                eq(CASE_ID),
                any(OffsetDateTime.class)
            );
        }

        @Test
        void shouldSkipLinkWhenSubmissionIdMissing() {
            Optional<DraftStoreEntity> result = draftStoreService.linkDraftBySubmissionId(
                USER_ID,
                CASE_ID,
                null,
                DRAFT_TYPE
            );

            assertThat(result).isEmpty();
            verifyNoInteractions(draftStoreRepository);
            verify(draftStoreTransactionService, never()).linkCaseIdInNewTransaction(
                any(), any(), any(), any(), any()
            );
        }

        @Test
        void shouldSkipLinkWhenNoDraftMatchesSubmissionId() {
            when(draftStoreRepository.findBySubmissionIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(SUBMISSION_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.empty());

            Optional<DraftStoreEntity> result = draftStoreService.linkDraftBySubmissionId(
                USER_ID,
                CASE_ID,
                SUBMISSION_ID,
                DRAFT_TYPE
            );

            assertThat(result).isEmpty();
            verify(draftStoreTransactionService, never()).linkCaseIdInNewTransaction(
                any(), any(), any(), any(), any()
            );
        }

        @Test
        void shouldSkipLinkWhenDraftForSubmissionAlreadyLinked() {
            DraftStoreEntity alreadyLinked = draft();
            alreadyLinked.setCaseId(CASE_ID);
            alreadyLinked.setSubmissionId(SUBMISSION_ID);
            when(draftStoreRepository.findBySubmissionIdAndUserIdAndDraftTypeAndExpiresAtAfter(
                eq(SUBMISSION_ID),
                eq(USER_ID),
                eq(DRAFT_TYPE),
                any(OffsetDateTime.class)
            )).thenReturn(Optional.of(alreadyLinked));

            Optional<DraftStoreEntity> result = draftStoreService.linkDraftBySubmissionId(
                USER_ID,
                CASE_ID,
                SUBMISSION_ID,
                DRAFT_TYPE
            );

            assertThat(result).isEmpty();
            verify(draftStoreTransactionService, never()).linkCaseIdInNewTransaction(
                any(), any(), any(), any(), any()
            );
        }
    }

    private DraftStoreEntity draft() {
        OffsetDateTime createdAt = OffsetDateTime.now().minusDays(1);
        return new DraftStoreEntity(
            DRAFT_ID,
            USER_ID,
            CASE_ID,
            DRAFT_TYPE,
            new HashMap<>(Map.of("step", "existing")),
            createdAt,
            createdAt,
            createdAt.plusDays(30),
            null,
            null);
    }
}
