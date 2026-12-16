package uk.gov.hmcts.reform.civil.ga.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.ga.client.DashboardApiClient;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.utils.DocUploadUtils;
import uk.gov.hmcts.reform.civil.ga.utils.JudicialDecisionNotificationUtil;
import uk.gov.hmcts.reform.dashboard.data.ScenarioRequestParams;

import java.util.ArrayList;
import java.util.List;

import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;
import static uk.gov.hmcts.reform.civil.ga.utils.RespondentsResponsesUtil.isRespondentsResponseSatisfied;
import static uk.gov.hmcts.reform.civil.handler.callback.camunda.dashboardnotifications.DashboardScenarios.SCENARIO_AAA6_APPLICANT_PROCEED_OFFLINE_APPLICANT;
import static uk.gov.hmcts.reform.civil.handler.callback.camunda.dashboardnotifications.DashboardScenarios.SCENARIO_AAA6_APPLICANT_PROCEED_OFFLINE_RESPONDENT;
import static uk.gov.hmcts.reform.civil.handler.callback.camunda.dashboardnotifications.DashboardScenarios.SCENARIO_AAA6_GENERAL_APPLICATION_RESPONSE_SUBMITTED_APPLICANT;
import static uk.gov.hmcts.reform.civil.handler.callback.camunda.dashboardnotifications.DashboardScenarios.SCENARIO_AAA6_GENERAL_APPLICATION_RESPONSE_SUBMITTED_RESPONDENT;
import static uk.gov.hmcts.reform.civil.handler.callback.camunda.dashboardnotifications.DashboardScenarios.SCENARIO_AAA6_GENERAL_APPLICATION_SUBMITTED_DELETE_RESPONDENT;
import static uk.gov.hmcts.reform.civil.handler.callback.camunda.dashboardnotifications.DashboardScenarios.SCENARIO_OTHER_PARTY_UPLOADED_DOC_APPLICANT;
import static uk.gov.hmcts.reform.civil.handler.callback.camunda.dashboardnotifications.DashboardScenarios.SCENARIO_OTHER_PARTY_UPLOADED_DOC_RESPONDENT;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocUploadDashboardNotificationService {

    public static final String APPLICANT = "APPLICANT";
    public static final String RESPONDENT = "RESPONDENT";
    private final DashboardApiClient dashboardApiClient;
    private final GaForLipService gaForLipService;
    private final GaDashboardNotificationsParamsMapper mapper;

    public void createDashboardNotification(GeneralApplicationCaseData caseData, String role, String authToken, boolean itsUploadAddlDocEvent) {

        if (isWithNoticeOrConsent(caseData)) {
            log.info(
                "Case {} is with notice or consent and the dashboard service is enabled",
                caseData.getCcdCaseReference()
            );
            List<String> scenarios = getDashboardScenario(role, caseData, itsUploadAddlDocEvent);
            ScenarioRequestParams scenarioParams = new ScenarioRequestParams(mapper.mapCaseDataToParams(
                caseData));

            scenarios.forEach(scenario -> dashboardApiClient.recordScenario(
                caseData.getCcdCaseReference().toString(),
                scenario,
                authToken,
                scenarioParams
            ));
        }
    }

    public void createResponseDashboardNotification(GeneralApplicationCaseData caseData, String role, String authToken) {

        if ((role.equalsIgnoreCase(APPLICANT)
            || (isWithNoticeOrConsent(caseData) && role.equalsIgnoreCase(RESPONDENT)))) {
            String scenario = getResponseDashboardScenario(role, caseData);
            ScenarioRequestParams scenarioParams = new ScenarioRequestParams(mapper.mapCaseDataToParams(
                caseData));
            if (scenario != null) {
                dashboardApiClient.recordScenario(
                    caseData.getCcdCaseReference().toString(),
                    scenario,
                    authToken,
                    scenarioParams
                );
            }
        }
    }

    private String getResponseDashboardScenario(String role, GeneralApplicationCaseData caseData) {
        if (role.equalsIgnoreCase(APPLICANT) && gaForLipService.isLipApp(caseData)) {
            return SCENARIO_AAA6_GENERAL_APPLICATION_RESPONSE_SUBMITTED_APPLICANT.getScenario();
        } else if (role.equalsIgnoreCase(RESPONDENT) && gaForLipService.isLipResp(caseData)) {
            return SCENARIO_AAA6_GENERAL_APPLICATION_RESPONSE_SUBMITTED_RESPONDENT.getScenario();
        }
        return null;
    }

    public void clearVaryResponsePrompt(GeneralApplicationCaseData caseData, String authToken) {
        // The prompt is shared by the respondent role. Keep it while another response is due.
        boolean hasLipRespondent = gaForLipService.isLipResp(caseData)
            || (YES.equals(caseData.getIsMultiParty()) && YES.equals(caseData.getIsGaRespondentTwoLip()));
        if (hasLipRespondent && isRespondentsResponseSatisfied(caseData, caseData)) {
            dashboardApiClient.recordScenario(
                caseData.getCcdCaseReference().toString(),
                SCENARIO_AAA6_GENERAL_APPLICATION_SUBMITTED_DELETE_RESPONDENT.getScenario(),
                authToken,
                new ScenarioRequestParams(mapper.mapCaseDataToParams(caseData))
            );
        }
    }

    public void createOfflineResponseDashboardNotification(GeneralApplicationCaseData caseData, String role, String authToken) {

        String scenario = getResponseOfflineDashboardScenario(role, caseData, authToken);
        ScenarioRequestParams scenarioParams = new ScenarioRequestParams(mapper.mapCaseDataToParams(
            caseData));
        if (scenario != null) {
            dashboardApiClient.recordScenario(
                caseData.getCcdCaseReference().toString(),
                scenario,
                authToken,
                scenarioParams
            );
        }
    }

    private String getResponseOfflineDashboardScenario(String role, GeneralApplicationCaseData caseData, String authToken) {
        if (role.equalsIgnoreCase(RESPONDENT)) {
            dashboardApiClient.deleteNotificationsForCaseIdentifierAndRole(
                caseData.getCcdCaseReference().toString(),
                RESPONDENT, authToken
            );
            return SCENARIO_AAA6_APPLICANT_PROCEED_OFFLINE_RESPONDENT.getScenario();
        } else if (role.equalsIgnoreCase(APPLICANT)) {
            dashboardApiClient.deleteNotificationsForCaseIdentifierAndRole(
                caseData.getCcdCaseReference().toString(),
                APPLICANT, authToken
            );
            return SCENARIO_AAA6_APPLICANT_PROCEED_OFFLINE_APPLICANT.getScenario();
        }
        return null;
    }

    private List<String> getDashboardScenario(String role, GeneralApplicationCaseData caseData, boolean itsUploadAddlDocEvent) {
        List<String> scenarios = new ArrayList<>();
        if (DocUploadUtils.APPLICANT.equals(role) && gaForLipService.isLipResp(caseData)) {
            scenarios.add(SCENARIO_OTHER_PARTY_UPLOADED_DOC_RESPONDENT.getScenario());
        } else if (DocUploadUtils.RESPONDENT_ONE.equals(role) && gaForLipService.isLipApp(caseData)) {
            if (itsUploadAddlDocEvent
                && caseData.isUrgent()
                && caseData.getIsGaRespondentOneLip() == YesOrNo.NO) {
                scenarios.add(SCENARIO_AAA6_GENERAL_APPLICATION_RESPONSE_SUBMITTED_APPLICANT.getScenario());
            }
            scenarios.add(SCENARIO_OTHER_PARTY_UPLOADED_DOC_APPLICANT.getScenario());
        }
        return scenarios;
    }

    private boolean isWithNoticeOrConsent(GeneralApplicationCaseData caseData) {
        return JudicialDecisionNotificationUtil.isWithNotice(caseData)
            || caseData.getGeneralAppConsentOrder() == YES;
    }
}
