package uk.gov.hmcts.reform.civil.multiparty.store;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;

import java.util.List;
import java.util.UUID;

public interface ClaimPartyRepository extends JpaRepository<ClaimPartyEntity, UUID> {

    List<ClaimPartyEntity> findByCaseReference(long caseReference);
}
