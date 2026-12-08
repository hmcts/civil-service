package uk.gov.hmcts.reform.civil.model.bulkclaims.sdt;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Accessors(chain = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class SdtAddress {

    @JsonAlias({"line1", "AddressLine1"})
    private String addressLine1;

    @JsonAlias({"line2", "AddressLine2"})
    private String addressLine2;

    @JsonAlias({"line3", "AddressLine3"})
    private String addressLine3;

    @JsonAlias({"line4", "posttown", "PostTown"})
    private String postTown;

    @JsonAlias({"postcode", "PostCode"})
    private String postCode;
}
