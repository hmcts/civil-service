package uk.gov.hmcts.reform.civil.multiparty.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * A named set of parties, used to say who someone acts for. A group can sit inside another group.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "party_group", schema = "multiparty")
public class PartyGroupEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference")
    private long caseReference;

    private String label;

    @Column(name = "parent_group_id")
    private UUID parentGroupId;
}
