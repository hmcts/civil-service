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
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Where one defendant stands on a claim, against the claimants being treated alike. Divergence is two lines of the
 * same claim at different steps; it needs no state of its own. A line splits when its defendant answers some of its
 * claimants differently, or when its claimants decide differently about it.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "claim_line", schema = "multiparty")
public class ClaimLineEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference")
    private long caseReference;

    @Column(name = "claim_id")
    private UUID claimId;

    @Column(name = "defendant_claim_party_id")
    private UUID defendantClaimPartyId;

    @Enumerated(EnumType.STRING)
    private LineState state;

    @Enumerated(EnumType.STRING)
    @Column(name = "response_type")
    private ResponseType responseType;

    @Column(name = "served_at")
    private LocalDateTime servedAt;

    @Column(name = "acknowledged_at")
    private LocalDateTime acknowledgedAt;

    @Column(name = "response_deadline")
    private LocalDateTime responseDeadline;

    @Column(name = "responded_at")
    private LocalDateTime respondedAt;

    /** The date the current step must be done by when it is not the response: service, or the claimants' decision. */
    @Column(name = "step_deadline")
    private LocalDateTime stepDeadline;

    /** Liability has been decided, by default or on an admission, and only the amount is left. */
    @Column(name = "liability_decided")
    private boolean liabilityDecided;

    @Enumerated(EnumType.STRING)
    private Hold hold;

    @Enumerated(EnumType.STRING)
    private LineOutcome outcome;

    @Column(name = "amount_admitted")
    private BigDecimal amountAdmitted;

    /** Two people acting on the same line at once conflict; people acting on different lines do not. */
    @Version
    private int version;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @jakarta.persistence.PrePersist
    @jakarta.persistence.PreUpdate
    void stamp() {
        if (updatedAt == null) {
            updatedAt = LocalDateTime.now();
        }
    }
}
