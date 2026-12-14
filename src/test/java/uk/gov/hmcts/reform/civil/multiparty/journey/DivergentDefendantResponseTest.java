package uk.gov.hmcts.reform.civil.multiparty.journey;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.multiparty.access.AccessRefused;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseAccessPolicy;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;
import uk.gov.hmcts.reform.civil.multiparty.backfill.NumberedPartyBackfill;
import uk.gov.hmcts.reform.civil.multiparty.journey.MultipartyActions.DecideRequest;
import uk.gov.hmcts.reform.civil.multiparty.journey.MultipartyActions.DefendantDecision;
import uk.gov.hmcts.reform.civil.multiparty.journey.MultipartyActions.DefendantResponse;
import uk.gov.hmcts.reform.civil.multiparty.journey.MultipartyActions.RespondRequest;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.LegacySlot;
import uk.gov.hmcts.reform.civil.multiparty.model.Outcome;
import uk.gov.hmcts.reform.civil.multiparty.model.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.SeedCases;
import uk.gov.hmcts.reform.civil.multiparty.state.ClaimState;
import uk.gov.hmcts.reform.civil.multiparty.state.PositionState;
import uk.gov.hmcts.reform.civil.multiparty.view.ParticipationView;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.testutils.ObjectMapperFactory;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uk.gov.hmcts.reform.civil.multiparty.model.ClaimantDecision.ACCEPT_ADMISSION;
import static uk.gov.hmcts.reform.civil.multiparty.model.ClaimantDecision.PROCEED;
import static uk.gov.hmcts.reform.civil.multiparty.model.ResponseType.FULL_ADMISSION;
import static uk.gov.hmcts.reform.civil.multiparty.model.ResponseType.FULL_DEFENCE;
import static uk.gov.hmcts.reform.civil.multiparty.model.ResponseType.PART_ADMISSION;

/**
 * The 1v2 defendant response rebuilt on the new model (CFTD-116). Today, two different responses make the flow state
 * {@code DIVERGENT_RESPOND_GO_OFFLINE} and the case goes to Caseman; here each defendant sits at their own step.
 */
class DivergentDefendantResponseTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 14, 12, 0);

    private final MultipartyActions actions = new MultipartyActions(null, null);
    private final NumberedPartyBackfill backfill = new NumberedPartyBackfill(ObjectMapperFactory.instance());

    @Test
    void oneFirmForBothDefendantsGivesDifferentResponsesInOneSittingAndTheCaseStaysOnline() {
        CaseData legacy = CaseDataBuilder.builder().atStateClaimDetailsNotified()
            .multiPartyClaimOneDefendantSolicitor().build();
        CaseParticipation c = backfill.backfill(1L, legacy, legacy.getCcdState(), NOW.minusDays(1));
        ClaimEntity claim = c.claims().getFirst();
        PartyEntity first = slot(c, LegacySlot.RESPONDENT_1);
        PartyEntity second = slot(c, LegacySlot.RESPONDENT_2);
        CaseUser defendantsFirm = CaseUser.solicitor("def", orgOf(legacy.getRespondent1OrganisationPolicy()));
        CaseUser claimantsFirm = CaseUser.solicitor("cla", orgOf(legacy.getApplicant1OrganisationPolicy()));

        MultipartyActions.Outcome responded = actions.respond(defendantsFirm, c, legacy.getCcdState(),
            new RespondRequest(claim.getId(), List.of(
                new DefendantResponse(first.getId(), FULL_DEFENCE, null),
                new DefendantResponse(second.getId(), PART_ADMISSION, new BigDecimal("2500.00")))), NOW);

        assertThat(responded.caseState()).isEqualTo(CaseState.AWAITING_APPLICANT_INTENTION);
        assertThat(c.caseRecord().isOffline()).isFalse();

        // the claimant decides on each defendant separately
        MultipartyActions.Outcome decided = actions.decide(claimantsFirm, c, responded.caseState(),
            new DecideRequest(claim.getId(), Set.of(slot(c, LegacySlot.APPLICANT_1).getId()), List.of(
                new DefendantDecision(first.getId(), PROCEED),
                new DefendantDecision(second.getId(), ACCEPT_ADMISSION))), NOW.plusDays(1));

        assertThat(position(c, claim, first).getState()).isEqualTo(PositionState.PROCEEDING);
        assertThat(position(c, claim, second).getState()).isEqualTo(PositionState.ENDED);
        assertThat(position(c, claim, second).getOutcome()).isEqualTo(Outcome.JUDGMENT_BY_ADMISSION);
        assertThat(claim.getState()).isEqualTo(ClaimState.CASE_MANAGEMENT);
        assertThat(decided.caseState()).isEqualTo(CaseState.JUDICIAL_REFERRAL);
        assertThat(decided.summary()).contains("proceed", "accept admission");
    }

    @Test
    void firmForOneDefendantRespondsOnlyForItsClientAndSeesOnlyItsOwnClientsDetail() {
        CaseData legacy = CaseDataBuilder.builder().atStateClaimDetailsNotified()
            .multiPartyClaimTwoDefendantSolicitors().build();
        CaseParticipation c = backfill.backfill(1L, legacy, legacy.getCcdState(), NOW.minusDays(1));
        ClaimEntity claim = c.claims().getFirst();
        PartyEntity first = slot(c, LegacySlot.RESPONDENT_1);
        PartyEntity second = slot(c, LegacySlot.RESPONDENT_2);
        CaseUser firstFirm = CaseUser.solicitor("d1", orgOf(legacy.getRespondent1OrganisationPolicy()));
        final CaseUser secondFirm = CaseUser.solicitor("d2", orgOf(legacy.getRespondent2OrganisationPolicy()));

        RespondRequest both = new RespondRequest(claim.getId(), List.of(
            new DefendantResponse(first.getId(), FULL_DEFENCE, null),
            new DefendantResponse(second.getId(), FULL_DEFENCE, null)));
        assertThatThrownBy(() -> actions.respond(firstFirm, c, null, both, NOW))
            .isInstanceOf(AccessRefused.class);
        assertThat(position(c, claim, first).getState()).as("nothing applied").isEqualTo(PositionState.AWAITING_RESPONSE);

        actions.respond(firstFirm, c, null, new RespondRequest(claim.getId(), List.of(
            new DefendantResponse(first.getId(), FULL_DEFENCE, null))), NOW);
        actions.respond(secondFirm, c, null, new RespondRequest(claim.getId(), List.of(
            new DefendantResponse(second.getId(), PART_ADMISSION, new BigDecimal("900.00")))), NOW);

        Map<String, Object> firstFirmsView = ParticipationView.forUser(c,
            new CaseAccessPolicy().evaluate(firstFirm, c, NOW), NOW);
        assertThat(partyIn(firstFirmsView, second.getId()))
            .containsEntry("response", "PART_ADMISSION")
            .doesNotContainKey("amountAdmitted");
        assertThat(partyIn(firstFirmsView, first.getId())).containsEntry("detail", "FULL");
    }

    @Test
    void theSameHandlersWorkUnchangedForMoreThanTwoDefendants() {
        CaseParticipation c = SeedCases.motorwayPileUp();
        ClaimEntity claim = c.claims().getFirst();
        CaseUser aldgate = CaseUser.solicitor("a", SeedCases.ORG_INSURER_A_FIRM);

        actions.respond(aldgate, c, null, new RespondRequest(claim.getId(), List.of(
            new DefendantResponse(id(c, "Driver 06"), FULL_DEFENCE, null),
            new DefendantResponse(id(c, "Driver 07"), FULL_ADMISSION, null),
            new DefendantResponse(id(c, "Driver 08"), PART_ADMISSION, new BigDecimal("1200.00")))), NOW);

        assertThat(c.positionsOn(claim.getId())).filteredOn(ClaimPartyEntity::isDefendant)
            .extracting(position -> position.getState())
            .contains(PositionState.AWAITING_RESPONSE, PositionState.AWAITING_CLAIMANT_DECISION,
                PositionState.PROCEEDING);
        assertThat(position(c, claim, c.party(id(c, "Driver 07"))).getResponseType()).isEqualTo(FULL_ADMISSION);
    }

    private static String orgOf(uk.gov.hmcts.reform.ccd.model.OrganisationPolicy policy) {
        return policy.getOrganisation().getOrganisationID();
    }

    private static PartyEntity slot(CaseParticipation c, LegacySlot slot) {
        return c.partyInSlot(slot).orElseThrow();
    }

    private static ClaimPartyEntity position(CaseParticipation c, ClaimEntity claim, PartyEntity party) {
        return c.position(claim.getId(), party.getId()).orElseThrow();
    }

    private static UUID id(CaseParticipation c, String name) {
        return c.parties().stream().filter(party -> party.displayName().equals(name)).findFirst().orElseThrow()
            .getId();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> partyIn(Map<String, Object> view, UUID partyId) {
        Map<String, Object> claim = (Map<String, Object>) ((List<Map<String, Object>>) view.get(
            ParticipationView.CLAIMS)).getFirst().get("value");
        return ((List<Map<String, Object>>) claim.get("parties")).stream()
            .map(item -> (Map<String, Object>) item.get("value"))
            .filter(value -> value.get("partyId").equals(partyId.toString()))
            .findFirst().orElseThrow();
    }
}
