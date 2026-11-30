package uk.gov.hmcts.reform.civil.bulkupdate.csv;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.time.LocalDate;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
@Data
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = true)
@JsonPropertyOrder({"caseReference"})
@NoArgsConstructor
public class MediationCaseReference extends CaseReference implements ExcelMappable {

    @JsonProperty
    private LocalDate mediationSettlementAgreedAt;

    @Override
    public void fromExcelRow(Map<String, Object> rowValues) {
        if (rowValues.containsKey("caseReference")) {
            setCaseReference(asString(rowValues.get("caseReference")));
        }
        if (rowValues.containsKey("mediationSettlementAgreedAt")) {
            String date = asString(rowValues.get("mediationSettlementAgreedAt"));
            setMediationSettlementAgreedAt(date == null || date.isBlank() ? null : LocalDate.parse(date.trim()));
        }
    }

    private String asString(Object value) {
        return value != null ? value.toString() : null;
    }
}
