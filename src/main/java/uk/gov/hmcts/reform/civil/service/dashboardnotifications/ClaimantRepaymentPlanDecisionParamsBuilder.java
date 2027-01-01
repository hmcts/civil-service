package uk.gov.hmcts.reform.civil.service.dashboardnotifications;

import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.model.CaseData;

import java.util.HashMap;

@Component
public class ClaimantRepaymentPlanDecisionParamsBuilder extends DashboardNotificationsParamsBuilder {

    @Override
    public void addParams(CaseData caseData, HashMap<String, Object> params) {
        params.put("claimantRepaymentPlanDecision", getClaimantRepaymentPlanDecision(caseData));
        params.put("claimantRepaymentPlanDecisionCy", getClaimantRepaymentPlanDecisionCy(caseData));
        if (!caseData.hasWelshDefaultJudgmentRequestAfterExtension()) {
            String link = "<a href=\"{VIEW_CCJ_REPAYMENT_PLAN_CLAIMANT}\" class=\"govuk-link\">";
            params.put("repaymentPlanSentenceEn", "You %s the %srepayment plan</a>. "
                .formatted(getClaimantRepaymentPlanDecision(caseData), link));
            params.put("repaymentPlanSentenceCy", "Rydych wedi %s y %scynllun ad-dalu</a>. "
                .formatted(getClaimantRepaymentPlanDecisionCy(caseData), link));
        }
    }
}
