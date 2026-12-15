package uk.gov.hmcts.reform.civil.ga.utils;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GARespondentResponse;
import uk.gov.hmcts.reform.civil.model.common.Element;
import uk.gov.hmcts.reform.civil.model.genapplication.GASolicitorDetailsGAspec;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;
import static uk.gov.hmcts.reform.civil.utils.ElementUtils.element;

class RespondentsResponsesUtilTest {

    @Test
    void shouldTreatOneResponseAsSatisfiedForOneVsOne() {
        var respondents = List.of(solicitor("defendant-1", "firm-1"));

        assertThat(isSatisfied(respondents, respondents, NO, responses("defendant-1"))).isTrue();
    }

    @Test
    void shouldTreatOneResponseAsSatisfiedWhenBothDefendantsShareASolicitor() {
        var respondents = List.of(
            solicitor("defendant-1", "shared-firm"),
            solicitor("defendant-2", "shared-firm")
        );

        assertThat(isSatisfied(respondents, respondents, YES, responses("defendant-1"))).isTrue();
        assertThat(isSatisfied(respondents, respondents, YES, responses("defendant-2"))).isTrue();
    }

    @Test
    void shouldRequireTheSharedSolicitorToRespondOnceForBothDefendants() {
        var respondents = List.of(
            solicitor("defendant-1", "shared-firm"),
            solicitor("defendant-2", "shared-firm")
        );

        assertThat(isSatisfied(respondents, respondents, YES, responses("defendant-1", "defendant-2"))).isFalse();
    }

    @Test
    void shouldNotTreatOneVsTwoSameSolicitorAsSatisfiedWithoutAResponseForEitherDefendant() {
        var respondents = List.of(
            solicitor("defendant-1", "shared-firm"),
            solicitor("defendant-2", "shared-firm")
        );

        assertThat(isSatisfied(respondents, respondents, YES, null)).isFalse();
        assertThat(isSatisfied(respondents, respondents, YES, List.of())).isFalse();
        assertThat(isSatisfied(respondents, respondents, YES, responses("unrelated-user"))).isFalse();
    }

    @Test
    void shouldWaitForBothDefendantSolicitorsToRespondWhenTheyAreDifferentFirms() {
        var respondents = List.of(
            solicitor("defendant-1", "firm-1"),
            solicitor("defendant-2", "firm-2")
        );

        assertThat(isSatisfied(respondents, respondents, YES, responses("defendant-1"))).isFalse();
        assertThat(isSatisfied(respondents, respondents, YES, responses("defendant-2"))).isFalse();
        assertThat(isSatisfied(respondents, respondents, YES, responses("defendant-1", "defendant-2"))).isTrue();
    }

    @Test
    void shouldNotTreatMissingOrganisationIdentifiersAsTheSameSolicitor() {
        var respondents = List.of(
            solicitor("defendant-1", null),
            solicitor("defendant-2", null)
        );

        assertThat(isSatisfied(respondents, respondents, YES, responses("defendant-1"))).isFalse();
        assertThat(isSatisfied(respondents, respondents, YES, responses("defendant-1", "defendant-2"))).isFalse();
    }

    @Test
    void shouldContinueWaitingForOtherFirmsWhenThereAreMoreThanTwoDefendants() {
        var respondents = List.of(
            solicitor("defendant-1", "firm-1"),
            solicitor("defendant-2", "firm-1"),
            solicitor("defendant-3", "firm-2")
        );

        assertThat(isSatisfied(respondents, respondents, YES, responses("defendant-1", "defendant-2"))).isFalse();
        assertThat(isSatisfied(respondents, respondents, YES, responses("defendant-1", "defendant-3"))).isTrue();
    }

    private boolean isSatisfied(List<Element<GASolicitorDetailsGAspec>> originalRespondents,
                                List<Element<GASolicitorDetailsGAspec>> updatedRespondents,
                                YesOrNo isMultiParty,
                                List<Element<GARespondentResponse>> responses) {
        var originalCase = new GeneralApplicationCaseData();
        originalCase.setGeneralAppRespondentSolicitors(originalRespondents);

        var updatedCase = new GeneralApplicationCaseData();
        updatedCase.setGeneralAppRespondentSolicitors(updatedRespondents);
        updatedCase.setIsMultiParty(isMultiParty);
        updatedCase.setRespondentsResponses(responses);

        return RespondentsResponsesUtil.isRespondentsResponseSatisfied(originalCase, updatedCase);
    }

    private Element<GASolicitorDetailsGAspec> solicitor(String id, String organisationIdentifier) {
        return element(new GASolicitorDetailsGAspec()
                           .setId(id)
                           .setOrganisationIdentifier(organisationIdentifier));
    }

    private List<Element<GARespondentResponse>> responses(String... respondentIds) {
        return java.util.Arrays.stream(respondentIds)
            .map(id -> element(new GARespondentResponse().setGaRespondentDetails(id)))
            .toList();
    }
}
