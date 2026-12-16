package uk.gov.hmcts.reform.civil.multiparty.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.reform.civil.multiparty.entity.AgentEngagementEntity;

import java.util.List;
import java.util.UUID;

public interface AgentEngagementRepository extends JpaRepository<AgentEngagementEntity, UUID> {

    List<AgentEngagementEntity> findByCaseReference(long caseReference);

    void deleteByCaseReference(long caseReference);
}
