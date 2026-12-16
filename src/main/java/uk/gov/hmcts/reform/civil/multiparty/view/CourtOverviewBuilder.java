package uk.gov.hmcts.reform.civil.multiparty.view;

import uk.gov.hmcts.reform.civil.multiparty.access.AccessPolicy;
import uk.gov.hmcts.reform.civil.multiparty.entity.AgentEngagementEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.AgentEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.AgentKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineState;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.view.CourtOverview.PartyRow;
import uk.gov.hmcts.reform.civil.multiparty.view.CourtOverview.Standing;
import uk.gov.hmcts.reform.civil.multiparty.view.CourtOverview.Totals;
import uk.gov.hmcts.reform.civil.multiparty.view.MultipartyView.LineView;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Builds the court's overview of a case. The claims and lines come from the same view builder and access policy as
 * every other screen, so the court's view cannot drift from what the parties see; this adds the parties and where each
 * stands.
 */
public final class CourtOverviewBuilder {

    private final CaseGraph graph;
    private final AccessPolicy policy;
    private final LocalDateTime now;

    public CourtOverviewBuilder(CaseGraph graph, AccessPolicy policy, LocalDateTime now) {
        this.graph = graph;
        this.policy = policy;
        this.now = now;
    }

    public CourtOverview build() {
        MultipartyView view = new MultipartyViewBuilder(graph, policy, now).build();
        List<LineView> lines = view.claims().stream().flatMap(c -> c.lines().stream()).toList();
        int ended = (int) lines.stream().filter(l -> LineState.ENDED.name().equals(l.state())).count();
        int passed = (int) lines.stream()
            .filter(l -> !LineState.ENDED.name().equals(l.state()))
            .filter(l -> l.deadline() != null && l.deadline().isBefore(now))
            .count();
        List<PartyRow> parties = graph.parties().stream().map(this::party).toList();
        return new CourtOverview(
            view.caseReference(), view.caseState(),
            new Totals(parties.size(), view.claims().size(), lines.size() - ended, ended, passed),
            parties, view.claims());
    }

    private PartyRow party(PartyEntity party) {
        List<Standing> standings = graph.claimParties().stream()
            .filter(cp -> cp.getPartyId().equals(party.getId()))
            .map(cp -> {
                ClaimEntity claim = graph.claim(cp.getClaimId()).orElseThrow();
                return new Standing(claim.getId(), claim.getSequence(), cp.getCapacity().name(),
                                    representatives(party.getId(), claim.getId()));
            })
            .sorted(Comparator.comparingInt(Standing::claimSequence).thenComparing(Standing::capacity))
            .toList();
        return new PartyRow(party.getId(), party.getName(), party.getKind().name(), standings);
    }

    private List<String> representatives(UUID partyId, UUID claimId) {
        return graph.engagements().stream()
            .filter(e -> e.getStartsOn() == null || !e.getStartsOn().isAfter(now.toLocalDate()))
            .filter(e -> e.getEndsOn() == null || e.getEndsOn().isAfter(now.toLocalDate()))
            .filter(e -> e.getClaimId() == null || e.getClaimId().equals(claimId))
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
}
