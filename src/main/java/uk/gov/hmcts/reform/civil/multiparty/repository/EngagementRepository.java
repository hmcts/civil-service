package uk.gov.hmcts.reform.civil.multiparty.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.reform.civil.multiparty.entity.EngagementEntity;

import java.util.List;
import java.util.UUID;

public interface EngagementRepository extends JpaRepository<EngagementEntity, UUID> {

    List<EngagementEntity> findByCaseReference(long caseReference);
}
