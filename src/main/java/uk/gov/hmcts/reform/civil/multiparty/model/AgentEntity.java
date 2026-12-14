package uk.gov.hmcts.reform.civil.multiparty.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.Accessors;

import java.util.UUID;

/**
 * Someone who acts for or supports parties without being a party. A representative is a firm, identified by its PRD
 * organisation id, and is the only kind of agent that gets access to the case. Witnesses and experts are linked to
 * parties and claims the same way, through {@link AppointmentEntity appointments}, but never get access.
 */
@Entity
@Table(name = "agent", schema = "multiparty")
@Getter
@Setter
@Accessors(chain = true)
@NoArgsConstructor
public class AgentEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference", nullable = false)
    private long caseReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private AgentKind kind;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "organisation_id")
    private String organisationId;

    @Column(name = "email")
    private String email;

    public boolean isRepresentative() {
        return kind == AgentKind.REPRESENTATIVE;
    }
}
