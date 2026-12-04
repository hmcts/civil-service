package uk.gov.hmcts.reform.civil.ga.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.CaseAssignmentUserRole;
import uk.gov.hmcts.reform.ccd.client.model.CaseAssignmentUserRolesResource;
import uk.gov.hmcts.reform.civil.enums.CaseRole;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.model.GeneralAppParentCaseLink;
import uk.gov.hmcts.reform.civil.model.genapplication.GASolicitorDetailsGAspec;
import uk.gov.hmcts.reform.civil.service.CoreCaseUserService;

import java.util.Arrays;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.APPLICANTSOLICITORONE;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.CLAIMANT;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.DEFENDANT;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.RESPONDENTSOLICITORONE;
import static uk.gov.hmcts.reform.civil.utils.ElementUtils.wrapElements;

@ExtendWith(MockitoExtension.class)
class AssignCaseToRespondentSolHelperTest {

    private static final String GA_CASE_ID = "1111";
    private static final String PARENT_CASE_ID = "2222";
    private static final String APPLICANT_ORG = "APPORG";
    private static final String RESPONDENT_ORG = "RESPORG";

    @Mock
    private CoreCaseUserService coreCaseUserService;
    @Mock
    private GaForLipService gaForLipService;
    @InjectMocks
    private AssignCaseToRespondentSolHelper helper;

    @BeforeEach
    void setUp() {
        when(gaForLipService.isLipResp(any())).thenReturn(true);
    }

    @Test
    void shouldAssignDefendantRole_whenRespondentIsCitizenOnMainCase() {
        parentCaseUsers(user("citizen", DEFENDANT), user("claimantSol", APPLICANTSOLICITORONE));

        helper.assignCaseToRespondentSolicitor(lipRespondentApplication(respondent("citizen", null)), GA_CASE_ID);

        verify(coreCaseUserService).assignCase(GA_CASE_ID, "citizen", null, DEFENDANT);
    }

    @Test
    void shouldAssignDefendantRoleToCitizen_whenSolicitorIsListedFirst() {
        parentCaseUsers(user("claimantCitizen", CLAIMANT), user("defendantSol", RESPONDENTSOLICITORONE));

        helper.assignCaseToRespondentSolicitor(
            lipRespondentApplication(respondent("defendantSol", RESPONDENT_ORG), respondent("claimantCitizen", null)),
            GA_CASE_ID
        );

        verify(coreCaseUserService).assignCase(GA_CASE_ID, "claimantCitizen", null, DEFENDANT);
        verify(coreCaseUserService, never()).assignCase(any(), eq("defendantSol"), any(), any());
    }

    @Test
    void shouldAssignSolicitorRoles_whenOnlyCitizenIsLeftOverOnRepresentedSide() {
        parentCaseUsers(
            user("claimantSol1", APPLICANTSOLICITORONE),
            user("claimantSol2", APPLICANTSOLICITORONE),
            user("oldDefendantCitizen", DEFENDANT),
            user("defendantSol", RESPONDENTSOLICITORONE)
        );

        helper.assignCaseToRespondentSolicitor(
            lipRespondentApplication(
                respondent("claimantSol1", RESPONDENT_ORG),
                respondent("claimantSol2", RESPONDENT_ORG),
                respondent("oldDefendantCitizen", null)
            ),
            GA_CASE_ID
        );

        verify(coreCaseUserService, atLeastOnce()).assignCase(GA_CASE_ID, "claimantSol1", RESPONDENT_ORG, RESPONDENTSOLICITORONE);
        verify(coreCaseUserService).assignCase(GA_CASE_ID, "claimantSol2", RESPONDENT_ORG, RESPONDENTSOLICITORONE);
        verify(coreCaseUserService, never()).assignCase(any(), eq("oldDefendantCitizen"), any(), any());
        verify(coreCaseUserService, never()).assignCase(any(), any(), any(), eq(DEFENDANT));
    }

    @Test
    void shouldNotAssignDefendantRole_whenRespondentHasSinceBecomeSolicitor() {
        parentCaseUsers(user("claimantCitizen", CLAIMANT), user("formerCitizen", RESPONDENTSOLICITORONE));

        helper.assignCaseToRespondentSolicitor(lipRespondentApplication(respondent("formerCitizen", null)), GA_CASE_ID);

        verify(coreCaseUserService).getUserRoles(PARENT_CASE_ID);
        verifyNoMoreInteractions(coreCaseUserService);
    }

    private void parentCaseUsers(CaseAssignmentUserRole... users) {
        when(coreCaseUserService.getUserRoles(PARENT_CASE_ID)).thenReturn(
            CaseAssignmentUserRolesResource.builder().caseAssignmentUserRoles(Arrays.asList(users)).build());
    }

    private CaseAssignmentUserRole user(String userId, CaseRole caseRole) {
        return CaseAssignmentUserRole.builder()
            .caseDataId(PARENT_CASE_ID)
            .userId(userId)
            .caseRole(caseRole.getFormattedName())
            .build();
    }

    private GASolicitorDetailsGAspec respondent(String userId, String orgId) {
        return new GASolicitorDetailsGAspec().setId(userId).setOrganisationIdentifier(orgId);
    }

    private GeneralApplicationCaseData lipRespondentApplication(GASolicitorDetailsGAspec... respondents) {
        return new GeneralApplicationCaseData()
            .isGaRespondentOneLip(YesOrNo.YES)
            .isMultiParty(YesOrNo.NO)
            .generalAppParentCaseLink(new GeneralAppParentCaseLink().setCaseReference(PARENT_CASE_ID))
            .generalAppApplnSolicitor(new GASolicitorDetailsGAspec().setId("applicant").setOrganisationIdentifier(APPLICANT_ORG))
            .generalAppRespondentSolicitors(wrapElements(List.of(respondents)));
    }
}
