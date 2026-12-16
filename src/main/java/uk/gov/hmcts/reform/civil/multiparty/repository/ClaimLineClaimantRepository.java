package uk.gov.hmcts.reform.civil.multiparty.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineClaimantEntity;

import java.util.List;
import java.util.UUID;

public interface ClaimLineClaimantRepository extends JpaRepository<ClaimLineClaimantEntity, UUID> {

    List<ClaimLineClaimantEntity> findByCaseReference(long caseReference);

    void deleteByCaseReference(long caseReference);
}
