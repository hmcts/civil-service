package uk.gov.hmcts.reform.civil.handler.migration;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.bulkupdate.csv.DraftClaimReference;
import uk.gov.hmcts.reform.draftstore.DraftType;
import uk.gov.hmcts.reform.draftstore.services.DraftStoreService;

/**
 * Releases the submission reservation on citizen draft claims that are stuck with
 * "Claim submission already in progress" after a failed CCD create (DTSCCI-7350).
 * Only drafts with no linked case and a reservation in place are changed; the draft itself is kept.
 */
@Slf4j
@Component
public class ReleaseDraftSubmissionTask extends MigrationTaskWithMetadata<DraftClaimReference> {

    private final DraftStoreService draftStoreService;

    public ReleaseDraftSubmissionTask(DraftStoreService draftStoreService) {
        super(
            DraftClaimReference.class,
            "ReleaseDraftSubmissionTask",
            "Release draft submission migration",
            "Releases the submission reservation on drafts listed in the migration input"
        );
        this.draftStoreService = draftStoreService;
    }

    @Override
    protected void migrateUserDrafts(DraftClaimReference reference) {
        boolean released = draftStoreService.releaseSubmission(
            reference.getDraftUuid(),
            reference.getUserId(),
            DraftType.DRAFT_CLAIM
        );
        log.info("ReleaseDraftSubmissionTask draftId={} released={}", reference.getDraftId(), released);
    }
}
