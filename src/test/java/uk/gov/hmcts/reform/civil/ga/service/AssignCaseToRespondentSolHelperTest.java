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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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

        boolean assignedAsSolicitors = helper.assignCaseToRespondentSolicitor(
            lipRespondentApplication(respondent("citizen", null)), GA_CASE_ID);

        verify(coreCaseUserService).assignCase(GA_CASE_ID, "citizen", null, DEFENDANT);
        assertThat(assignedAsSolicitors).isFalse();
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

        boolean assignedAsSolicitors = helper.assignCaseToRespondentSolicitor(
            lipRespondentApplication(
                respondent("claimantSol1", RESPONDENT_ORG),
                respondent("claimantSol2", RESPONDENT_ORG),
                respondent("oldDefendantCitizen", null)
            ),
            GA_CASE_ID
        );

        // The first solicitor is assigned before the loop and again inside it
        verify(coreCaseUserService, times(2))
            .assignCase(GA_CASE_ID, "claimantSol1", RESPONDENT_ORG, RESPONDENTSOLICITORONE);
        verify(coreCaseUserService).assignCase(GA_CASE_ID, "claimantSol2", RESPONDENT_ORG, RESPONDENTSOLICITORONE);
        verify(coreCaseUserService, never()).assignCase(any(), eq("oldDefendantCitizen"), any(), any());
        verify(coreCaseUserService, never()).assignCase(any(), any(), any(), eq(DEFENDANT));
        assertThat(assignedAsSolicitors).isTrue();
    }

    @Test
    void shouldNotAssignDefendantRole_whenRespondentHasSinceBecomeSolicitor() {
        parentCaseUsers(user("claimantCitizen", CLAIMANT), user("formerCitizen", RESPONDENTSOLICITORONE));

        helper.assignCaseToRespondentSolicitor(lipRespondentApplication(respondent("formerCitizen", null)), GA_CASE_ID);

        verify(coreCaseUserService).getUserRoles(PARENT_CASE_ID);
        verifyNoMoreInteractions(coreCaseUserService);
    }

    @Test
    void shouldAssignFirstRespondentAsCitizen_whenApplicationHasNoMainCaseLink() {
        GeneralApplicationCaseData application = lipRespondentApplication(respondent("citizen", null))
            .generalAppParentCaseLink(null);

        helper.assignCaseToRespondentSolicitor(application, GA_CASE_ID);

        verify(coreCaseUserService).assignCase(GA_CASE_ID, "citizen", null, DEFENDANT);
        verify(coreCaseUserService, never()).getUserRoles(any());
    }

    @Test
    void shouldAssignFirstRespondentAsCitizen_whenMainCaseLinkHasNoReference() {
        GeneralApplicationCaseData application = lipRespondentApplication(respondent("citizen", null))
            .generalAppParentCaseLink(new GeneralAppParentCaseLink());

        helper.assignCaseToRespondentSolicitor(application, GA_CASE_ID);

        verify(coreCaseUserService).assignCase(GA_CASE_ID, "citizen", null, DEFENDANT);
        verify(coreCaseUserService, never()).getUserRoles(any());
    }

    @Test
    void shouldAssignCitizenWithNoMainCaseRole_whenMainCaseRolesAreEmpty() {
        parentCaseUsers();

        helper.assignCaseToRespondentSolicitor(lipRespondentApplication(respondent("citizen", null)), GA_CASE_ID);

        verify(coreCaseUserService).assignCase(GA_CASE_ID, "citizen", null, DEFENDANT);
    }

    @Test
    void shouldAssignCitizenWithNoMainCaseRole_whenMainCaseRolesAreNotReturned() {
        when(coreCaseUserService.getUserRoles(PARENT_CASE_ID)).thenReturn(null);

        helper.assignCaseToRespondentSolicitor(lipRespondentApplication(respondent("citizen", null)), GA_CASE_ID);

        verify(coreCaseUserService).assignCase(GA_CASE_ID, "citizen", null, DEFENDANT);
    }

    @Test
    void shouldAssignOnlyRespondentWithNoMainCaseRole_whenOthersHoldSolicitorRoles() {
        parentCaseUsers(user("claimantCitizen", CLAIMANT), user("formerCitizen", RESPONDENTSOLICITORONE));

        boolean assignedAsSolicitors = helper.assignCaseToRespondentSolicitor(
            lipRespondentApplication(respondent("formerCitizen", null), respondent("unlinkedCitizen", null)),
            GA_CASE_ID
        );

        verify(coreCaseUserService).assignCase(GA_CASE_ID, "unlinkedCitizen", null, DEFENDANT);
        verify(coreCaseUserService, never()).assignCase(any(), eq("formerCitizen"), any(), any());
        assertThat(assignedAsSolicitors).isFalse();
    }

    @Test
    void shouldThrow_whenRepresentedRespondentsHaveNoOrganisation() {
        when(gaForLipService.isLipResp(any())).thenReturn(false);
        GeneralApplicationCaseData application = lipRespondentApplication(respondent("respondentSol", null));

        assertThatThrownBy(() -> helper.assignCaseToRespondentSolicitor(application, GA_CASE_ID))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining(GA_CASE_ID);
        verifyNoInteractions(coreCaseUserService);
    }

    @Test
    void shouldThrow_whenEveryRespondentSharesTheApplicantsOrganisation() {
        when(gaForLipService.isLipResp(any())).thenReturn(false);
        GeneralApplicationCaseData application = lipRespondentApplication(respondent("respondentSol", APPLICANT_ORG));

        assertThatThrownBy(() -> helper.assignCaseToRespondentSolicitor(application, GA_CASE_ID))
            .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(coreCaseUserService);
    }

    @Test
    void shouldAssignRepresentedRespondent_andSkipOneWithNoOrganisation() {
        when(gaForLipService.isLipResp(any())).thenReturn(false);

        boolean assignedAsSolicitors = helper.assignCaseToRespondentSolicitor(
            lipRespondentApplication(respondent("lipRespondent", null), respondent("respondentSol", RESPONDENT_ORG)),
            GA_CASE_ID
        );

        verify(coreCaseUserService, times(2))
            .assignCase(GA_CASE_ID, "respondentSol", RESPONDENT_ORG, RESPONDENTSOLICITORONE);
        verify(coreCaseUserService, never()).assignCase(any(), eq("lipRespondent"), any(), any());
        assertThat(assignedAsSolicitors).isFalse();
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
