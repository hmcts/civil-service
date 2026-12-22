package uk.gov.hmcts.reform.civil.utils;

import uk.gov.hmcts.reform.civil.enums.CaseRole;
import uk.gov.hmcts.reform.civil.model.CaseData;

import java.util.function.Predicate;

import static uk.gov.hmcts.reform.civil.enums.CaseRole.RESPONDENTSOLICITORONE;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.RESPONDENTSOLICITORTWO;

public class RespondingDefendantUtils {

    private RespondingDefendantUtils() {
    }

    public static boolean isRespondingForDefendant(CaseData caseData, CaseRole caseRole,
                                                   Predicate<CaseRole> userHasCaseRole) {
        if (!userHasCaseRole.test(caseRole)) {
            return false;
        }
        if (!isDefendantSolicitorRole(caseRole)) {
            return true;
        }
        CaseRole otherDefendantRole = otherDefendantSolicitorRole(caseRole);
        boolean onlyThisDefendantHasResponded = hasResponded(caseData, caseRole)
            && !hasResponded(caseData, otherDefendantRole);
        return !(onlyThisDefendantHasResponded && userHasCaseRole.test(otherDefendantRole));
    }

    private static boolean isDefendantSolicitorRole(CaseRole caseRole) {
        return RESPONDENTSOLICITORONE.equals(caseRole) || RESPONDENTSOLICITORTWO.equals(caseRole);
    }

    private static CaseRole otherDefendantSolicitorRole(CaseRole caseRole) {
        return RESPONDENTSOLICITORONE.equals(caseRole) ? RESPONDENTSOLICITORTWO : RESPONDENTSOLICITORONE;
    }

    private static boolean hasResponded(CaseData caseData, CaseRole defendantSolicitorRole) {
        return RESPONDENTSOLICITORONE.equals(defendantSolicitorRole)
            ? caseData.getRespondent1ResponseDate() != null
            : caseData.getRespondent2ResponseDate() != null;
    }
}
