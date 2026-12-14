package uk.gov.hmcts.reform.civil.multiparty.view;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.enums.MultiPartyScenario;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.SeedCases;
import uk.gov.hmcts.reform.civil.testutils.ObjectMapperFactory;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The case view projects the new tables into the numbered fields (CFTD-110 acceptance criteria). The projected data is
 * read back through {@code CaseData} and {@code MultiPartyScenario}, so this shows existing code sees the shape it
 * expects.
 */
class NumberedFieldProjectionTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 14, 12, 0);

    private final CaseDetailsConverter converter = new CaseDetailsConverter(ObjectMapperFactory.instance());

    @Test
    void projectsAOneVOneCase() {
        Map<String, Object> projected = NumberedFieldProjection.project(SeedCases.oneVOne(), blob(), NOW);
        CaseData caseData = converter.toCaseData(projected);

        assertThat(MultiPartyScenario.getMultiPartyScenario(caseData)).isEqualTo(MultiPartyScenario.ONE_V_ONE);
        assertThat(caseData.getApplicant1().getPartyName()).isEqualTo("Alex Claimant");
        assertThat(caseData.getApplicant1().getPartyID()).isEqualTo("applicant1-party-id");
        assertThat(caseData.getRespondent1().getCompanyName()).isEqualTo("Defendant One Ltd");
        assertThat(caseData.getApplicant1OrganisationPolicy().getOrganisation().getOrganisationID())
            .isEqualTo(SeedCases.ORG_CLAIMANT_FIRM);
        assertThat(caseData.getRespondent1OrganisationPolicy().getOrganisation().getOrganisationID())
            .isEqualTo(SeedCases.ORG_DEFENDANT_FIRM);
        assertThat(caseData.getRespondent1ResponseDeadline()).isNotNull();
    }

    @Test
    void projectsAOneVTwoCaseWithOneFirmForBothDefendants() {
        CaseData caseData = converter.toCaseData(
            NumberedFieldProjection.project(SeedCases.oneVTwo(true), blob(), NOW));

        assertThat(MultiPartyScenario.getMultiPartyScenario(caseData))
            .isEqualTo(MultiPartyScenario.ONE_V_TWO_ONE_LEGAL_REP);
        assertThat(caseData.getRespondent2().getPartyName()).isEqualTo("Eli Second");
        assertThat(caseData.getRespondent2OrganisationPolicy().getOrgPolicyCaseAssignedRole())
            .isEqualTo("[RESPONDENTSOLICITORONE]");
    }

    @Test
    void projectsAOneVTwoCaseWithAFirmEach() {
        CaseData caseData = converter.toCaseData(
            NumberedFieldProjection.project(SeedCases.oneVTwo(false), blob(), NOW));

        assertThat(MultiPartyScenario.getMultiPartyScenario(caseData))
            .isEqualTo(MultiPartyScenario.ONE_V_TWO_TWO_LEGAL_REP);
        assertThat(caseData.getRespondent2OrganisationPolicy().getOrganisation().getOrganisationID())
            .isEqualTo(SeedCases.ORG_DEFENDANT_2_FIRM);
    }

    @Test
    void projectsATwoVOneCase() {
        CaseData caseData = converter.toCaseData(
            NumberedFieldProjection.project(SeedCases.twoVOne(), blob(), NOW));

        assertThat(MultiPartyScenario.getMultiPartyScenario(caseData)).isEqualTo(MultiPartyScenario.TWO_V_ONE);
        assertThat(caseData.getApplicant2().getCompanyName()).isEqualTo("Second Claimant Ltd");
        assertThat(caseData.getRespondent1().getCompanyName()).isEqualTo("Defendant One Ltd");
    }

    @Test
    void keepsTheBlobsOtherFieldsAndTheSlotsOtherFields() {
        Map<String, Object> blob = blob();
        blob.put("respondent1", Map.of("partyID", "respondent1-party-id", "flags", Map.of("partyName", "kept")));

        Map<String, Object> projected = NumberedFieldProjection.project(SeedCases.oneVOne(), blob, NOW);

        assertThat(projected).containsEntry("legacyCaseReference", "000MC001");
        @SuppressWarnings("unchecked")
        Map<String, Object> respondent1 = (Map<String, Object>) projected.get("respondent1");
        assertThat(respondent1).containsEntry("flags", Map.of("partyName", "kept"));
        assertThat(respondent1).containsEntry("companyName", "Defendant One Ltd");
    }

    @Test
    void leavesACaseBeyondTheNumberedModelUntouchedAndSaysSo() {
        Map<String, Object> blob = blob();
        blob.put("applicant1", Map.of("partyName", "as stored"));

        Map<String, Object> projected = NumberedFieldProjection.project(SeedCases.motorwayPileUp(), blob, NOW);

        assertThat(projected).containsEntry(NumberedFieldProjection.BEYOND_NUMBERED_MODEL, "Yes");
        assertThat(projected.get("applicant1")).isEqualTo(Map.of("partyName", "as stored"));
    }

    @Test
    void addsTheRequestingUsersViewOnlyWhenThereIsAUser() {
        CaseParticipation pileUp = SeedCases.motorwayPileUp();

        Map<String, Object> system = MultipartyCaseView.project(pileUp, blob(), Optional.empty(), NOW);
        Map<String, Object> solicitor = MultipartyCaseView.project(pileUp, blob(),
            Optional.of(CaseUser.solicitor("u1", SeedCases.ORG_INSURER_B_FIRM)), NOW);

        assertThat(system).doesNotContainKey(ParticipationView.SUMMARY);
        assertThat(solicitor.get(ParticipationView.SUMMARY).toString()).contains("### Claim 1", "### Claim 2");
        // every field the view gives CCD has a definition; the structured list stays inside the service
        assertThat(solicitor).doesNotContainKey(ParticipationView.CLAIMS);
    }

    private static Map<String, Object> blob() {
        Map<String, Object> blob = new java.util.HashMap<>();
        blob.put("legacyCaseReference", "000MC001");
        return blob;
    }
}
