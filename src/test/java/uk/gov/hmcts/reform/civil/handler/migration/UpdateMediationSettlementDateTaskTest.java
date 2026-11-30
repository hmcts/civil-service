package uk.gov.hmcts.reform.civil.handler.migration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.bulkupdate.csv.MediationCaseReference;
import uk.gov.hmcts.reform.civil.config.JacksonConfiguration;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.Mediation;
import uk.gov.hmcts.reform.civil.model.MediationAgreementDocument;
import uk.gov.hmcts.reform.civil.model.MediationSuccessful;

import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class UpdateMediationSettlementDateTaskTest {

    private static final LocalDate SETTLEMENT_DATE = LocalDate.of(2026, 7, 17);

    private final UpdateMediationSettlementDateTask task = new UpdateMediationSettlementDateTask();
    private final MediationCaseReference reference = new MediationCaseReference()
        .setMediationSettlementAgreedAt(SETTLEMENT_DATE);

    @Test
    void updatesSettlementDateAndPreservesExistingMediationDetails() {
        var agreement = new MediationAgreementDocument();
        var successful = new MediationSuccessful()
            .setMediationSettlementAgreedAt(SETTLEMENT_DATE.minusDays(1))
            .setMediationAgreement(agreement);
        var mediation = new Mediation()
            .setMediationSuccessful(successful)
            .setUnsuccessfulMediationReason("Existing reason");
        var caseData = CaseData.builder().mediation(mediation).build();

        var migrated = task.migrateCaseData(caseData, reference);

        assertThat(migrated.getMediation().getMediationSuccessful().getMediationSettlementAgreedAt())
            .isEqualTo(SETTLEMENT_DATE);
        assertThat(migrated.getMediation().getMediationSuccessful().getMediationAgreement()).isSameAs(agreement);
        assertThat(migrated.getMediation().getUnsuccessfulMediationReason()).isEqualTo("Existing reason");
    }

    @Test
    void updatesFlatCcdSettlementDateAndPreservesAgreement() {
        var mapper = new ObjectMapper();
        JacksonConfiguration.objectMapperJavaTimePostProcessor().postProcessAfterInitialization(mapper, "objectMapper");
        var agreement = Map.of(
            "name", "staff uploaded doc",
            "documentType", "MEDIATION_AGREEMENT",
            "documentUploadedDatetime", "2026-11-25T10:37:09"
        );
        var caseData = new CaseDetailsConverter(mapper).toCaseData(Map.of(
            "mediationSettlementAgreedAt", "2022-09-09",
            "mediationAgreement", agreement
        ));
        var spreadsheetRow = new MediationCaseReference();
        spreadsheetRow.fromExcelRow(Map.of("mediationSettlementAgreedAt", "2026-11-25"));

        var updated = task.migrateCaseData(caseData, spreadsheetRow).toMap(mapper);

        assertThat(updated)
            .containsEntry("mediationSettlementAgreedAt", "2026-11-25")
            .containsEntry("mediationAgreement", agreement)
            .doesNotContainKeys("mediation", "mediationSuccessful");
    }

    @Test
    void createsMissingMediationDetails() {
        var migrated = task.migrateCaseData(CaseData.builder().build(), reference);

        assertThat(migrated.getMediation().getMediationSuccessful().getMediationSettlementAgreedAt())
            .isEqualTo(SETTLEMENT_DATE);
    }

    @Test
    void skipsBlankSettlementDate() {
        var mediation = new Mediation()
            .setMediationSuccessful(new MediationSuccessful().setMediationSettlementAgreedAt(SETTLEMENT_DATE));
        var caseData = CaseData.builder().mediation(mediation).build();

        var migrated = task.migrateCaseData(caseData, new MediationCaseReference());

        assertThat(migrated.getMediation().getMediationSuccessful().getMediationSettlementAgreedAt())
            .isEqualTo(SETTLEMENT_DATE);
    }
}
