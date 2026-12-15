package uk.gov.hmcts.reform.civil.service.dashboardnotifications.finalorder;

import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.service.dashboardnotifications.DashboardNotificationsParamsMapper;
import uk.gov.hmcts.reform.civil.service.dashboardnotifications.DashboardScenarioService;
import uk.gov.hmcts.reform.civil.service.dashboardnotifications.helper.DashboardNotificationHelper;
import uk.gov.hmcts.reform.civil.service.dashboardnotifications.helper.DashboardTasksHelper;
import uk.gov.hmcts.reform.dashboard.services.DashboardScenariosService;

import static uk.gov.hmcts.reform.civil.handler.callback.camunda.dashboardnotifications.DashboardScenarios.SCENARIO_AAA6_UPDATE_DASHBOARD_CLAIMANT_TASK_LIST_UPLOAD_DOCUMENTS_FINAL_ORDERS;
import static uk.gov.hmcts.reform.civil.handler.callback.camunda.dashboardnotifications.DashboardScenarios.SCENARIO_AAA6_UPDATE_TASK_LIST_TRIAL_READY_FINALS_ORDERS_CLAIMANT;

@Service
public class FinalOrderClaimantDashboardService extends DashboardScenarioService {

    private final DashboardNotificationHelper dashboardDecisionHelper;
    private final DashboardTasksHelper dashboardTasksHelper;

    protected FinalOrderClaimantDashboardService(DashboardScenariosService dashboardScenariosService,
                                                 DashboardNotificationsParamsMapper mapper,
                                                 DashboardNotificationHelper dashboardDecisionHelper,
                                                 DashboardTasksHelper dashboardTasksHelper) {
        super(dashboardScenariosService, mapper);
        this.dashboardDecisionHelper = dashboardDecisionHelper;
        this.dashboardTasksHelper = dashboardTasksHelper;
    }

    public void notifyFinalOrder(CaseData caseData, String authToken) {
        recordScenario(caseData, authToken);
    }

    @Override
    protected String getScenario(CaseData caseData) {

        if (shouldRecordScenario(caseData)) {
            dashboardTasksHelper.cleanUpAfterFinalOrder(caseData, CLAIMANT_ROLE);
        } else {
            dashboardTasksHelper.deleteNotificationAndInactiveTasksForClaimant(caseData);
        }

        final String scenario;

        if (dashboardDecisionHelper.isOrderMadeFastTrackTrialNotRespondedClaimant(caseData)) {
            scenario = SCENARIO_AAA6_UPDATE_TASK_LIST_TRIAL_READY_FINALS_ORDERS_CLAIMANT.getScenario();
        } else {
            scenario = SCENARIO_AAA6_UPDATE_DASHBOARD_CLAIMANT_TASK_LIST_UPLOAD_DOCUMENTS_FINAL_ORDERS.getScenario();
        }

        return scenario;
    }

    @Override
    protected boolean shouldRecordScenario(CaseData caseData) {
        return caseData.isApplicant1NotRepresented()
            && dashboardDecisionHelper.isDashBoardEnabledForCase(caseData);
    }
}
