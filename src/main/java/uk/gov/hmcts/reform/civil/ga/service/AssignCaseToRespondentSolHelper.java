package uk.gov.hmcts.reform.civil.ga.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import uk.gov.hmcts.reform.ccd.client.model.CaseAssignmentUserRole;
import uk.gov.hmcts.reform.ccd.client.model.CaseAssignmentUserRolesResource;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.model.GeneralAppParentCaseLink;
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

    /**
     * Gives the respondents access to the application.
     *
     * @return true when the application says the respondent is unrepresented but the respondents were assigned as
     *     solicitors instead. The caller should then set isGaRespondentOneLip to NO, so the solicitors don't get the
     *     LiP notifications and documents.
     */
    public boolean assignCaseToRespondentSolicitor(GeneralApplicationCaseData caseData, String caseId) {

        /*
         * Assign case respondent solicitors if judge uncloak the application
         * */
        if (CollectionUtils.isEmpty(caseData.getGeneralAppRespondentSolicitors())) {
            return false;
        }
        if (gaForLipService.isLipResp(caseData)) {
            return assignLipRespondent(caseData, caseId);
        }
        if (!assignRespondentSolicitors(caseData, caseId)) {
            throw new IllegalStateException(String.format(
                "GA case %s has no respondent solicitor with an organisation to assign", caseId));
        }
        return false;
    }

    /**
     * Gives the citizen role to the respondent who is a citizen on the main case now. The respondent list is copied
     * from the main case when the application is made, so it can hold a user who has since become, or always was, a
     * solicitor for that party. Role assignment rejects the citizen role for those users and the event fails, so
     * when no respondent is a citizen the respondents with an organisation are assigned as solicitors instead.
     *
     * <p>This also runs inside the judge's decision event, so it does not throw when nobody fits. If the main case
     * cannot be read, or none of its roles match, the citizen role goes to a respondent with no role on the main
     * case, as it did before these checks: a user known to be a solicitor there is never given it.</p>
     *
     * @return true when the respondents were assigned as solicitors
     */
    private boolean assignLipRespondent(GeneralApplicationCaseData caseData, String caseId) {
        List<GASolicitorDetailsGAspec> respondents = caseData.getGeneralAppRespondentSolicitors().stream()
            .map(Element::getValue)
            .toList();
        String parentCaseId = Optional.ofNullable(caseData.getGeneralAppParentCaseLink())
            .map(GeneralAppParentCaseLink::getCaseReference)
            .orElse(null);
        if (parentCaseId == null) {
            log.warn("GA case {} has no main case reference; assigning its first respondent as the citizen", caseId);
            assignCitizen(caseId, respondents.get(FIRST_SOLICITOR));
            return false;
        }

        List<CaseAssignmentUserRole> assignments = mainCaseAssignments(parentCaseId);
        Set<String> citizenUserIds = currentCitizenUserIds(assignments);
        Optional<GASolicitorDetailsGAspec> lipRespondent = respondents.stream()
            .filter(respondent -> citizenUserIds.contains(respondent.getId()))
            .findFirst();
        if (lipRespondent.isPresent()) {
            assignCitizen(caseId, lipRespondent.get());
            return false;
        }

        log.warn("GA case {} has an unrepresented respondent but none of its respondents is a citizen on main case {}; "
                     + "assigning respondents with an organisation as solicitors", caseId, parentCaseId);
        if (assignRespondentSolicitors(caseData, caseId)) {
            return true;
        }

        Set<String> mainCaseUserIds = assignments.stream()
            .map(CaseAssignmentUserRole::getUserId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
        Optional<GASolicitorDetailsGAspec> respondentWithNoMainCaseRole = respondents.stream()
            .filter(respondent -> respondent.getId() != null && !mainCaseUserIds.contains(respondent.getId()))
            .findFirst();
        if (respondentWithNoMainCaseRole.isPresent()) {
            log.warn("GA case {}: no respondent matches a role on main case {}; assigning respondent {}, who has no role "
                         + "there, as the citizen", caseId, parentCaseId, respondentWithNoMainCaseRole.get().getId());
            assignCitizen(caseId, respondentWithNoMainCaseRole.get());
            return false;
        }

        log.error("GA case {}: no respondent can be assigned. Each holds a role on main case {} that does not fit this "
                      + "application, and none has an organisation", caseId, parentCaseId);
        return false;
    }

    private void assignCitizen(String caseId, GASolicitorDetailsGAspec respondent) {
        log.info("Assigning GA for Lip case {} to respondent: {}", caseId, respondent.getId());
        coreCaseUserService.assignCase(caseId, respondent.getId(), null, DEFENDANT);
    }

    private List<CaseAssignmentUserRole> mainCaseAssignments(String parentCaseId) {
        return Optional.ofNullable(coreCaseUserService.getUserRoles(parentCaseId))
            .map(CaseAssignmentUserRolesResource::getCaseAssignmentUserRoles)
            .orElse(Collections.emptyList());
    }

    /**
     * Users holding [CLAIMANT] or [DEFENDANT] on the main case, ignoring a citizen left behind on a side that now has
     * a solicitor.
     */
    private Set<String> currentCitizenUserIds(List<CaseAssignmentUserRole> assignments) {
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

    /**
     * Assigns the respondents that have an organisation other than the applicant's. Returns false, having assigned
     * nobody, when there are none.
     */
    private boolean assignRespondentSolicitors(GeneralApplicationCaseData caseData, String caseId) {
        String applicantOrgId = Optional.ofNullable(caseData.getGeneralAppApplnSolicitor())
            .map(GASolicitorDetailsGAspec::getOrganisationIdentifier)
            .orElse(null);
        List<Element<GASolicitorDetailsGAspec>> respondentSolList = caseData.getGeneralAppRespondentSolicitors().stream()
            .filter(respondent -> respondent.getValue().getOrganisationIdentifier() != null
                && !respondent.getValue().getOrganisationIdentifier().equalsIgnoreCase(applicantOrgId))
            .toList();
        if (respondentSolList.isEmpty()) {
            log.warn("GA case {} has no respondent solicitors with an organisation to assign", caseId);
            return false;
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
        return true;
    }
}
