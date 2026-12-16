package uk.gov.hmcts.reform.civil.multiparty.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimPartyEntity;

import java.util.List;
import java.util.UUID;

public interface ClaimPartyRepository extends JpaRepository<ClaimPartyEntity, UUID> {

    List<ClaimPartyEntity> findByCaseReference(long caseReference);

    void deleteByCaseReference(long caseReference);
}
