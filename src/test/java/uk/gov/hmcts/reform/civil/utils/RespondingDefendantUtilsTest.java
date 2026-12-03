package uk.gov.hmcts.reform.civil.utils;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.enums.CaseRole;
import uk.gov.hmcts.reform.civil.model.CaseData;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.APPLICANTSOLICITORONE;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.RESPONDENTSOLICITORONE;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.RESPONDENTSOLICITORTWO;
import static uk.gov.hmcts.reform.civil.utils.RespondingDefendantUtils.isRespondingForDefendant;

class RespondingDefendantUtilsTest {

    private static final Predicate<CaseRole> BOTH_DEFENDANT_ROLES =
        Set.of(RESPONDENTSOLICITORONE, RESPONDENTSOLICITORTWO)::contains;
    private static final Predicate<CaseRole> ONLY_RESPONDENT_TWO_ROLE = RESPONDENTSOLICITORTWO::equals;

    @Test
    void shouldRespondForDefendantOne_whenUserHoldsBothRolesAndOnlyDefendantTwoHasResponded() {
        CaseData caseData = CaseData.builder().respondent2ResponseDate(LocalDateTime.now()).build();

        assertThat(isRespondingForDefendant(caseData, RESPONDENTSOLICITORONE, BOTH_DEFENDANT_ROLES)).isTrue();
        assertThat(isRespondingForDefendant(caseData, RESPONDENTSOLICITORTWO, BOTH_DEFENDANT_ROLES)).isFalse();
    }

    @Test
    void shouldRespondForDefendantTwo_whenUserHoldsBothRolesAndOnlyDefendantOneHasResponded() {
        CaseData caseData = CaseData.builder().respondent1ResponseDate(LocalDateTime.now()).build();

        assertThat(isRespondingForDefendant(caseData, RESPONDENTSOLICITORONE, BOTH_DEFENDANT_ROLES)).isFalse();
        assertThat(isRespondingForDefendant(caseData, RESPONDENTSOLICITORTWO, BOTH_DEFENDANT_ROLES)).isTrue();
    }

    @Test
    void shouldRespondForBothDefendants_whenUserHoldsBothRolesAndNeitherHasResponded() {
        CaseData caseData = CaseData.builder().build();

        assertThat(isRespondingForDefendant(caseData, RESPONDENTSOLICITORONE, BOTH_DEFENDANT_ROLES)).isTrue();
        assertThat(isRespondingForDefendant(caseData, RESPONDENTSOLICITORTWO, BOTH_DEFENDANT_ROLES)).isTrue();
    }

    @Test
    void shouldFollowRoleOnly_whenUserHoldsOneDefendantRole() {
        CaseData caseData = CaseData.builder().respondent2ResponseDate(LocalDateTime.now()).build();

        assertThat(isRespondingForDefendant(caseData, RESPONDENTSOLICITORONE, ONLY_RESPONDENT_TWO_ROLE)).isFalse();
        assertThat(isRespondingForDefendant(caseData, RESPONDENTSOLICITORTWO, ONLY_RESPONDENT_TWO_ROLE)).isTrue();
    }

    @Test
    void shouldFollowRoleOnly_whenRoleIsNotADefendantSolicitorRole() {
        CaseData caseData = CaseData.builder().build();

        assertThat(isRespondingForDefendant(caseData, APPLICANTSOLICITORONE, APPLICANTSOLICITORONE::equals)).isTrue();
        assertThat(isRespondingForDefendant(caseData, APPLICANTSOLICITORONE, BOTH_DEFENDANT_ROLES)).isFalse();
    }
}
