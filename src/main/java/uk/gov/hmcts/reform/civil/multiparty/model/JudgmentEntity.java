package uk.gov.hmcts.reform.civil.multiparty.model;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.Accessors;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * A judgment against one party on one claim, in favour of a set of parties. This is Caseman's shape ({@code JUDGMENTS}
 * with {@code INFAVOUR_PARTIES}), so the robotics feed can keep sending one judgment per losing party.
 */
@Entity
@Table(name = "judgment", schema = "multiparty")
@Getter
@Setter
@Accessors(chain = true)
@NoArgsConstructor
public class JudgmentEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference", nullable = false)
    private long caseReference;

    @Column(name = "claim_id", nullable = false)
    private UUID claimId;

    @Column(name = "against_party_id", nullable = false)
    private UUID againstPartyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private JudgmentKind kind;

    @Column(name = "amount")
    private BigDecimal amount;

    @Column(name = "entered", nullable = false)
    private LocalDateTime entered;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "judgment_in_favour", schema = "multiparty",
        joinColumns = @JoinColumn(name = "judgment_id"))
    @Column(name = "party_id")
    private Set<UUID> inFavourOfPartyIds = new HashSet<>();
}
