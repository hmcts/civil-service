package uk.gov.hmcts.reform.civil.multiparty.access;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.multiparty.model.AgentEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.AppointmentEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ParticipationBuilder;
import uk.gov.hmcts.reform.civil.multiparty.model.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.SeedCases;
import uk.gov.hmcts.reform.civil.multiparty.view.ParticipationView;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The access policy against the seeded cases (CFTD-115 acceptance criteria).
 */
class CaseAccessPolicyTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 14, 12, 0);

    private final CaseAccessPolicy policy = new CaseAccessPolicy();
    private final CaseParticipation pileUp = SeedCases.motorwayPileUp();
    private final ClaimEntity mainClaim = pileUp.claims().get(0);
    private final ClaimEntity contribution = pileUp.claims().get(1);

    private final CaseUser aldgate = CaseUser.solicitor("aldgate-user", SeedCases.ORG_INSURER_A_FIRM);
    private final CaseUser bramley = CaseUser.solicitor("bramley-user", SeedCases.ORG_INSURER_B_FIRM);

    @Test
    void aRepresentativeActsForTheirGroupOnEachClaimTheirAppointmentCovers() {
        CaseAccess access = policy.evaluate(aldgate, pileUp, NOW);

        assertThat(names(access.actingFor(mainClaim.getId()))).hasSize(14).contains("Driver 01", "Driver 14");
        // across a second claim: the three group members who are on the contribution claim
        assertThat(names(access.actingFor(contribution.getId())))
            .containsExactlyInAnyOrder("Driver 03", "Driver 04", "Driver 05");
    }

    @Test
    void twoRepresentativesOpeningTheSameCaseSeeDifferentContent() {
        Map<String, Object> aldgateView = ParticipationView.forUser(pileUp, policy.evaluate(aldgate, pileUp, NOW),
            NOW);
        Map<String, Object> bramleyView = ParticipationView.forUser(pileUp, policy.evaluate(bramley, pileUp, NOW),
            NOW);

        assertThat(claimDetail(aldgateView, 2)).isEqualTo("FULL");
        assertThat(claimDetail(bramleyView, 2)).isEqualTo("OUTLINE");
        assertThat(party(aldgateView, 1, "Driver 01")).containsEntry("detail", "FULL");
        assertThat(party(bramleyView, 1, "Driver 01")).containsEntry("detail", "SUMMARY")
            .doesNotContainKeys("deadline", "email", "address");
        assertThat(party(bramleyView, 1, "Driver 15")).containsEntry("detail", "FULL");
        assertThat(aldgateView.get(ParticipationView.SUMMARY)).isNotEqualTo(bramleyView.get(ParticipationView.SUMMARY));
    }

    @Test
    void anActionForAPartyTheUserDoesNotRepresentIsRefused() {
        CaseAccess access = policy.evaluate(bramley, pileUp, NOW);

        CaseAccess.Decision decision = access.mayAct(Action.RESPOND, mainClaim.getId(), Set.of(id("Driver 01")));

        assertThat(decision.allowed()).isFalse();
        assertThat(decision.reason()).isEqualTo("You do not act for Driver 01 on claim 1");
    }

    @Test
    void anActionNamingAPartyOnAClaimTheUserHasNoPartInIsRefused() {
        CaseAccess access = policy.evaluate(bramley, pileUp, NOW);

        assertThat(access.mayAct(Action.RESPOND, contribution.getId(), Set.of(id("Driver 04"))).reason())
            .isEqualTo("You do not act for Driver 04 on claim 2");
        assertThat(access.mayAct(Action.RESPOND, contribution.getId(), Set.of(id("Driver 16"))).reason())
            .isEqualTo("Driver 16 is not on claim 2");
    }

    @Test
    void aRepresentativeCanActForASelectedSubsetInOneSubmission() {
        CaseAccess access = policy.evaluate(aldgate, pileUp, NOW);

        assertThat(access.mayAct(Action.RESPOND, mainClaim.getId(),
            Set.of(id("Driver 06"), id("Driver 07"), id("Driver 08"))).allowed()).isTrue();
        // one party outside the firm's clients spoils the whole submission
        assertThat(access.mayAct(Action.RESPOND, mainClaim.getId(), Set.of(id("Driver 06"), id("Driver 15")))
            .allowed()).isFalse();
        // and the capacity must match the action
        assertThat(access.mayAct(Action.DECIDE, mainClaim.getId(), Set.of(id("Driver 06"))).reason())
            .isEqualTo("Driver 06 is not a claimant on claim 1");
    }

    @Test
    void grantingAndEndingAnAppointmentChangesAccessWithNoDefinitionChange() {
        AppointmentEntity bramleys = pileUp.appointments().stream()
            .filter(appointment -> pileUp.agent(appointment.getAgentId()).getOrganisationId()
                .equals(SeedCases.ORG_INSURER_B_FIRM))
            .findFirst().orElseThrow();
        bramleys.setEnds(NOW.minusDays(1));

        assertThat(policy.evaluate(bramley, pileUp, NOW).canOpenCase()).isFalse();

        ParticipationBuilder builder = ParticipationBuilder.onto(pileUp, NOW.minusHours(1));
        AgentEntity agent = pileUp.agent(bramleys.getAgentId());
        builder.appoint(agent, pileUp.party(id("Driver 20")), mainClaim);

        CaseAccess access = policy.evaluate(bramley, pileUp, NOW);
        assertThat(names(access.partiesActedFor())).containsExactly("Driver 20");
        assertThat(access.mayAct(Action.RESPOND, mainClaim.getId(), Set.of(id("Driver 20"))).allowed()).isTrue();
    }

    @Test
    void anUnrepresentedCitizenActsOnlyForThemselves() {
        CaseAccess access = policy.evaluate(CaseUser.citizen(SeedCases.CITIZEN_DEFENDANT_IDAM_ID), pileUp, NOW);

        assertThat(names(access.partiesIAm())).containsExactly("Driver 22");
        assertThat(access.partyDetail(mainClaim.getId(), id("Driver 22"))).isEqualTo(Detail.FULL);
        assertThat(access.partyDetail(mainClaim.getId(), id("Driver 21"))).isEqualTo(Detail.SUMMARY);
        assertThat(access.claimDetail(contribution.getId())).isEqualTo(Detail.OUTLINE);
        assertThat(access.mayAct(Action.RESPOND, mainClaim.getId(), Set.of(id("Driver 22"))).allowed()).isTrue();
    }

    @Test
    void aRepresentedCitizenSeesTheirOwnDetailButActsThroughTheirRepresentative() {
        pileUp.party(id("Driver 01")).setIdamUserId("citizen-driver-01");

        CaseAccess access = policy.evaluate(CaseUser.citizen("citizen-driver-01"), pileUp, NOW);

        assertThat(access.partyDetail(mainClaim.getId(), id("Driver 01"))).isEqualTo(Detail.FULL);
        assertThat(access.mayAct(Action.RESPOND, mainClaim.getId(), Set.of(id("Driver 01"))).allowed()).isFalse();
    }

    @Test
    void staffAndJudgesSeeEverythingButOnlyStaffActForParties() {
        CaseAccess judge = policy.evaluate(CaseUser.judge("judge"), pileUp, NOW);
        CaseAccess staff = policy.evaluate(CaseUser.staff("staff"), pileUp, NOW);

        assertThat(judge.claimDetail(contribution.getId())).isEqualTo(Detail.FULL);
        assertThat(judge.partyDetail(mainClaim.getId(), id("Driver 22"))).isEqualTo(Detail.FULL);
        assertThat(judge.mayAct(Action.RESPOND, mainClaim.getId(), Set.of(id("Driver 22"))).allowed()).isFalse();
        assertThat(staff.mayAct(Action.RESPOND, mainClaim.getId(), Set.of(id("Driver 22"))).allowed()).isTrue();
    }

    @Test
    void witnessesAndExpertsNeverGiveAccess() {
        ParticipationBuilder builder = ParticipationBuilder.forCase(9L, NOW.minusDays(1));
        PartyEntity claimant = builder.individual("Ann", "Claimant");
        ClaimEntity claim = builder.claim(uk.gov.hmcts.reform.civil.multiparty.model.ClaimCategory.SPECIFIED,
            "100", "x");
        builder.claimant(claim, claimant);
        builder.appoint(builder.expert("Expert Ltd").setOrganisationId("ORG-EXPERT"), claimant, claim);

        CaseAccess access = policy.evaluate(CaseUser.solicitor("expert-user", "ORG-EXPERT"), builder.build(), NOW);

        assertThat(access.canOpenCase()).isFalse();
    }

    @Test
    void claimantsOnOneClaimDecideTogether() {
        CaseParticipation coachTrip = SeedCases.coachTrip();
        ClaimEntity claim = coachTrip.claims().get(0);
        CaseAccess pennine = policy.evaluate(CaseUser.solicitor("p", SeedCases.ORG_PASSENGERS_FIRM), coachTrip, NOW);

        CaseAccess.Decision decision = pennine.mayAct(Action.DECIDE, claim.getId(), pennine.actingFor(claim.getId()));

        assertThat(pennine.actingFor(claim.getId())).hasSize(40);
        assertThat(decision.allowed()).isFalse();
        assertThat(decision.reason()).contains("decide together");
    }

    private UUID id(String name) {
        return pileUp.parties().stream().filter(party -> party.displayName().equals(name)).findFirst()
            .orElseThrow().getId();
    }

    private List<String> names(Set<UUID> ids) {
        return ids.stream().map(partyId -> pileUp.party(partyId).displayName()).sorted().collect(Collectors.toList());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> claim(Map<String, Object> view, int number) {
        return ((List<Map<String, Object>>) view.get(ParticipationView.CLAIMS)).stream()
            .map(item -> (Map<String, Object>) item.get("value"))
            .filter(value -> value.get("number").equals(number))
            .findFirst().orElseThrow();
    }

    private static Object claimDetail(Map<String, Object> view, int number) {
        return claim(view, number).get("detail");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> party(Map<String, Object> view, int claimNumber, String name) {
        return ((List<Map<String, Object>>) claim(view, claimNumber).get("parties")).stream()
            .map(item -> (Map<String, Object>) item.get("value"))
            .filter(value -> value.get("name").equals(name))
            .findFirst().orElseThrow();
    }
}
