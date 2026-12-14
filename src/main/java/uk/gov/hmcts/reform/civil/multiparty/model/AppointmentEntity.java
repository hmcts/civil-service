package uk.gov.hmcts.reform.civil.multiparty.model;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * An agent acting for a party, or for a group of parties, in relation to a set of claims, from {@link #starts} until
 * {@link #ends}. Ending an appointment ends the access it gave; nothing in the CCD definition changes.
 */
@Entity
@Table(name = "appointment", schema = "multiparty")
@Getter
@Setter
@Accessors(chain = true)
@NoArgsConstructor
public class AppointmentEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference", nullable = false)
    private long caseReference;

    @Column(name = "agent_id", nullable = false)
    private UUID agentId;

    @Column(name = "party_id")
    private UUID partyId;

    @Column(name = "party_group_id")
    private UUID partyGroupId;

    @Column(name = "starts", nullable = false)
    private LocalDateTime starts;

    @Column(name = "ends")
    private LocalDateTime ends;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "appointment_claim", schema = "multiparty",
        joinColumns = @JoinColumn(name = "appointment_id"))
    @Column(name = "claim_id")
    private Set<UUID> claimIds = new HashSet<>();

    public boolean isActiveAt(LocalDateTime at) {
        return !starts.isAfter(at) && (ends == null || ends.isAfter(at));
    }
}
