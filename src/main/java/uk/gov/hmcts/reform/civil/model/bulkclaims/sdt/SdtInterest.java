package uk.gov.hmcts.reform.civil.model.bulkclaims.sdt;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Accessors(chain = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class SdtInterest {

    private Double dailyAmount;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate owedDate;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate claimDate;

    private Double claimAmountInterestBase;
}
