package uk.gov.hmcts.reform.civil.multiparty.access;

import uk.gov.hmcts.reform.civil.multiparty.entity.AgentEngagementEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.AgentEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.AgentKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.Capacity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.state.Actor;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Every decision about who may see or do what on a case, for one user on one case. Views ask it what to show and
 * handlers ask it before they change anything, so the rules are in one place and are the same for reads and writes.
 *
 * <p>CCD decides only whether the user can open the case at all. Everything finer is decided here, from the parties,
 * claims and engagements of the case: there are no numbered party roles to run out of.
 */
public final class AccessPolicy {

    /** A party the user acts for, on one claim or, when the claim is null, on every claim the party is on. */
    private record Standing(UUID partyId, UUID claimId) {
    }

    private static final Set<AgentKind> KINDS_WITH_ACCESS = Set.of(
        AgentKind.REPRESENTATIVE, AgentKind.LITIGATION_FRIEND);

    private final CaseGraph graph;
    private final CaseUser user;
    private final Set<Standing> standings = new HashSet<>();

    public AccessPolicy(CaseGraph graph, CaseUser user, LocalDate today) {
        this.graph = graph;
        this.user = user;
        if (user.idamId() != null) {
            graph.parties().stream()
                .filter(p -> user.idamId().equals(p.getIdamId()))
                .forEach(p -> standings.add(new Standing(p.getId(), null)));
        }
        graph.agents().stream()
            .filter(a -> KINDS_WITH_ACCESS.contains(a.getKind()))
            .filter(this::isUser)
            .forEach(agent -> graph.engagements().stream()
                .filter(e -> e.getAgentId().equals(agent.getId()))
                .filter(e -> current(e, today))
                .forEach(this::addStandings));
    }

    /** Whether the user has any business on the case. CCD admits them; this is the service's own check. */
    public boolean hasAccess() {
        return seesEverything() || !standings.isEmpty();
    }

    /** The parties the user is, or acts for, on any claim. */
    public Set<UUID> ownPartyIds() {
        Set<UUID> ids = new HashSet<>();
        standings.forEach(s -> ids.add(s.partyId()));
        return ids;
    }

    /** The parties the user is, or acts for, on this claim. */
    public Set<UUID> ownPartyIdsOn(UUID claimId) {
        Set<UUID> onClaim = new HashSet<>();
        for (ClaimPartyEntity claimParty : graph.claimParties()) {
            if (claimParty.getClaimId().equals(claimId) && actsFor(claimParty.getPartyId(), claimId)) {
                onClaim.add(claimParty.getPartyId());
            }
        }
        return onClaim;
    }

    public Visibility claim(UUID claimId) {
        if (seesEverything()) {
            return Visibility.FULL;
        }
        return ownPartyIdsOn(claimId).isEmpty() ? Visibility.NONE : Visibility.FULL;
    }

    /**
     * A party to a claim sees every line on it in summary, because statements of case are served on every party. The
     * detail of a line is for the parties to that line.
     */
    public Visibility line(ClaimLineEntity line) {
        if (seesEverything()) {
            return Visibility.FULL;
        }
        Set<UUID> own = ownPartyIdsOn(line.getClaimId());
        if (own.isEmpty()) {
            return Visibility.NONE;
        }
        return graph.partyIdsOn(line).stream().anyMatch(own::contains) ? Visibility.FULL : Visibility.SUMMARY;
    }

    /** A user sees in full the parties they act for, and by name the other parties to claims they are on. */
    public Visibility party(PartyEntity party) {
        if (seesEverything() || ownPartyIds().contains(party.getId())) {
            return Visibility.FULL;
        }
        boolean sharesAClaim = graph.claimParties().stream()
            .filter(cp -> cp.getPartyId().equals(party.getId()))
            .anyMatch(cp -> !ownPartyIdsOn(cp.getClaimId()).isEmpty());
        return sharesAClaim ? Visibility.SUMMARY : Visibility.NONE;
    }

    /**
     * Whether the user may take a step that belongs to this kind of actor on this line. A claimant's step may be for
     * only some of the line's claimants; the user must act for every one of those.
     */
    public boolean mayAct(ClaimLineEntity line, Actor actor, Set<UUID> forClaimantPartyIds) {
        return switch (actor) {
            case SYSTEM -> user.system();
            case COURT -> user.court();
            case DEFENDANT -> actsFor(graph.defendantPartyId(line), line.getClaimId());
            case CLAIMANT -> {
                Set<UUID> onLine = graph.claimantPartyIds(line);
                Set<UUID> named = forClaimantPartyIds == null || forClaimantPartyIds.isEmpty()
                    ? onLine : forClaimantPartyIds;
                yield !named.isEmpty() && onLine.containsAll(named)
                    && named.stream().allMatch(id -> actsFor(id, line.getClaimId()));
            }
        };
    }

    /** The claimants on a line the user can act for: the ones a claimant's step can be taken for. */
    public Set<UUID> claimantsUserActsFor(ClaimLineEntity line) {
        Set<UUID> ids = new HashSet<>(graph.claimantPartyIds(line));
        ids.removeIf(id -> !actsFor(id, line.getClaimId()));
        return ids;
    }

    /** The capacities the user holds on a claim: both, for someone acting for a claimant and a defendant on it. */
    public Set<Capacity> capacitiesOn(UUID claimId) {
        Set<Capacity> capacities = new HashSet<>();
        graph.claimParties().stream()
            .filter(cp -> cp.getClaimId().equals(claimId) && actsFor(cp.getPartyId(), claimId))
            .forEach(cp -> capacities.add(cp.getCapacity()));
        return capacities;
    }

    private boolean actsFor(UUID partyId, UUID claimId) {
        return standings.contains(new Standing(partyId, null)) || standings.contains(new Standing(partyId, claimId));
    }

    private boolean seesEverything() {
        return user.court() || user.system();
    }

    private boolean isUser(AgentEntity agent) {
        return user.idamId() != null && user.idamId().equals(agent.getIdamId())
            || user.organisationId() != null && user.organisationId().equals(agent.getOrganisationId());
    }

    private static boolean current(AgentEngagementEntity engagement, LocalDate today) {
        return (engagement.getStartsOn() == null || !engagement.getStartsOn().isAfter(today))
            && (engagement.getEndsOn() == null || engagement.getEndsOn().isAfter(today));
    }

    private void addStandings(AgentEngagementEntity engagement) {
        Set<UUID> partyIds = engagement.getPartyGroupId() != null
            ? graph.membersOf(engagement.getPartyGroupId())
            : Set.of(Objects.requireNonNull(engagement.getPartyId()));
        partyIds.forEach(id -> standings.add(new Standing(id, engagement.getClaimId())));
    }
}
