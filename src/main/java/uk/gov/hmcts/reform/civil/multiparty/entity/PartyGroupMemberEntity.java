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

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "party_group_member", schema = "multiparty")
public class PartyGroupMemberEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference")
    private long caseReference;

    @Column(name = "group_id")
    private UUID groupId;

    @Column(name = "party_id")
    private UUID partyId;
}
