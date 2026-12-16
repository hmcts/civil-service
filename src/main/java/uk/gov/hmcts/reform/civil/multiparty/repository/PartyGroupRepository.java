package uk.gov.hmcts.reform.civil.multiparty.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyGroupEntity;

import java.util.List;
import java.util.UUID;

public interface PartyGroupRepository extends JpaRepository<PartyGroupEntity, UUID> {

    List<PartyGroupEntity> findByCaseReference(long caseReference);

    void deleteByCaseReference(long caseReference);
}
