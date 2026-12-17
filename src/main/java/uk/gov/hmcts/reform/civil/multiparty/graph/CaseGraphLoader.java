package uk.gov.hmcts.reform.civil.multiparty.graph;

import uk.gov.hmcts.reform.civil.multiparty.repository.EngagementRepository;
import java.util.ArrayList;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.reform.civil.multiparty.repository.ClaimLineClaimantRepository;
import uk.gov.hmcts.reform.civil.multiparty.repository.ClaimLineRepository;
import uk.gov.hmcts.reform.civil.multiparty.repository.ClaimPartyRepository;
import uk.gov.hmcts.reform.civil.multiparty.repository.ClaimRepository;
import uk.gov.hmcts.reform.civil.multiparty.repository.PartyRepository;

@Service
@Profile("!contract-test")
@RequiredArgsConstructor
public class CaseGraphLoader {

    private final PartyRepository parties;
    private final ClaimRepository claims;
    private final ClaimPartyRepository claimParties;
    private final ClaimLineRepository lines;
    private final ClaimLineClaimantRepository lineClaimants;
    private final EngagementRepository engagements;

    @Transactional(readOnly = true)
    public CaseGraph load(long caseReference) {
        return new CaseGraph(
            caseReference,
            new ArrayList<>(parties.findByCaseReference(caseReference)),
            new ArrayList<>(claims.findByCaseReference(caseReference)),
            new ArrayList<>(claimParties.findByCaseReference(caseReference)),
            new ArrayList<>(lines.findByCaseReference(caseReference)),
            new ArrayList<>(lineClaimants.findByCaseReference(caseReference)),
            new ArrayList<>(engagements.findByCaseReference(caseReference))
        );
    }
}
