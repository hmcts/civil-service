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

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * A named set of parties, used to say who a representative acts for. A group has no state: its members' positions do,
 * and anything shown for the group as a whole (for example "40 of 52 have responded") is derived from them.
 */
@Entity
@Table(name = "party_group", schema = "multiparty")
@Getter
@Setter
@Accessors(chain = true)
@NoArgsConstructor
public class PartyGroupEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference", nullable = false)
    private long caseReference;

    @Column(name = "name", nullable = false)
    private String name;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "party_group_member", schema = "multiparty",
        joinColumns = @JoinColumn(name = "party_group_id"))
    @Column(name = "party_id")
    private Set<UUID> memberIds = new HashSet<>();
}
