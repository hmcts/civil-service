package uk.gov.hmcts.reform.civil.ga.utils;

import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GARespondentResponse;
import uk.gov.hmcts.reform.civil.model.common.Element;
import uk.gov.hmcts.reform.civil.model.genapplication.GASolicitorDetailsGAspec;

import java.util.List;
import java.util.Objects;

import static java.util.Objects.nonNull;

public class RespondentsResponsesUtil {

    private static final int ONE_V_ONE = 1;
    private static final int ONE_V_TWO = 2;

    private RespondentsResponsesUtil() {
        // Utilities class, no instances
    }

    public static boolean isRespondentsResponseSatisfied(GeneralApplicationCaseData caseData,
                                                         GeneralApplicationCaseData updatedCaseData) {

        if (caseData.getGeneralAppRespondentSolicitors() == null
            || updatedCaseData.getRespondentsResponses() == null) {
            return false;
        }

        List<Element<GARespondentResponse>> respondentsResponses = updatedCaseData.getRespondentsResponses();
        int noOfDefendantSolicitors = caseData.getGeneralAppRespondentSolicitors().size();

        if ((noOfDefendantSolicitors == ONE_V_ONE
            && respondentsResponses.size() == ONE_V_ONE)
            || (YesOrNo.NO.equals(updatedCaseData.getIsMultiParty()) && respondentsResponses != null)) {
            return true;
        }

        if (noOfDefendantSolicitors >= ONE_V_TWO && YesOrNo.YES.equals(updatedCaseData.getIsMultiParty())) {
            // One shared solicitor response covers both defendants on a 1v2 claim.
            if (noOfDefendantSolicitors == ONE_V_TWO
                && hasSameOrganisationForAllRespondents(caseData.getGeneralAppRespondentSolicitors())
                && respondentsResponses.size() == ONE_V_ONE) {
                return hasResponseFromAny(updatedCaseData.getGeneralAppRespondentSolicitors(), respondentsResponses);
            }

            return hasResponsesFromFirstAndOtherOrganisations(caseData, updatedCaseData, respondentsResponses);
        }

        return false;
    }

    private static boolean hasSameOrganisationForAllRespondents(List<Element<GASolicitorDetailsGAspec>> solicitors) {
        String organisationIdentifier = solicitors.get(0).getValue().getOrganisationIdentifier();
        return nonNull(organisationIdentifier) && solicitors.stream()
            .allMatch(solicitor -> organisationIdentifier.equals(solicitor.getValue().getOrganisationIdentifier()));
    }

    private static boolean hasResponseFromAny(List<Element<GASolicitorDetailsGAspec>> solicitors,
                                              List<Element<GARespondentResponse>> responses) {
        return solicitors.stream().anyMatch(solicitor -> {
            String solicitorId = solicitor.getValue().getId();
            return nonNull(solicitorId) && responses.stream().anyMatch(response ->
                solicitorId.equals(response.getValue().getGaRespondentDetails())
            );
        });
    }

    private static boolean hasResponsesFromFirstAndOtherOrganisations(GeneralApplicationCaseData caseData,
                                                                        GeneralApplicationCaseData updatedCaseData,
                                                                        List<Element<GARespondentResponse>> responses) {
        List<Element<GASolicitorDetailsGAspec>> originalRespondents = caseData.getGeneralAppRespondentSolicitors();
        List<Element<GASolicitorDetailsGAspec>> updatedRespondents = updatedCaseData.getGeneralAppRespondentSolicitors();
        if (updatedRespondents == null) {
            return false;
        }

        String firstOrganisation = originalRespondents.get(0).getValue().getOrganisationIdentifier();
        List<Element<GASolicitorDetailsGAspec>> firstOrganisationSolicitors = updatedRespondents.stream()
            .filter(solicitor -> Objects.equals(solicitor.getValue().getOrganisationIdentifier(), firstOrganisation))
            .toList();
        List<Element<GASolicitorDetailsGAspec>> otherOrganisationSolicitors = updatedRespondents.stream()
            .filter(solicitor -> !Objects.equals(solicitor.getValue().getOrganisationIdentifier(), firstOrganisation))
            .toList();

        return hasResponseFromAny(firstOrganisationSolicitors, responses)
            && hasResponseFromAny(otherOrganisationSolicitors, responses);
    }
}
