package uk.gov.hmcts.reform.civil.service.dashboardnotifications.djnondivergent;

import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.handler.callback.camunda.dashboardnotifications.DashboardScenarios;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.civil.service.dashboardnotifications.DashboardNotificationsParamsMapper;
import uk.gov.hmcts.reform.civil.service.dashboardnotifications.DashboardScenarioService;
import uk.gov.hmcts.reform.dashboard.services.DashboardScenariosService;

@Service
public class DjNonDivergentDefendantDashboardService extends DashboardScenarioService {

    private final FeatureToggleService toggleService;

    public DjNonDivergentDefendantDashboardService(DashboardScenariosService dashboardScenariosService,
                                                    DashboardNotificationsParamsMapper mapper,
                                                   FeatureToggleService toggleService) {
        super(dashboardScenariosService, mapper);
        this.toggleService = toggleService;
    }

    public void notifyDjNonDivergent(CaseData caseData, String authToken) {
        recordScenario(caseData, authToken);
    }

    @Override
    public String getScenario(CaseData caseData) {
        if (isBufferedRequest(caseData)
            && caseData.hasWelshDefaultJudgmentRequestAfterExtension()) {
            return DashboardScenarios.SCENARIO_AAA6_CLAIMANT_INTENT_CCJ_REQUESTED_DEFENDANT.getScenario();
        }
        return DashboardScenarios.SCENARIO_AAA6_JUDGMENT_ONLINE_DEFAULT_JUDGMENT_ISSUED_DEFENDANT.getScenario();
    }

    @Override
    public boolean shouldRecordScenario(CaseData caseData) {
        return caseData.isRespondent1LiP()
            && (!isBufferedRequest(caseData) || caseData.hasWelshDefaultJudgmentRequestAfterExtension());
    }

    private boolean isBufferedRequest(CaseData caseData) {
        return toggleService.isJudgmentBufferEnabled() && CaseState.JUDGMENT_REQUESTED.equals(caseData.getCcdState());
    }
}
