package uk.gov.hmcts.reform.civil.model.bulkclaims.sdt;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * Inbound G1 create-claim payload from CBUS / civil-sdt (ClaimRequest) plus POC extensions
 * used by bulk e2e fixtures ({@code bulkCustomerId}, {@code organisationId}, etc.).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Accessors(chain = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class SdtClaimRequest {

    private String claimantReference;
    private SdtParty claimant;
    private SdtParty defendant1;
    private SdtParty defendant2;
    private SdtParty claimantCorrespondence;
    private Boolean sendParticularsSeparately;
    private Boolean reserveRightToClaimInterest;
    private SdtInterest interest;
    private Double claimAmount;
    private Double solicitorCost;
    private String particulars;

    /** SoT name — accepts either a string or {@code {"name":"..."}} from civil-sdt. */
    private String sotSignatureName;
    private String sotSignatureRole;

    /** POC / e2e extensions (not on civil-sdt ClaimRequest). */
    private String bulkCustomerId;
    private String organisationId;
    private String solicitorEmail;

    public void setSotSignature(JsonNode node) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isTextual()) {
            this.sotSignatureName = node.asText();
        } else if (node.hasNonNull("name")) {
            this.sotSignatureName = node.get("name").asText();
        }
    }
}
