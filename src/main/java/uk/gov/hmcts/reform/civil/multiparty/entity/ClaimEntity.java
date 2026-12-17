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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One claim on a case: the claim the case was issued with, a counterclaim, or an additional claim that brings in or
 * passes liability to someone else. Claims are a flat set; {@code originClaimId} records which claim one arose from.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "claim", schema = "multiparty")
public class ClaimEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference")
    private long caseReference;

    private int sequence;

    @Enumerated(EnumType.STRING)
    private ClaimKind kind;

    @Column(name = "origin_claim_id")
    private UUID originClaimId;

    @Enumerated(EnumType.STRING)
    private ClaimCategory category;

    @Enumerated(EnumType.STRING)
    private ClaimState state;

    @Enumerated(EnumType.STRING)
    private Hold hold;

    private String summary;

    private BigDecimal amount;

    @Column(name = "issued_on")
    private LocalDate issuedOn;
    @Column(name = "hearing_fee_due_on")
    private LocalDate hearingFeeDueOn;
    @Column(name = "hearing_fee_paid")
    private boolean hearingFeePaid;

    /**
     * Whether the claimants hold the claim together (one debt owed to them jointly) or each has their own claim that
     * was issued on the same form (CPR 7.3, 19.1). Jointly held: the claimants move together and a line cannot be
     * split. Not jointly held: something done for only some of them splits the line. Set at issue.
     */
    @Column(name = "jointly_held")
    @Builder.Default
    private boolean jointlyHeld = true;

    /** The claim's state follows its lines, so two people acting on different lines of one claim both write it. */
    @jakarta.persistence.Version
    private int version;
}
