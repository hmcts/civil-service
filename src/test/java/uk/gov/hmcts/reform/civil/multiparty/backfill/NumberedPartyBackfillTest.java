package uk.gov.hmcts.reform.civil.multiparty.backfill;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.enums.MultiPartyScenario;
import uk.gov.hmcts.reform.civil.enums.RespondentResponseType;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.LegacySlot;
import uk.gov.hmcts.reform.civil.multiparty.model.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.state.CaseStateDeriver;
import uk.gov.hmcts.reform.civil.multiparty.state.PositionState;
import uk.gov.hmcts.reform.civil.multiparty.view.NumberedFieldProjection;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.testutils.ObjectMapperFactory;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Backfill of seeded 1v1, 1v2 and 2v1 cases (CFTD-114 acceptance criteria). Each case is built by the existing
 * {@link CaseDataBuilder}, backfilled, then projected back: the numbered fields must come out as they went in.
 */
class NumberedPartyBackfillTest {

    private static final long REFERENCE = 1_800_000_000_000_208L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 14, 12, 0);

    private final ObjectMapper mapper = ObjectMapperFactory.instance();
    private final CaseDetailsConverter converter = new CaseDetailsConverter(mapper);
    private final NumberedPartyBackfill backfill = new NumberedPartyBackfill(mapper);

    @Test
    void backfillsAOneVOneCaseAwaitingAResponse() {
        CaseData original = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();

        CaseParticipation c = backfill.backfill(REFERENCE, original, original.getCcdState(), NOW);

        assertThat(c.parties()).extracting(party -> party.getLegacySlot())
            .containsExactly(LegacySlot.APPLICANT_1, LegacySlot.RESPONDENT_1);
        assertThat(c.claims()).hasSize(1);
        ClaimPartyEntity defendant = defendants(c)[0];
        assertThat(defendant.getState()).isEqualTo(PositionState.AWAITING_RESPONSE);
        assertThat(defendant.getDeadline()).isEqualTo(original.getRespondent1ResponseDeadline());
        assertThat(c.agents()).hasSize(2);
        assertThat(CaseStateDeriver.derive(c, original.getCcdState()))
            .isEqualTo(CaseState.AWAITING_RESPONDENT_ACKNOWLEDGEMENT);
        assertRoundTrip(original, c, MultiPartyScenario.ONE_V_ONE);
    }

    @Test
    void backfillsAOneVTwoCaseWithOneFirmAsAGroup() {
        CaseData original = CaseDataBuilder.builder().atStateClaimDetailsNotified()
            .multiPartyClaimOneDefendantSolicitor().build();

        CaseParticipation c = backfill.backfill(REFERENCE, original, original.getCcdState(), NOW);

        assertThat(defendants(c)).hasSize(2);
        assertThat(c.groups()).singleElement()
            .satisfies(group -> assertThat(group.getMemberIds()).hasSize(2));
        assertRoundTrip(original, c, MultiPartyScenario.ONE_V_TWO_ONE_LEGAL_REP);
    }

    @Test
    void backfillsAOneVTwoCaseWithAFirmEachAndDifferentResponses() {
        CaseData original = CaseDataBuilder.builder().atStateRespondentFullDefence()
            .multiPartyClaimTwoDefendantSolicitors().build().toBuilder()
            .respondent2ClaimResponseType(RespondentResponseType.FULL_ADMISSION)
            .respondent2ResponseDate(NOW.minusDays(2))
            .build();

        CaseParticipation c = backfill.backfill(REFERENCE, original, original.getCcdState(), NOW);

        ClaimPartyEntity[] defendants = defendants(c);
        assertThat(defendants[0].getResponseType()).isEqualTo(ResponseType.FULL_DEFENCE);
        assertThat(defendants[1].getResponseType()).isEqualTo(ResponseType.FULL_ADMISSION);
        // today this is DIVERGENT_RESPOND_GO_OFFLINE; on the new model each defendant just has its own position
        assertThat(defendants).extracting(ClaimPartyEntity::getState)
            .containsOnly(PositionState.AWAITING_CLAIMANT_DECISION);
        assertThat(c.caseRecord().isOffline()).isFalse();
        assertRoundTrip(original, c, MultiPartyScenario.ONE_V_TWO_TWO_LEGAL_REP);
    }

    @Test
    void backfillsATwoVOneCaseAsOneClaimWhenTheDefendantGaveOneAnswer() {
        CaseData original = CaseDataBuilder.builder().atStateClaimDetailsNotified()
            .multiPartyClaimTwoApplicants().build();

        CaseParticipation c = backfill.backfill(REFERENCE, original, original.getCcdState(), NOW);

        assertThat(c.claims()).hasSize(1);
        assertThat(c.positionsOn(c.claims().getFirst().getId())).filteredOn(ClaimPartyEntity::isClaimant).hasSize(2);
        assertRoundTrip(original, c, MultiPartyScenario.TWO_V_ONE);
    }

    @Test
    void backfillsATwoVOneCaseAsTwoClaimsWhenTheDefendantAnsweredTheClaimantsDifferently() {
        CaseData original = CaseDataBuilder.builder().atStateRespondentFullDefence()
            .multiPartyClaimTwoApplicants().build().toBuilder()
            .respondent1ClaimResponseType(RespondentResponseType.FULL_DEFENCE)
            .respondent1ClaimResponseTypeToApplicant2(RespondentResponseType.FULL_ADMISSION)
            .build();

        CaseParticipation c = backfill.backfill(REFERENCE, original, original.getCcdState(), NOW);

        assertThat(c.claims()).hasSize(2);
        assertThat(c.positions()).filteredOn(ClaimPartyEntity::isDefendant)
            .extracting(ClaimPartyEntity::getResponseType)
            .containsExactly(ResponseType.FULL_DEFENCE, ResponseType.FULL_ADMISSION);
        // two claims no longer fit the numbered fields, so the projection leaves them alone and says so
        assertThat(NumberedFieldProjection.project(c, blob(original), NOW))
            .containsEntry(NumberedFieldProjection.BEYOND_NUMBERED_MODEL, "Yes");
    }

    @Test
    void aCaseInCaseManagementBackfillsAsProceeding() {
        CaseData original = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed().build()
            .toBuilder().ccdState(CaseState.JUDICIAL_REFERRAL).build();

        CaseParticipation c = backfill.backfill(REFERENCE, original, CaseState.JUDICIAL_REFERRAL, NOW);

        assertThat(defendants(c)[0].getState()).isEqualTo(PositionState.PROCEEDING);
        assertThat(CaseStateDeriver.derive(c, CaseState.CASE_PROGRESSION)).isEqualTo(CaseState.CASE_PROGRESSION);
    }

    private void assertRoundTrip(CaseData original, CaseParticipation c, MultiPartyScenario scenario) {
        CaseData projected = converter.toCaseData(NumberedFieldProjection.project(c, blob(original), NOW));

        assertThat(MultiPartyScenario.getMultiPartyScenario(projected)).isEqualTo(scenario);
        assertThat(projected.getApplicant1().getPartyID()).isEqualTo(original.getApplicant1().getPartyID());
        assertThat(projected.getApplicant1().getPartyName()).isEqualTo(original.getApplicant1().getPartyName());
        assertThat(projected.getRespondent1().getPartyName()).isEqualTo(original.getRespondent1().getPartyName());
        assertThat(projected.getRespondent1().getPrimaryAddress()).isEqualTo(original.getRespondent1().getPrimaryAddress());
        if (original.getRespondent2() != null) {
            assertThat(projected.getRespondent2().getPartyName()).isEqualTo(original.getRespondent2().getPartyName());
        }
        if (original.getApplicant2() != null) {
            assertThat(projected.getApplicant2().getPartyName()).isEqualTo(original.getApplicant2().getPartyName());
        }
        assertThat(projected.getRespondent1OrganisationPolicy().getOrganisation().getOrganisationID())
            .isEqualTo(original.getRespondent1OrganisationPolicy().getOrganisation().getOrganisationID());
    }

    private Map<String, Object> blob(CaseData data) {
        return mapper.convertValue(data, new TypeReference<>() {
        });
    }

    private static ClaimPartyEntity[] defendants(CaseParticipation c) {
        return c.positions().stream().filter(ClaimPartyEntity::isDefendant).toArray(ClaimPartyEntity[]::new);
    }
}
