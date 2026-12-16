package uk.gov.hmcts.reform.civil.multiparty.view;

import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.multiparty.access.AccessPolicy;
import uk.gov.hmcts.reform.civil.multiparty.access.Visibility;
import uk.gov.hmcts.reform.civil.multiparty.entity.AgentEngagementEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.AgentEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.AgentKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.Capacity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.Hold;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger;
import uk.gov.hmcts.reform.civil.multiparty.state.Actor;
import uk.gov.hmcts.reform.civil.multiparty.state.CaseStateDeriver;
import uk.gov.hmcts.reform.civil.multiparty.state.LineTransition;
import uk.gov.hmcts.reform.civil.multiparty.view.MultipartyView.ActionView;
import uk.gov.hmcts.reform.civil.multiparty.view.MultipartyView.ClaimView;
import uk.gov.hmcts.reform.civil.multiparty.view.MultipartyView.LineView;
import uk.gov.hmcts.reform.civil.multiparty.view.MultipartyView.PartyView;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Builds the case one user may see. Every read goes through the access policy here; there is no other way for case
 * content to reach a screen.
 */
public final class MultipartyViewBuilder {

    /** Above this many claimants on a line the names are left out; the count is always given. */
    static final int NAMED_CLAIMANTS_LIMIT = 10;

    private final CaseGraph graph;
    private final AccessPolicy policy;
    private final LocalDateTime now;
    private final CaseLedger ledger;

    public MultipartyViewBuilder(CaseGraph graph, AccessPolicy policy, LocalDateTime now) {
        this.graph = graph;
        this.policy = policy;
        this.now = now;
        this.ledger = new CaseLedger(graph);
    }

    public MultipartyView build() {
        List<ClaimView> claims = graph.claimsInOrder().stream()
            .filter(c -> policy.claim(c.getId()) != Visibility.NONE)
            .map(this::claim)
            .toList();
        List<String> actingFor = graph.parties().stream()
            .filter(p -> policy.ownPartyIds().contains(p.getId()))
            .map(PartyEntity::getName)
            .sorted()
            .toList();
        return new MultipartyView(
            graph.caseReference(),
            CaseStateDeriver.derive(graph).map(CaseState::name).orElse(null),
            actingFor,
            claims);
    }

    private ClaimView claim(ClaimEntity claim) {
        Integer originSequence = claim.getOriginClaimId() == null ? null
            : graph.claim(claim.getOriginClaimId()).map(ClaimEntity::getSequence).orElse(null);
        return new ClaimView(
            claim.getId(), claim.getSequence(), claim.getKind().name(), claim.getCategory().name(), originSequence,
            claim.getSummary(), claim.getAmount(), claim.getState().name(), hold(claim.getHold()),
            policy.capacitiesOn(claim.getId()).stream().map(Enum::name).sorted().toList(),
            graph.claimParties(claim.getId(), Capacity.CLAIMANT).size(),
            graph.claimParties(claim.getId(), Capacity.DEFENDANT).size(),
            parties(claim.getId(), Capacity.CLAIMANT), parties(claim.getId(), Capacity.DEFENDANT),
            graph.lines(claim.getId()).stream()
                .filter(l -> policy.line(l) != Visibility.NONE)
                .sorted(Comparator.comparing(l -> graph.party(graph.defendantPartyId(l)).orElseThrow().getName()))
                .map(l -> line(claim, l))
                .toList());
    }

    private LineView line(ClaimEntity claim, ClaimLineEntity line) {
        boolean detail = policy.line(line) == Visibility.FULL;
        Set<UUID> claimantIds = graph.claimantPartyIds(line);
        List<PartyView> claimants = claimantIds.size() > NAMED_CLAIMANTS_LIMIT ? null
            : claimantIds.stream().map(this::party).sorted(Comparator.comparing(PartyView::name)).toList();
        List<LineTransition> open = ledger.available(line.getId(), now);
        List<ActionView> actions = open.stream()
            .filter(t -> policy.mayAct(line, t.actor(), policy.claimantsUserActsFor(line)))
            .map(t -> new ActionView(t.action().name(), t.actor().name(),
                                     t.actor() == Actor.CLAIMANT && claimantIds.size() > 1))
            .toList();
        String waitingFor = open.stream()
            .map(t -> t.actor().name())
            .filter(a -> !a.equals(Actor.SYSTEM.name()))
            .distinct().sorted().reduce((a, b) -> a + ", " + b).orElse(null);
        Hold hold = claim.getHold() != null && claim.getHold() != Hold.NONE ? claim.getHold() : line.getHold();
        return new LineView(
            line.getId(), party(graph.defendantPartyId(line)), claimantIds.size(), claimants,
            line.getState().name(), hold(hold), detail,
            line.getResponseType() == null ? null : line.getResponseType().name(),
            detail ? line.getAmountAdmitted() : null,
            line.getStepDeadline() != null ? line.getStepDeadline() : openDeadline(line),
            line.getOutcome() == null ? null : line.getOutcome().name(),
            detail ? line.isLiabilityDecided() : null,
            waitingFor, actions);
    }

    /** The response deadline matters only while a response is awaited. */
    private LocalDateTime openDeadline(ClaimLineEntity line) {
        return line.getRespondedAt() == null && line.getOutcome() == null ? line.getResponseDeadline() : null;
    }

    private List<PartyView> parties(UUID claimId, Capacity capacity) {
        List<UUID> ids = graph.claimParties(claimId, capacity).stream().map(cp -> cp.getPartyId()).toList();
        if (ids.size() > NAMED_CLAIMANTS_LIMIT) {
            Set<UUID> own = policy.ownPartyIdsOn(claimId);
            return ids.stream().filter(own::contains).limit(NAMED_CLAIMANTS_LIMIT).map(this::party).toList();
        }
        return ids.stream().map(this::party).toList();
    }

    private PartyView party(UUID partyId) {
        PartyEntity party = graph.party(partyId).orElseThrow();
        Visibility visibility = policy.party(party);
        return new PartyView(
            party.getId(), party.getName(), policy.ownPartyIds().contains(partyId), representatives(partyId),
            visibility == Visibility.FULL ? party.getDetails() : null);
    }

    private List<String> representatives(UUID partyId) {
        return graph.engagements().stream()
            .filter(e -> e.getEndsOn() == null || e.getEndsOn().isAfter(now.toLocalDate()))
            .filter(e -> covers(e, partyId))
            .map(e -> graph.agents().stream().filter(a -> a.getId().equals(e.getAgentId())).findFirst())
            .flatMap(java.util.Optional::stream)
            .filter(a -> a.getKind() == AgentKind.REPRESENTATIVE)
            .map(AgentEntity::getName)
            .distinct().sorted().toList();
    }

    private boolean covers(AgentEngagementEntity engagement, UUID partyId) {
        return partyId.equals(engagement.getPartyId())
            || engagement.getPartyGroupId() != null && graph.membersOf(engagement.getPartyGroupId()).contains(partyId);
    }

    private static String hold(Hold hold) {
        return hold == null || hold == Hold.NONE ? null : hold.name();
    }
}
