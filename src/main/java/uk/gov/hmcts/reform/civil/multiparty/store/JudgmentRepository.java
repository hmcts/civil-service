package uk.gov.hmcts.reform.civil.multiparty.store;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.reform.civil.multiparty.model.JudgmentEntity;

import java.util.List;
import java.util.UUID;

public interface JudgmentRepository extends JpaRepository<JudgmentEntity, UUID> {

    List<JudgmentEntity> findByCaseReference(long caseReference);
}
