package uk.gov.hmcts.reform.civil.multiparty.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyGroupMemberEntity;

import java.util.List;
import java.util.UUID;

public interface PartyGroupMemberRepository extends JpaRepository<PartyGroupMemberEntity, UUID> {

    List<PartyGroupMemberEntity> findByCaseReference(long caseReference);

    void deleteByCaseReference(long caseReference);
}
