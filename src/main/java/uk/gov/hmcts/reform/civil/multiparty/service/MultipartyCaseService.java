package uk.gov.hmcts.reform.civil.multiparty.service;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.reform.civil.multiparty.access.AccessDeniedOnCaseException;
import uk.gov.hmcts.reform.civil.multiparty.access.AccessPolicy;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraphLoader;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraphStore;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger.LineRequest;
import uk.gov.hmcts.reform.civil.multiparty.state.LineStateMachine;
import uk.gov.hmcts.reform.civil.multiparty.state.LineTransition;
import uk.gov.hmcts.reform.civil.multiparty.view.CourtOverview;
import uk.gov.hmcts.reform.civil.multiparty.view.CourtOverviewBuilder;
import uk.gov.hmcts.reform.civil.multiparty.view.MultipartyView;
import uk.gov.hmcts.reform.civil.multiparty.view.MultipartyViewBuilder;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The only way in to a case's parties and claims for a user. A read returns what the access policy lets that user
 * see; a write is refused unless the policy lets that user take that step on that line.
 */
@Service
@Profile("!contract-test")
@RequiredArgsConstructor
public class MultipartyCaseService {

    private final CaseGraphLoader loader;
    private final CaseGraphStore store;

    @Transactional(readOnly = true)
    public MultipartyView view(long caseReference, CaseUser user, LocalDateTime now) {
        CaseGraph graph = loader.load(caseReference);
        AccessPolicy policy = new AccessPolicy(graph, user, now.toLocalDate());
        if (graph.isEmpty() || !policy.hasAccess()) {
            // The same answer whether the case does not exist or is not theirs, so nothing leaks either way.
            throw new AccessDeniedOnCaseException();
        }
        return new MultipartyViewBuilder(graph, policy, now).build();
    }

    /** The whole case, for a judge or court staff only. */
    @Transactional(readOnly = true)
    public CourtOverview overview(long caseReference, CaseUser user, LocalDateTime now) {
        CaseGraph graph = loader.load(caseReference);
        if (graph.isEmpty() || !user.court()) {
            throw new AccessDeniedOnCaseException();
        }
        return new CourtOverviewBuilder(graph, new AccessPolicy(graph, user, now.toLocalDate()), now).build();
    }

    @Transactional
    public MultipartyView act(long caseReference, UUID lineId, LineRequest request, CaseUser user) {
        CaseGraph graph = loader.load(caseReference);
        AccessPolicy policy = new AccessPolicy(graph, user, request.now().toLocalDate());
        ClaimLineEntity line = graph.line(lineId).orElseThrow(AccessDeniedOnCaseException::new);
        ClaimEntity claim = graph.claim(line.getClaimId()).orElseThrow();
        CaseLedger ledger = new CaseLedger(graph);

        LineTransition transition = LineStateMachine
            .find(ledger.lineContext(claim, line, request), request.action())
            .orElseThrow(() -> new ActionNotAllowedException(
                request.action() + " is not allowed on a line that is " + line.getState()));
        if (!policy.mayAct(line, transition.actor(), request.claimantPartyIds())) {
            throw new AccessDeniedOnCaseException();
        }
        ledger.act(lineId, request);
        store.save(graph);
        return new MultipartyViewBuilder(graph, policy, request.now()).build();
    }
}
