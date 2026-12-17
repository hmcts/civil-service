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

import java.time.LocalDate;
import java.util.UUID;

/**
 * Someone who acts for or supports one party without being a party: who they are, what they do, on which claim and
 * for how long. A null claim means every claim the party is on.
 *
 * <p>The row names the person or firm the way the rest of the platform does, so there is no table of agents to keep
 * in step: a firm is its organisation id (as in an {@code OrganisationPolicy}, resolved from the user by reference
 * data), an individual is their IDAM id. A firm acting for fifty parties has fifty rows.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "engagement", schema = "multiparty")
public class EngagementEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference")
    private long caseReference;

    @Column(name = "party_id")
    private UUID partyId;

    @Column(name = "claim_id")
    private UUID claimId;

    @Enumerated(EnumType.STRING)
    private EngagementKind kind;

    /** The organisation whose users act under this engagement. */
    @Column(name = "organisation_id")
    private String organisationId;

    /** The one user who acts under this engagement, where it is a person and not a firm. */
    @Column(name = "idam_id")
    private String idamId;

    /** Shown on screens. For a firm it is a copy of the organisation's name, which reference data owns. */
    private String name;

    @Column(name = "starts_on")
    private LocalDate startsOn;

    @Column(name = "ends_on")
    private LocalDate endsOn;

    public boolean currentOn(LocalDate day) {
        return (startsOn == null || !startsOn.isAfter(day)) && (endsOn == null || endsOn.isAfter(day));
    }

    public boolean covers(UUID party, UUID claim) {
        return partyId.equals(party) && (claimId == null || claimId.equals(claim));
    }
}
