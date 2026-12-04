package uk.gov.hmcts.reform.civil.ga.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import uk.gov.hmcts.reform.ccd.client.model.CaseAssignmentUserRole;
import uk.gov.hmcts.reform.ccd.client.model.CaseAssignmentUserRolesResource;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.model.common.Element;
import uk.gov.hmcts.reform.civil.model.genapplication.GASolicitorDetailsGAspec;
import uk.gov.hmcts.reform.civil.service.CoreCaseUserService;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static uk.gov.hmcts.reform.civil.enums.CaseRole.APPLICANTSOLICITORONE;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.CLAIMANT;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.DEFENDANT;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.RESPONDENTSOLICITORONE;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.RESPONDENTSOLICITORTWO;

@Service
@RequiredArgsConstructor
@Slf4j
public class AssignCaseToRespondentSolHelper {

    private final CoreCaseUserService coreCaseUserService;
    private final GaForLipService gaForLipService;

    private static final int FIRST_SOLICITOR = 0;

    public void assignCaseToRespondentSolicitor(GeneralApplicationCaseData caseData, String caseId) {

        /*
         * Assign case respondent solicitors if judge uncloak the application
         * */
        if (CollectionUtils.isEmpty(caseData.getGeneralAppRespondentSolicitors())) {
            return;
        }
        if (gaForLipService.isLipResp(caseData)) {
            assignLipRespondent(caseData, caseId);
        } else {
            assignRespondentSolicitors(caseData, caseId);
        }
    }

    /**
     * Gives the citizen role to the respondent who is a citizen on the main case now. The respondent list is copied
     * from the main case when the application is made, so it can hold a user who has since become, or always was, a
     * solicitor for that party. Role assignment rejects the citizen role for those users and the event fails, so
     * when no respondent is a citizen the respondents with an organisation are assigned as solicitors instead.
     */
    private void assignLipRespondent(GeneralApplicationCaseData caseData, String caseId) {
        String parentCaseId = caseData.getGeneralAppParentCaseLink().getCaseReference();
        Set<String> citizenUserIds = currentCitizenUserIds(parentCaseId);
        Optional<GASolicitorDetailsGAspec> lipRespondent = caseData.getGeneralAppRespondentSolicitors().stream()
            .map(Element::getValue)
            .filter(respondent -> citizenUserIds.contains(respondent.getId()))
            .findFirst();

        if (lipRespondent.isPresent()) {
            log.info("Assigning GA for Lip case {} to respondent: {}", caseId, lipRespondent.get().getId());
            coreCaseUserService.assignCase(caseId, lipRespondent.get().getId(), null, DEFENDANT);
            return;
        }

        log.warn("GA case {} has an unrepresented respondent but none of its respondents is a citizen on main case {}; "
                     + "assigning respondents with an organisation as solicitors", caseId, parentCaseId);
        assignRespondentSolicitors(caseData, caseId);
    }

    /**
     * Users holding [CLAIMANT] or [DEFENDANT] on the main case, ignoring a citizen left behind on a side that now has
     * a solicitor.
     */
    private Set<String> currentCitizenUserIds(String parentCaseId) {
        List<CaseAssignmentUserRole> assignments = Optional.ofNullable(coreCaseUserService.getUserRoles(parentCaseId))
            .map(CaseAssignmentUserRolesResource::getCaseAssignmentUserRoles)
            .orElse(Collections.emptyList());
        boolean claimantRepresented = hasRole(assignments, APPLICANTSOLICITORONE.getFormattedName());
        boolean defendantRepresented = hasRole(assignments, RESPONDENTSOLICITORONE.getFormattedName());
        return assignments.stream()
            .filter(assignment -> (!claimantRepresented && CLAIMANT.getFormattedName().equals(assignment.getCaseRole()))
                || (!defendantRepresented && DEFENDANT.getFormattedName().equals(assignment.getCaseRole())))
            .map(CaseAssignmentUserRole::getUserId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    }

    private boolean hasRole(List<CaseAssignmentUserRole> assignments, String caseRole) {
        return assignments.stream().anyMatch(assignment -> caseRole.equals(assignment.getCaseRole()));
    }

    private void assignRespondentSolicitors(GeneralApplicationCaseData caseData, String caseId) {
        String applicantOrgId = Optional.ofNullable(caseData.getGeneralAppApplnSolicitor())
            .map(GASolicitorDetailsGAspec::getOrganisationIdentifier)
            .orElse(null);
        List<Element<GASolicitorDetailsGAspec>> respondentSolList = caseData.getGeneralAppRespondentSolicitors().stream()
            .filter(respondent -> respondent.getValue().getOrganisationIdentifier() != null
                && !respondent.getValue().getOrganisationIdentifier().equalsIgnoreCase(applicantOrgId))
            .toList();
        if (respondentSolList.isEmpty()) {
            log.warn("GA case {} has no respondent solicitors with an organisation to assign", caseId);
            return;
        }

        GASolicitorDetailsGAspec respondentSolicitor1 = respondentSolList.get(FIRST_SOLICITOR).getValue();
        log.info("Assigning case {} to first respondent solicitor 1: {}", caseId, respondentSolicitor1.getId());
        coreCaseUserService.assignCase(caseId, respondentSolicitor1.getId(),
            respondentSolicitor1.getOrganisationIdentifier(), RESPONDENTSOLICITORONE);
        for (Element<GASolicitorDetailsGAspec> respSolElement : respondentSolList) {
            GASolicitorDetailsGAspec respondentSolicitor = respSolElement.getValue();
            if (respondentSolicitor1.getOrganisationIdentifier()
                .equalsIgnoreCase(respondentSolicitor.getOrganisationIdentifier())) {
                log.info("Assigning case {} to respondent solicitor: {}", caseId, respondentSolicitor.getId());
                coreCaseUserService.assignCase(caseId, respondentSolicitor.getId(),
                    respondentSolicitor.getOrganisationIdentifier(), RESPONDENTSOLICITORONE);
            } else if (YesOrNo.YES.equals(caseData.getIsMultiParty())) {
                log.info("Assigning case {} to respondent solicitor2: {}", caseId, respondentSolicitor.getId());
                coreCaseUserService.assignCase(caseId, respondentSolicitor.getId(),
                    respondentSolicitor.getOrganisationIdentifier(), RESPONDENTSOLICITORTWO);
            }
        }
    }
}
