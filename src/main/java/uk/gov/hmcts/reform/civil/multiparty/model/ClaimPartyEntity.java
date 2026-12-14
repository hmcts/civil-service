package uk.gov.hmcts.reform.civil.multiparty.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.Accessors;
import uk.gov.hmcts.reform.civil.multiparty.state.PositionState;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A party's position on a claim: the capacity they are on it in, and their own state on it. This is the smallest unit
 * that carries a response and an outcome. Divergence is two positions on the same claim in different states; it needs
 * no state of its own.
 */
@Entity
@Table(name = "claim_party", schema = "multiparty")
@Getter
@Setter
@Accessors(chain = true)
@NoArgsConstructor
public class ClaimPartyEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference", nullable = false)
    private long caseReference;

    @Column(name = "claim_id", nullable = false)
    private UUID claimId;

    @Column(name = "party_id", nullable = false)
    private UUID partyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "capacity", nullable = false)
    private Capacity capacity;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false)
    private PositionState state;

    @Column(name = "deadline")
    private LocalDateTime deadline;

    @Column(name = "claim_form_served")
    private LocalDateTime claimFormServed;

    @Column(name = "acknowledged")
    private LocalDateTime acknowledged;

    @Column(name = "extension_agreed")
    private LocalDateTime extensionAgreed;

    @Enumerated(EnumType.STRING)
    @Column(name = "response_type")
    private ResponseType responseType;

    @Column(name = "responded")
    private LocalDateTime responded;

    @Column(name = "amount_admitted")
    private BigDecimal amountAdmitted;

    @Enumerated(EnumType.STRING)
    @Column(name = "claimant_decision")
    private ClaimantDecision claimantDecision;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome")
    private Outcome outcome;

    @Column(name = "outcome_date")
    private LocalDateTime outcomeDate;

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    public boolean isDefendant() {
        return capacity == Capacity.DEFENDANT;
    }

    public boolean isClaimant() {
        return capacity == Capacity.CLAIMANT;
    }
}
