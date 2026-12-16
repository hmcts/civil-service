package uk.gov.hmcts.reform.civil.multiparty.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Who an agent acts for, on which claim, and for how long. The target is one party or one group. A null claim means
 * every claim the party is on.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "agent_engagement", schema = "multiparty")
public class AgentEngagementEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference")
    private long caseReference;

    @Column(name = "agent_id")
    private UUID agentId;

    @Column(name = "party_id")
    private UUID partyId;

    @Column(name = "party_group_id")
    private UUID partyGroupId;

    @Column(name = "claim_id")
    private UUID claimId;

    @Column(name = "starts_on")
    private LocalDate startsOn;

    @Column(name = "ends_on")
    private LocalDate endsOn;
}
