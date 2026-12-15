package uk.gov.hmcts.reform.civil.service.dashboardnotifications.helper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.PaymentDetails;
import uk.gov.hmcts.reform.civil.enums.PaymentStatus;
import uk.gov.hmcts.reform.civil.model.citizenui.FeePaymentOutcomeDetails;
import uk.gov.hmcts.reform.civil.model.defaultjudgment.CaseLocationCivil;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.dashboard.services.DashboardNotificationService;
import uk.gov.hmcts.reform.dashboard.services.TaskListService;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class DashboardTasksHelperTest {

    private static final ZoneId LONDON = ZoneId.of("Europe/London");
    private static final Long CCD_REFERENCE = 1234L;
    private static final String BASE_LOCATION = "BASE_LOCATION";

    @Mock
    private TaskListService taskListService;
    @Mock
    private DashboardNotificationService dashboardNotificationService;

    @InjectMocks
    private DashboardTasksHelper dashboardTasksHelper;

    @Test
    void shouldExcludeApplicationsForClaimant() {
        CaseData caseData = caseData(BASE_LOCATION, CCD_REFERENCE);

        dashboardTasksHelper.deleteNotificationAndInactiveTasksForClaimant(caseData);

        verify(taskListService).makeProgressAbleTasksInactiveForCaseIdentifierAndRoleExcludingCategory(
            CCD_REFERENCE.toString(),
            "CLAIMANT",
            "Applications"
        );
        verify(dashboardNotificationService).deleteByReferenceAndCitizenRole(
            CCD_REFERENCE.toString(),
            "CLAIMANT");
    }

    @Test
    void shouldExcludeApplicationsForDefendant() {
        CaseData caseData = caseData(BASE_LOCATION, CCD_REFERENCE);

        dashboardTasksHelper.deleteNotificationAndInactiveTasksForDefendant(caseData);

        verify(taskListService).makeProgressAbleTasksInactiveForCaseIdentifierAndRoleExcludingCategory(
            CCD_REFERENCE.toString(),
            "DEFENDANT",
            "Applications"
        );
        verify(dashboardNotificationService).deleteByReferenceAndCitizenRole(
            CCD_REFERENCE.toString(),
            "DEFENDANT");
    }

    @Test
    void shouldKeepUnpaidHearingFeeAfterFinalOrder() {
        verifyHearingFeePreserved(listedClaimWithFeeDue());
    }

    @Test
    void shouldKeepPendingHelpWithFeesOnDueDate() {
        CaseData caseData = listedClaimWithFeeDue();
        caseData.setHearingHelpFeesReferenceNumber("HWF-123-456");
        caseData.setHearingDueDate(LocalDate.now(LONDON));

        verifyHearingFeePreserved(caseData);
    }

    @Test
    void shouldCleanUpPaidHearingFeeAfterFinalOrder() {
        CaseData caseData = listedClaimWithFeeDue();
        caseData.setHearingFeePaymentDetails(new PaymentDetails().setStatus(PaymentStatus.SUCCESS));

        verifyStandardClaimantCleanup(caseData);
    }

    @Test
    void shouldCleanUpFullyRemittedHearingFeeAfterFinalOrder() {
        CaseData caseData = listedClaimWithFeeDue();
        caseData.setHearingHelpFeesReferenceNumber("HWF-123-456");
        caseData.setFeePaymentOutcomeDetails(new FeePaymentOutcomeDetails().setHwfFullRemissionGrantedForHearingFee(YesOrNo.YES));

        verifyStandardClaimantCleanup(caseData);
    }

    @Test
    void shouldUseStandardCleanupWhenHearingIsNoLongerListed() {
        CaseData caseData = listedClaimWithFeeDue();
        caseData.setHearingDate(null);
        verifyStandardClaimantCleanup(caseData);
    }

    @Test
    void shouldUseStandardCleanupWhenDeadlineHasPassed() {
        CaseData caseData = listedClaimWithFeeDue();
        caseData.setHearingDueDate(LocalDate.now(LONDON).minusDays(1));
        verifyStandardClaimantCleanup(caseData);
    }

    @Test
    void shouldUseStandardCleanupWithoutFeeDeadline() {
        CaseData caseData = listedClaimWithFeeDue();
        caseData.setHearingDueDate(null);
        verifyStandardClaimantCleanup(caseData);
    }

    @Test
    void shouldUseStandardCleanupForRepresentedClaimantWithFeeDue() {
        CaseData caseData = listedClaimWithFeeDue();
        caseData.setApplicant1Represented(YesOrNo.YES);
        verifyStandardClaimantCleanup(caseData);
    }

    @Test
    void shouldDeactivateDefendantTasksBeforeDeletingNotificationsOnOrderReview() {
        dashboardTasksHelper.cleanUpAfterOrderReview(listedClaimWithFeeDue(), "DEFENDANT");

        InOrder cleanup = inOrder(taskListService, dashboardNotificationService);
        cleanup.verify(taskListService).makeProgressAbleTasksInactiveForCaseIdentifierAndRoleExcludingCategory(
            CCD_REFERENCE.toString(), "DEFENDANT", "Applications"
        );
        cleanup.verify(dashboardNotificationService).deleteByReferenceAndCitizenRole(CCD_REFERENCE.toString(), "DEFENDANT");
        cleanup.verifyNoMoreInteractions();
    }

    @Test
    void shouldPreserveClaimantFeeDuringOrderReview() {
        dashboardTasksHelper.cleanUpAfterOrderReview(listedClaimWithFeeDue(), "CLAIMANT");

        InOrder cleanup = inOrder(taskListService, dashboardNotificationService);
        cleanup.verify(taskListService).makeProgressAbleTasksInactiveForCaseIdentifierAndRole(
            CCD_REFERENCE.toString(), "CLAIMANT", "Applications", "Hearing.Fee.Pay"
        );
        cleanup.verify(dashboardNotificationService).deleteClaimantNotificationsExceptOutstandingHearingFee(CCD_REFERENCE.toString());
    }

    private CaseData listedClaimWithFeeDue() {
        return CaseDataBuilder.builder()
            .ccdCaseReference(CCD_REFERENCE)
            .applicant1Represented(YesOrNo.NO)
            .hearingDate(LocalDate.now(LONDON).plusWeeks(4))
            .hearingDueDate(LocalDate.now(LONDON).plusDays(1))
            .build();
    }

    private void verifyHearingFeePreserved(CaseData caseData) {
        dashboardTasksHelper.cleanUpAfterFinalOrder(caseData, "CLAIMANT");

        verify(dashboardNotificationService).deleteClaimantNotificationsExceptOutstandingHearingFee(CCD_REFERENCE.toString());
        verify(taskListService).makeProgressAbleTasksInactiveForCaseIdentifierAndRole(
            CCD_REFERENCE.toString(), "CLAIMANT", "Applications", "Hearing.Fee.Pay"
        );
    }

    private void verifyStandardClaimantCleanup(CaseData caseData) {
        dashboardTasksHelper.cleanUpAfterFinalOrder(caseData, "CLAIMANT");

        verify(dashboardNotificationService).deleteByReferenceAndCitizenRole(CCD_REFERENCE.toString(), "CLAIMANT");
        verify(taskListService).makeProgressAbleTasksInactiveForCaseIdentifierAndRoleExcludingCategory(
            CCD_REFERENCE.toString(), "CLAIMANT", "Applications"
        );
    }

    private CaseData caseData(String baseLocation, Long ccdCaseReference) {
        return new CaseDataBuilder()
            .ccdCaseReference(ccdCaseReference)
            .caseManagementLocation(new CaseLocationCivil().setBaseLocation(baseLocation))
            .build();
    }
}
