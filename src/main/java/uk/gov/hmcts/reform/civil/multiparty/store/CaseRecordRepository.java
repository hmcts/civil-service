package uk.gov.hmcts.reform.civil.multiparty.store;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseRecordEntity;

public interface CaseRecordRepository extends JpaRepository<CaseRecordEntity, Long> {
}
