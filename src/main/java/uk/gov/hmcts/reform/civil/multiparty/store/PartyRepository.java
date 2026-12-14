package uk.gov.hmcts.reform.civil.multiparty.store;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.reform.civil.multiparty.model.PartyEntity;

import java.util.List;
import java.util.UUID;

public interface PartyRepository extends JpaRepository<PartyEntity, UUID> {

    List<PartyEntity> findByCaseReference(long caseReference);
}
