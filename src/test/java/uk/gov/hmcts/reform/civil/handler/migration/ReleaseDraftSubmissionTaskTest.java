package uk.gov.hmcts.reform.civil.handler.migration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.civil.bulkupdate.csv.DraftClaimReference;
import uk.gov.hmcts.reform.draftstore.DraftType;
import uk.gov.hmcts.reform.draftstore.services.DraftStoreService;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReleaseDraftSubmissionTaskTest {

    @Mock
    private DraftStoreService draftStoreService;

    private ReleaseDraftSubmissionTask task;

    @BeforeEach
    void setUp() {
        task = new ReleaseDraftSubmissionTask(draftStoreService);
    }

    @Test
    void shouldReleaseSubmissionUsingReferenceDetails() {
        UUID draftId = UUID.randomUUID();
        DraftClaimReference reference = reference(draftId, "user-1");
        when(draftStoreService.releaseSubmission(draftId, "user-1", DraftType.DRAFT_CLAIM)).thenReturn(true);

        task.migrateUserDrafts(reference);

        verify(draftStoreService).releaseSubmission(draftId, "user-1", DraftType.DRAFT_CLAIM);
    }

    @Test
    void shouldNotDeleteTheDraft() {
        UUID draftId = UUID.randomUUID();

        task.migrateUserDrafts(reference(draftId, "user-1"));

        verify(draftStoreService, never()).deleteDraft(any(), any(), any());
    }

    @Test
    void shouldNotFailWhenNothingWasReleased() {
        UUID draftId = UUID.randomUUID();
        when(draftStoreService.releaseSubmission(draftId, "user-2", DraftType.DRAFT_CLAIM)).thenReturn(false);

        task.migrateUserDrafts(reference(draftId, "user-2"));

        verify(draftStoreService).releaseSubmission(draftId, "user-2", DraftType.DRAFT_CLAIM);
    }

    @Test
    void shouldExposeTaskMetadata() {
        assertThat(task.getTaskName()).isEqualTo("ReleaseDraftSubmissionTask");
        assertThat(task.getEventSummary()).isEqualTo("Release draft submission migration");
        assertThat(task.getEventDescription())
            .isEqualTo("Releases the submission reservation on drafts listed in the migration input");
        assertThat(task.getType()).isEqualTo(DraftClaimReference.class);
    }

    @Test
    void shouldLeaveCaseDataUnchanged() {
        assertThat(task.migrateCaseData(null, new DraftClaimReference())).isNull();
    }

    private static DraftClaimReference reference(UUID draftId, String userId) {
        DraftClaimReference reference = new DraftClaimReference();
        reference.setDraftId(draftId.toString());
        reference.setUserId(userId);
        return reference;
    }
}
