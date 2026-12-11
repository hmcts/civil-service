package uk.gov.hmcts.reform.civil.scheduler;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.reform.civil.Application;
import uk.gov.hmcts.reform.civil.config.TestIdamConfiguration;
import uk.gov.hmcts.reform.civil.scheduler.common.ScheduledEventTracker;
import uk.gov.hmcts.reform.civil.scheduler.expiredraftstore.ExpiredDraftStoreScheduler;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.draftstore.DraftType;
import uk.gov.hmcts.reform.draftstore.entities.DraftStoreEntity;
import uk.gov.hmcts.reform.draftstore.repositories.DraftStoreRepository;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ActiveProfiles("integration-test")
@SpringBootTest(classes = {Application.class, TestIdamConfiguration.class}, properties = {
    "test.id=ExpiredDraftStoreSchedulerIT",
    "scheduler.lockAtLeastFor=PT0S",
    "scheduler.expired-draft-store.batchSize=2"
})
@Execution(ExecutionMode.SAME_THREAD)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class ExpiredDraftStoreSchedulerIT {

    @Autowired
    private ExpiredDraftStoreScheduler scheduler;

    @Autowired
    private DraftStoreRepository draftStoreRepository;

    @MockitoBean
    private ScheduledEventTracker eventTracker;

    @MockitoBean
    private FeatureToggleService featureToggleService;

    @BeforeEach
    @AfterEach
    void clearDatabase() {
        draftStoreRepository.deleteAll();
    }

    @Test
    void shouldDeleteExpiredDraftsAndKeepFutureDrafts() {
        when(featureToggleService.isSpringSchedulerEnabled(ExpiredDraftStoreScheduler.SCHEDULER_NAME))
            .thenReturn(true);

        OffsetDateTime now = OffsetDateTime.now();

        DraftStoreEntity expiredDraft = new DraftStoreEntity(
            UUID.randomUUID(),
            "user-1",
            null,
            DraftType.DRAFT_CLAIM,
            Map.of("data", "expired"),
            now.minusDays(3),
            now.minusDays(2),
            now.minusDays(1),
            null,
            null
        );

        DraftStoreEntity futureDraft = new DraftStoreEntity(
            UUID.randomUUID(),
            "user-2",
            null,
            DraftType.DRAFT_CLAIM,
            Map.of("data", "future"),
            now.minusDays(1),
            now,
            now.plusHours(1),
            null,
            null
        );

        draftStoreRepository.save(expiredDraft);
        draftStoreRepository.save(futureDraft);

        scheduler.runScheduledTask();

        assertThat(draftStoreRepository.findById(expiredDraft.getId())).isEmpty();
        assertThat(draftStoreRepository.findById(futureDraft.getId())).isPresent();

        verify(eventTracker).jobStartedEvent(
            argThat(config -> ExpiredDraftStoreScheduler.SCHEDULER_NAME.equals(config.getSchedulerName())),
            eq(1)
        );
        verify(eventTracker).jobCompletedEvent(
            argThat(config -> ExpiredDraftStoreScheduler.SCHEDULER_NAME.equals(config.getSchedulerName())),
            any()
        );
    }

    @Test
    void shouldPurgeExpiredDraftsAcrossMultipleBatches() {
        when(featureToggleService.isSpringSchedulerEnabled(ExpiredDraftStoreScheduler.SCHEDULER_NAME))
            .thenReturn(true);

        OffsetDateTime now = OffsetDateTime.now();
        List<DraftStoreEntity> expiredDrafts = new ArrayList<>();

        for (int i = 0; i < 5; i++) {
            expiredDrafts.add(new DraftStoreEntity(
                UUID.randomUUID(),
                "user-batch-" + i,
                null,
                DraftType.DRAFT_CLAIM,
                Map.of("data", "batch-expired-" + i),
                now.minusDays(3),
                now.minusDays(2),
                now.minusDays(1),
                null,
                null
            ));
        }

        draftStoreRepository.saveAll(expiredDrafts);

        scheduler.runScheduledTask();

        assertThat(draftStoreRepository.count()).isZero();

        verify(eventTracker).jobCompletedEvent(
            argThat(config -> ExpiredDraftStoreScheduler.SCHEDULER_NAME.equals(config.getSchedulerName())),
            any()
        );
    }

    @Test
    void shouldKeepSoftDeletedDraftUntilItExpiresThenPurgeIt() {
        when(featureToggleService.isSpringSchedulerEnabled(ExpiredDraftStoreScheduler.SCHEDULER_NAME))
            .thenReturn(true);

        OffsetDateTime now = OffsetDateTime.now();
        DraftStoreEntity retained = new DraftStoreEntity(
            UUID.randomUUID(),
            "user-soft-kept",
            null,
            DraftType.DRAFT_CLAIM,
            Map.of("data", "soft-deleted-open"),
            now.minusDays(1),
            now,
            now.plusDays(10),
            null,
            now.minusHours(1)
        );
        DraftStoreEntity readyToPurge = new DraftStoreEntity(
            UUID.randomUUID(),
            "user-soft-expired",
            null,
            DraftType.DRAFT_CLAIM,
            Map.of("data", "soft-deleted-expired"),
            now.minusDays(3),
            now.minusDays(2),
            now.minusDays(1),
            null,
            now.minusDays(2)
        );
        draftStoreRepository.save(retained);
        draftStoreRepository.save(readyToPurge);

        scheduler.runScheduledTask();

        assertThat(draftStoreRepository.findById(retained.getId())).isPresent();
        assertThat(draftStoreRepository.findById(retained.getId()).orElseThrow().getDeletedAt()).isNotNull();
        assertThat(draftStoreRepository.findById(readyToPurge.getId())).isEmpty();
    }

    @Test
    void shouldNotDeleteWhenSchedulerIsDisabled() {
        when(featureToggleService.isSpringSchedulerEnabled(ExpiredDraftStoreScheduler.SCHEDULER_NAME))
            .thenReturn(false);

        OffsetDateTime now = OffsetDateTime.now();

        DraftStoreEntity expiredDraft = new DraftStoreEntity(
            UUID.randomUUID(),
            "user-4",
            null,
            DraftType.DRAFT_CLAIM,
            Map.of("data", "expired"),
            now.minusDays(3),
            now.minusDays(2),
            now.minusDays(1),
            null,
            null
        );

        draftStoreRepository.save(expiredDraft);

        scheduler.runScheduledTask();

        assertThat(draftStoreRepository.findById(expiredDraft.getId())).isPresent();
    }
}
