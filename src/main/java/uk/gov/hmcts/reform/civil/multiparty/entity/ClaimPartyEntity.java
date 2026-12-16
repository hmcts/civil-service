package uk.gov.hmcts.reform.civil.multiparty.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * A party's part in a claim, as a claimant or a defendant.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "claim_party", schema = "multiparty")
public class ClaimPartyEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference")
    private long caseReference;

    @Column(name = "claim_id")
    private UUID claimId;

    @Column(name = "party_id")
    private UUID partyId;

    @Enumerated(EnumType.STRING)
    private Capacity capacity;

    private int rank;
}
