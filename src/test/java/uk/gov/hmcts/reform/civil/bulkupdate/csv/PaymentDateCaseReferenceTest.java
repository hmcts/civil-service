package uk.gov.hmcts.reform.civil.bulkupdate.csv;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentDateCaseReferenceTest {

    @Test
    void shouldPopulateFieldsFromExcelRow() {
        PaymentDateCaseReference caseReference = new PaymentDateCaseReference();
        caseReference.fromExcelRow(Map.of("caseReference", "1234567890123456", "paymentDate", "2027-01-31"));

        assertThat(caseReference.getCaseReference()).isEqualTo("1234567890123456");
        assertThat(caseReference.getPaymentDate()).isEqualTo("2027-01-31");
    }

    @Test
    void shouldSetFieldsToNullWhenValuesAreNull() {
        Map<String, Object> rowValues = new HashMap<>();
        rowValues.put("caseReference", null);
        rowValues.put("paymentDate", null);
        PaymentDateCaseReference caseReference = new PaymentDateCaseReference().setPaymentDate("2027-01-31");

        caseReference.fromExcelRow(rowValues);

        assertThat(caseReference.getCaseReference()).isNull();
        assertThat(caseReference.getPaymentDate()).isNull();
    }

    @Test
    void shouldIgnoreMissingFields() {
        PaymentDateCaseReference caseReference = new PaymentDateCaseReference().setPaymentDate("2027-01-31");
        caseReference.setCaseReference("1234567890123456");

        caseReference.fromExcelRow(Map.of());

        assertThat(caseReference.getCaseReference()).isEqualTo("1234567890123456");
        assertThat(caseReference.getPaymentDate()).isEqualTo("2027-01-31");
    }
}
