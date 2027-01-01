package uk.gov.hmcts.reform.civil.controllers.dashboard.scenarios.claimant;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import uk.gov.hmcts.reform.civil.controllers.DashboardBaseIntegrationTest;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.citizenui.CaseDataLiP;
import uk.gov.hmcts.reform.civil.model.citizenui.RespondentLiPResponse;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.dashboardnotifications.djnondivergent.DjNonDivergentClaimantDashboardService;
import uk.gov.hmcts.reform.civil.service.dashboardnotifications.djnondivergent.DjNonDivergentDefendantDashboardService;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DefaultJudgmentAfterWelshExtensionTest extends DashboardBaseIntegrationTest {

    @Autowired
    private DjNonDivergentClaimantDashboardService claimantService;
    @Autowired
    private DjNonDivergentDefendantDashboardService defendantService;

    @ParameterizedTest
    @EnumSource(YesOrNo.class)
    void showsRequestedNoticesToLipParties(YesOrNo claimantRepresented) throws Exception {
        when(featureToggleService.isJudgmentBufferEnabled()).thenReturn(true);
        CaseData caseData = CaseDataBuilder.builder().atStateJudgmentRequested()
            .applicant1Represented(claimantRepresented)
            .respondent1Represented(YesOrNo.NO)
            .build();
        caseData.setJoDJCreatedDate(caseData.getRespondent1ResponseDeadline().plusDays(1));
        caseData.setRespondent1TimeExtensionDate(caseData.getRespondent1ResponseDeadline().minusWeeks(2));
        caseData.setCaseDataLiP(new CaseDataLiP().setRespondent1LiPResponse(
            new RespondentLiPResponse().setRespondent1ResponseLanguage("WELSH")));
        String reference = caseData.getCcdCaseReference().toString();

        claimantService.notifyDjNonDivergent(caseData, BEARER_TOKEN);
        defendantService.notifyDjNonDivergent(caseData, BEARER_TOKEN);

        var claimant = doGet(BEARER_TOKEN, GET_NOTIFICATIONS_URL, reference, "CLAIMANT").andExpect(status().isOk());
        if (claimantRepresented == YesOrNo.NO) {
            claimant.andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].descriptionEn").value(
                    "<p class=\"govuk-body\">When we've processed the request, we'll post a copy of the judgment to you.</p>"))
                .andExpect(jsonPath("$[0].descriptionCy").value(
                    "<p class=\"govuk-body\">Pan fyddwn wedi prosesu’r cais, byddwn yn anfon copi o’r dyfarniad drwy’r post atoch chi.</p>"));
        } else {
            claimant.andExpect(jsonPath("$", hasSize(0)));
        }
        doGet(BEARER_TOKEN, GET_NOTIFICATIONS_URL, reference, "DEFENDANT").andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1)))
            .andExpect(jsonPath("$[0].titleEn", containsString("has requested a County Court Judgment")));
    }
}
