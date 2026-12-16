package uk.gov.hmcts.reform.civil.multiparty.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * A claimant a line is against its defendant for. A claimant and a defendant on a claim share exactly one line.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "claim_line_claimant", schema = "multiparty")
public class ClaimLineClaimantEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference")
    private long caseReference;

    @Column(name = "claim_id")
    private UUID claimId;

    @Column(name = "claim_line_id")
    private UUID claimLineId;

    @Column(name = "defendant_claim_party_id")
    private UUID defendantClaimPartyId;

    @Column(name = "claimant_claim_party_id")
    private UUID claimantClaimPartyId;
}
