package uk.gov.hmcts.reform.civil.multiparty.access;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.multiparty.entity.AgentKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.Capacity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.seed.SeedCase;
import uk.gov.hmcts.reform.civil.multiparty.seed.SeedCases;
import uk.gov.hmcts.reform.civil.multiparty.state.Actor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AccessPolicyTest {

    private static final LocalDateTime ISSUED = LocalDateTime.of(2026, 1, 5, 10, 0);
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 1);

    @Test
    void twoDefendantSolicitorsOnTheSameCaseSeeDifferentThings() {
        CaseGraph graph = SeedCases.oneVTwo(1L, ISSUED).graph();
        ClaimLineEntity lineA = graph.lines().get(0);
        ClaimLineEntity lineB = graph.lines().get(1);
        AccessPolicy solicitorA = policy(graph, CaseUser.professional("u-a", SeedCases.DEFENDANT_FIRM_A));
        AccessPolicy solicitorB = policy(graph, CaseUser.professional("u-b", SeedCases.DEFENDANT_FIRM_B));

        assertThat(solicitorA.line(lineA)).isEqualTo(Visibility.FULL);
        assertThat(solicitorA.line(lineB)).isEqualTo(Visibility.SUMMARY);
        assertThat(solicitorB.line(lineA)).isEqualTo(Visibility.SUMMARY);
        assertThat(solicitorB.line(lineB)).isEqualTo(Visibility.FULL);

        assertThat(solicitorA.mayAct(lineA, Actor.DEFENDANT, Set.of())).isTrue();
        assertThat(solicitorA.mayAct(lineB, Actor.DEFENDANT, Set.of())).isFalse();
        assertThat(solicitorA.mayAct(lineA, Actor.CLAIMANT, Set.of())).isFalse();
        assertThat(solicitorA.mayAct(lineA, Actor.COURT, Set.of())).isFalse();

        PartyEntity otherDefendant = graph.party(graph.defendantPartyId(lineB)).orElseThrow();
        assertThat(solicitorA.party(otherDefendant)).isEqualTo(Visibility.SUMMARY);
    }

    @Test
    void theClaimantSolicitorSeesAndActsOnEveryLine() {
        CaseGraph graph = SeedCases.oneVTwo(1L, ISSUED).graph();
        AccessPolicy claimantSolicitor = policy(graph, CaseUser.professional("u-c", SeedCases.CLAIMANT_FIRM));

        assertThat(graph.lines()).allSatisfy(line -> {
            assertThat(claimantSolicitor.line(line)).isEqualTo(Visibility.FULL);
            assertThat(claimantSolicitor.mayAct(line, Actor.CLAIMANT, Set.of())).isTrue();
            assertThat(claimantSolicitor.mayAct(line, Actor.DEFENDANT, Set.of())).isFalse();
        });
    }

    @Test
    void strangerToTheCaseSeesNothingAndCourtStaffSeeEverything() {
        CaseGraph graph = SeedCases.oneVTwo(1L, ISSUED).graph();
        AccessPolicy stranger = policy(graph, CaseUser.professional("u-x", "ORG-OTHER"));
        AccessPolicy court = policy(graph, CaseUser.courtUser("u-judge"));

        assertThat(stranger.hasAccess()).isFalse();
        assertThat(graph.lines()).allSatisfy(l -> assertThat(stranger.line(l)).isEqualTo(Visibility.NONE));
        assertThat(graph.parties()).allSatisfy(p -> assertThat(stranger.party(p)).isEqualTo(Visibility.NONE));
        assertThat(graph.lines()).allSatisfy(l -> {
            assertThat(court.line(l)).isEqualTo(Visibility.FULL);
            assertThat(court.mayAct(l, Actor.COURT, Set.of())).isTrue();
            assertThat(court.mayAct(l, Actor.DEFENDANT, Set.of())).isFalse();
        });
    }

    @Test
    void anUnrepresentedDefendantAmongTwentySeesOnlyTheirOwnLineInFull() {
        CaseGraph graph = SeedCases.manyDefendants(1L, 20, ISSUED).graph();
        AccessPolicy tenant = policy(graph, CaseUser.person("idam-tenant-4"));

        List<ClaimLineEntity> full = graph.lines().stream()
            .filter(l -> tenant.line(l) == Visibility.FULL).toList();
        assertThat(full).hasSize(1);
        assertThat(graph.party(graph.defendantPartyId(full.getFirst())).orElseThrow().getName())
            .isEqualTo("Tenant 4");
        assertThat(graph.lines()).filteredOn(l -> tenant.line(l) == Visibility.SUMMARY).hasSize(19);
        assertThat(tenant.ownPartyIds()).hasSize(1);
    }

    @Test
    void oneFirmActsForFiftyClaimantsThroughAGroup() {
        CaseGraph graph = SeedCases.manyClaimants(1L, 50, ISSUED).graph();
        AccessPolicy groupFirm = policy(graph, CaseUser.professional("u-g", SeedCases.GROUP_FIRM));
        ClaimLineEntity line = graph.lines().getFirst();

        assertThat(groupFirm.claimantsUserActsFor(line)).hasSize(50);
        assertThat(groupFirm.mayAct(line, Actor.CLAIMANT, Set.of())).isTrue();
        UUID oneClaimant = graph.claimantPartyIds(line).iterator().next();
        assertThat(groupFirm.mayAct(line, Actor.CLAIMANT, Set.of(oneClaimant))).isTrue();
    }

    @Test
    void anEngagementCoversOnlyTheClaimsItNames() {
        CaseGraph graph = SeedCases.constructionChain(1L, ISSUED).graph();
        List<ClaimEntity> claims = graph.claimsInOrder();
        ClaimEntity main = claims.get(0);
        ClaimEntity counterclaim = claims.get(1);
        ClaimEntity contribution = claims.get(2);
        ClaimEntity bricks = claims.get(3);
        AccessPolicy groupFirm = policy(graph, CaseUser.professional("u-g", SeedCases.GROUP_FIRM));

        assertThat(groupFirm.claim(main.getId())).isEqualTo(Visibility.FULL);
        assertThat(groupFirm.capacitiesOn(main.getId())).containsExactly(Capacity.DEFENDANT);
        assertThat(groupFirm.capacitiesOn(counterclaim.getId())).containsExactly(Capacity.CLAIMANT);
        // The firm's two clients are on opposite sides of the contribution claim, so it is not engaged on it.
        assertThat(groupFirm.claim(contribution.getId())).isEqualTo(Visibility.NONE);
        assertThat(groupFirm.claim(bricks.getId())).isEqualTo(Visibility.NONE);
    }

    @Test
    void partyOnOneClaimDoesNotSeeTheOthers() {
        CaseGraph graph = SeedCases.constructionChain(1L, ISSUED).graph();
        List<ClaimEntity> claims = graph.claimsInOrder();
        AccessPolicy supplierFirm = policy(graph, CaseUser.professional("u-b", SeedCases.DEFENDANT_FIRM_B));
        AccessPolicy homeowner = policy(graph, CaseUser.person("idam-homeowner"));

        assertThat(supplierFirm.claim(claims.get(3).getId())).isEqualTo(Visibility.FULL);
        assertThat(claims.subList(0, 3))
            .allSatisfy(c -> assertThat(supplierFirm.claim(c.getId())).isEqualTo(Visibility.NONE));
        assertThat(homeowner.capacitiesOn(claims.get(0).getId())).containsExactly(Capacity.CLAIMANT);
        assertThat(homeowner.capacitiesOn(claims.get(1).getId())).containsExactly(Capacity.DEFENDANT);
        assertThat(homeowner.claim(claims.get(2).getId())).isEqualTo(Visibility.NONE);
    }

    @Test
    void witnessesAndExpertsHaveNoAccess() {
        CaseGraph graph = SeedCases.constructionChain(1L, ISSUED).graph();
        assertThat(graph.agents()).anyMatch(a -> a.getKind() == AgentKind.EXPERT);

        assertThat(policy(graph, CaseUser.person("idam-expert")).hasAccess()).isFalse();
    }

    @Test
    void anEngagementThatHasEndedGivesNoAccessAndTheNewFirmTakesOver() {
        SeedCase seed = SeedCases.oneVOne(1L, ISSUED);
        CaseGraph graph = seed.graph();
        UUID defendant = graph.defendantPartyId(graph.lines().getFirst());
        graph.engagements().stream()
            .filter(e -> defendant.equals(e.getPartyId()))
            .forEach(e -> e.setEndsOn(LocalDate.of(2026, 2, 1)));
        UUID newFirm = seed.agent(AgentKind.REPRESENTATIVE, "Defence B LLP", SeedCases.DEFENDANT_FIRM_B, null);
        seed.engageForParty(newFirm, defendant, null, LocalDate.of(2026, 2, 1), null);

        assertThat(policy(graph, CaseUser.professional("u-a", SeedCases.DEFENDANT_FIRM_A)).hasAccess()).isFalse();
        assertThat(policy(graph, CaseUser.professional("u-b", SeedCases.DEFENDANT_FIRM_B))
                       .mayAct(graph.lines().getFirst(), Actor.DEFENDANT, Set.of())).isTrue();
    }

    private static AccessPolicy policy(CaseGraph graph, CaseUser user) {
        return new AccessPolicy(graph, user, TODAY);
    }
}
