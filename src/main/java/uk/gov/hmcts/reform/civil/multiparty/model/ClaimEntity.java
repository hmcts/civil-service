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
import uk.gov.hmcts.reform.civil.multiparty.state.ClaimState;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A claim on the case: the original claim, a counterclaim, or an additional claim. Claims are a flat set; a Part 20
 * claim records the claim it was brought in ({@link #arisesFromClaimId}) for display and for the CPR 20 rules that
 * depend on it, but nothing walks the chain to decide what happens next.
 */
@Entity
@Table(name = "claim", schema = "multiparty")
@Getter
@Setter
@Accessors(chain = true)
@NoArgsConstructor
public class ClaimEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference", nullable = false)
    private long caseReference;

    @Column(name = "claim_number", nullable = false)
    private int claimNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private ClaimKind kind;

    @Column(name = "arises_from_claim_id")
    private UUID arisesFromClaimId;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false)
    private ClaimCategory category;

    @Column(name = "amount_claimed")
    private BigDecimal amountClaimed;

    @Column(name = "description")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false)
    private ClaimState state;

    @Enumerated(EnumType.STRING)
    @Column(name = "stay", nullable = false)
    private Stay stay = Stay.NONE;

    @Column(name = "issued_on")
    private LocalDate issuedOn;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome")
    private Outcome outcome;

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    public boolean isPart20() {
        return kind != ClaimKind.CLAIM;
    }

    public boolean isStayed() {
        return stay == Stay.STAYED;
    }
}
