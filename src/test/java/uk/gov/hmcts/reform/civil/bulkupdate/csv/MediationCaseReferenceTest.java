package uk.gov.hmcts.reform.civil.bulkupdate.csv;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.Collections;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MediationCaseReferenceTest {

    private static final LocalDate SETTLEMENT_DATE = LocalDate.of(2026, 7, 17);

    private final MediationCaseReference reference = new MediationCaseReference();

    @Test
    void shouldPopulateFieldsFromExcelRow() {
        reference.fromExcelRow(Map.of(
            "caseReference", "1234567890123456",
            "mediationSettlementAgreedAt", " 2026-07-17 "
        ));

        assertThat(reference.getCaseReference()).isEqualTo("1234567890123456");
        assertThat(reference.getMediationSettlementAgreedAt()).isEqualTo(SETTLEMENT_DATE);
    }

    @Test
    void shouldMapLocalDateValue() {
        reference.fromExcelRow(Map.of("mediationSettlementAgreedAt", SETTLEMENT_DATE));

        assertThat(reference.getMediationSettlementAgreedAt()).isEqualTo(SETTLEMENT_DATE);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void shouldClearSettlementDateWhenCellIsBlank(String value) {
        reference.setMediationSettlementAgreedAt(SETTLEMENT_DATE);

        reference.fromExcelRow(Collections.singletonMap("mediationSettlementAgreedAt", value));

        assertThat(reference.getMediationSettlementAgreedAt()).isNull();
    }

    @Test
    void shouldPreserveSettlementDateWhenColumnIsMissing() {
        reference.setMediationSettlementAgreedAt(SETTLEMENT_DATE);

        reference.fromExcelRow(Map.of());

        assertThat(reference.getMediationSettlementAgreedAt()).isEqualTo(SETTLEMENT_DATE);
    }
}
