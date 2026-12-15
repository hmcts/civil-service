package uk.gov.hmcts.reform.civil.service.dashboardnotifications.helper;

import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.dashboard.services.DashboardNotificationService;
import uk.gov.hmcts.reform.dashboard.services.TaskListService;

import java.time.LocalDate;
import java.time.ZoneId;

@Service
public class DashboardTasksHelper {

    private static final String APPLICATIONS = "Applications";
    private static final String CLAIMANT = "CLAIMANT";

    private final TaskListService taskListService;
    private final DashboardNotificationService dashboardNotificationService;

    public DashboardTasksHelper(TaskListService taskListService,
                                DashboardNotificationService dashboardNotificationService) {
        this.taskListService = taskListService;
        this.dashboardNotificationService = dashboardNotificationService;
    }

    public void deleteNotificationAndInactiveTasksForClaimant(CaseData caseData) {
        deleteNotificationAndInactiveTasksForRole(caseData, CLAIMANT);
    }

    public void deleteNotificationAndInactiveTasksForDefendant(CaseData caseData) {
        deleteNotificationAndInactiveTasksForRole(caseData, "DEFENDANT");
    }

    public void cleanUpAfterFinalOrder(CaseData caseData, String citizenRole) {
        String reference = caseData.getCcdCaseReference().toString();
        boolean keepFee = shouldPreserveHearingFee(caseData, citizenRole);
        deleteOrderNotifications(reference, citizenRole, keepFee);
        deactivateOrderTasks(reference, citizenRole, keepFee);
    }

    public void cleanUpAfterOrderReview(CaseData caseData, String citizenRole) {
        String reference = caseData.getCcdCaseReference().toString();
        boolean keepFee = shouldPreserveHearingFee(caseData, citizenRole);
        deactivateOrderTasks(reference, citizenRole, keepFee);
        deleteOrderNotifications(reference, citizenRole, keepFee);
    }

    private void deleteOrderNotifications(String reference, String citizenRole, boolean keepFee) {
        if (keepFee) {
            dashboardNotificationService.deleteClaimantNotificationsExceptOutstandingHearingFee(reference);
        } else {
            dashboardNotificationService.deleteByReferenceAndCitizenRole(reference, citizenRole);
        }
    }

    private void deactivateOrderTasks(String reference, String citizenRole, boolean keepFee) {
        if (keepFee) {
            taskListService.makeProgressAbleTasksInactiveForCaseIdentifierAndRole(
                reference, citizenRole, APPLICATIONS, "Hearing.Fee.Pay"
            );
        } else {
            taskListService.makeProgressAbleTasksInactiveForCaseIdentifierAndRoleExcludingCategory(reference, citizenRole, APPLICATIONS);
        }
    }

    private boolean shouldPreserveHearingFee(CaseData caseData, String citizenRole) {
        return CLAIMANT.equals(citizenRole) && caseData.isApplicant1NotRepresented()
            && caseData.getHearingDate() != null
            && caseData.getHearingDueDate() != null
            && !caseData.getHearingDueDate().isBefore(LocalDate.now(ZoneId.of("Europe/London")))
            && !caseData.isHearingFeePaid();
    }

    private void deleteNotificationAndInactiveTasksForRole(CaseData caseData, String citizenRole) {
        dashboardNotificationService.deleteByReferenceAndCitizenRole(
            caseData.getCcdCaseReference().toString(),
            citizenRole
        );

        taskListService.makeProgressAbleTasksInactiveForCaseIdentifierAndRoleExcludingCategory(
            caseData.getCcdCaseReference().toString(),
            citizenRole,
            APPLICATIONS
        );
    }
}
