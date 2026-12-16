package uk.gov.hmcts.reform.civil.multiparty.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;

import java.util.List;
import java.util.UUID;

public interface ClaimLineRepository extends JpaRepository<ClaimLineEntity, UUID> {

    List<ClaimLineEntity> findByCaseReference(long caseReference);

    void deleteByCaseReference(long caseReference);
}
