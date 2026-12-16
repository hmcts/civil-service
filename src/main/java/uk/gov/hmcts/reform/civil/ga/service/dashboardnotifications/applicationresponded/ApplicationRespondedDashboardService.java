package uk.gov.hmcts.reform.civil.ga.service.dashboardnotifications.applicationresponded;

import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.service.DocUploadDashboardNotificationService;
import uk.gov.hmcts.reform.civil.ga.service.GaForLipService;

import static uk.gov.hmcts.reform.civil.ga.service.flowstate.GaFlowPredicate.isDefendantVaryApplication;

@Service
public class ApplicationRespondedDashboardService {

    private final DocUploadDashboardNotificationService dashboardNotificationService;
    private final GaForLipService gaForLipService;

    public ApplicationRespondedDashboardService(DocUploadDashboardNotificationService dashboardNotificationService,
                                                GaForLipService gaForLipService) {
        this.dashboardNotificationService = dashboardNotificationService;
        this.gaForLipService = gaForLipService;
    }

    public void notifyApplicationResponded(GeneralApplicationCaseData caseData, String authToken) {
        // The standard notice promises judicial review. The heritage callback sends the offline notice.
        if (isDefendantVaryApplication(caseData)) {
            dashboardNotificationService.clearVaryResponsePrompt(caseData, authToken);
            return;
        }

        if (gaForLipService.isLipApp(caseData)) {
            dashboardNotificationService.createResponseDashboardNotification(
                caseData, DocUploadDashboardNotificationService.APPLICANT, authToken);
        }
        if (gaForLipService.isLipResp(caseData)) {
            dashboardNotificationService.createResponseDashboardNotification(
                caseData, DocUploadDashboardNotificationService.RESPONDENT, authToken);
        }
    }
}
