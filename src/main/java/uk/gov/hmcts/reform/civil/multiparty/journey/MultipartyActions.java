package uk.gov.hmcts.reform.civil.multiparty.journey;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.multiparty.access.Action;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseAccess;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseAccessPolicy;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimantDecision;
import uk.gov.hmcts.reform.civil.multiparty.model.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.state.CaseStateDeriver;
import uk.gov.hmcts.reform.civil.multiparty.state.ClaimEngine;
import uk.gov.hmcts.reform.civil.multiparty.store.CaseParticipationStore;
import uk.gov.hmcts.reform.civil.service.Time;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The actions behind the service-owned screens: respond for a selection of defendants, decide on their responses.
 * Each one asks the access policy first, then the state machines, and changes nothing unless every part of the
 * submission is allowed. The same code serves two defendants or twenty: nothing here knows a numbered slot.
 */
@Service
@RequiredArgsConstructor
public class MultipartyActions {

    private final CaseParticipationStore store;
    private final Time time;
    private final ClaimEngine engine = new ClaimEngine();
    private final CaseAccessPolicy policy = new CaseAccessPolicy();

    /** One defendant's response within a submission. */
    public record DefendantResponse(UUID defendantId, ResponseType response, BigDecimal amountAdmitted) {
    }

    /** Responses for one or more defendants on one claim, given in one sitting. */
    public record RespondRequest(UUID claimId, List<DefendantResponse> responses) {
    }

    /** The claimants' decision on one defendant's response. */
    public record DefendantDecision(UUID defendantId, ClaimantDecision decision) {
    }

    /** Decisions on one or more defendants on one claim, made by (or for) the claimants named. */
    public record DecideRequest(UUID claimId, Set<UUID> claimantIds, List<DefendantDecision> decisions) {
    }

    /** What changed: the derived CCD state, and a line for the case history. */
    public record Outcome(CaseState caseState, String summary) {
    }

    @Transactional
    public Outcome respond(CaseUser user, long caseReference, CaseState current, RespondRequest request) {
        CaseParticipation c = load(caseReference);
        Outcome outcome = respond(user, c, current, request, time.now());
        store.save(c);
        return outcome;
    }

    public Outcome respond(CaseUser user, CaseParticipation c, CaseState current, RespondRequest request,
                           LocalDateTime now) {
        Set<UUID> defendants = request.responses().stream()
            .map(DefendantResponse::defendantId)
            .collect(Collectors.toSet());
        policy.evaluate(user, c, now).mayAct(Action.RESPOND, request.claimId(), defendants).orThrow();
        for (DefendantResponse response : request.responses()) {
            engine.respond(c, request.claimId(), response.defendantId(), response.response(),
                response.amountAdmitted(), now);
        }
        return new Outcome(CaseStateDeriver.derive(c, current), request.responses().stream()
            .map(response -> c.party(response.defendantId()).displayName() + ": "
                + response.response().name().toLowerCase().replace('_', ' '))
            .collect(Collectors.joining("; ", "Responses filed for claim " + c.claim(request.claimId())
                .getClaimNumber() + " (", ")")));
    }

    @Transactional
    public Outcome decide(CaseUser user, long caseReference, CaseState current, DecideRequest request) {
        CaseParticipation c = load(caseReference);
        Outcome outcome = decide(user, c, current, request, time.now());
        store.save(c);
        return outcome;
    }

    public Outcome decide(CaseUser user, CaseParticipation c, CaseState current, DecideRequest request,
                          LocalDateTime now) {
        CaseAccess access = policy.evaluate(user, c, now);
        access.mayAct(Action.DECIDE, request.claimId(), request.claimantIds()).orThrow();
        for (DefendantDecision decision : request.decisions()) {
            engine.decide(c, request.claimId(), decision.defendantId(), decision.decision(), now);
        }
        return new Outcome(CaseStateDeriver.derive(c, current), request.decisions().stream()
            .map(decision -> c.party(decision.defendantId()).displayName() + ": "
                + decision.decision().name().toLowerCase().replace('_', ' '))
            .collect(Collectors.joining("; ", "Decisions for claim " + c.claim(request.claimId())
                .getClaimNumber() + " (", ")")));
    }

    private CaseParticipation load(long caseReference) {
        return store.load(caseReference).orElseThrow(() -> new IllegalStateException(
            "Case " + caseReference + " is not on the multiparty model"));
    }
}
