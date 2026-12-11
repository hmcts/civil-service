package uk.gov.hmcts.reform.civil.model.bulkclaims.sdt;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Accessors(chain = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SdtClaimResponse {

    public static final String ERROR_DUPLICATE = "000";
    public static final String ERROR_UNKNOWN_USER = "001";
    public static final String ERROR_POSTCODE = "008";
    public static final String ERROR_INVALID_DATA = "020";

    private String claimNumber;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate issueDate;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate serviceDate;

    private String errorCode;
    private String errorText;

    public static SdtClaimResponse success(String claimNumber) {
        return new SdtClaimResponse().setClaimNumber(claimNumber);
    }

    public static SdtClaimResponse error(String errorCode, String errorText) {
        return new SdtClaimResponse().setErrorCode(errorCode).setErrorText(errorText);
    }
}
