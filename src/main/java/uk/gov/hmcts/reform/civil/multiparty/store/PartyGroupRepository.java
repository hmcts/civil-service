package uk.gov.hmcts.reform.civil.multiparty.store;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.reform.civil.multiparty.model.PartyGroupEntity;

import java.util.List;
import java.util.UUID;

public interface PartyGroupRepository extends JpaRepository<PartyGroupEntity, UUID> {

    List<PartyGroupEntity> findByCaseReference(long caseReference);
}
