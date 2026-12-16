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
 * Someone who acts for or supports parties without being one. A representative can use the service, for the parties
 * its engagements name. Witnesses, experts and litigation friends are recorded the same way but have no access.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "agent", schema = "multiparty")
public class AgentEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference")
    private long caseReference;

    @Enumerated(EnumType.STRING)
    private AgentKind kind;

    private String name;

    /** The organisation whose users act as this representative. */
    @Column(name = "organisation_id")
    private String organisationId;

    @Column(name = "idam_id")
    private String idamId;
}
