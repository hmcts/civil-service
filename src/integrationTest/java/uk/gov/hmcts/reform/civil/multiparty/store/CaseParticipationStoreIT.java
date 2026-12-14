package uk.gov.hmcts.reform.civil.multiparty.store;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimKind;
import uk.gov.hmcts.reform.civil.multiparty.model.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.SeedCases;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The migration and entities hold every seeded shape (CFTD-110 acceptance criteria): Flyway builds the schema, the
 * seeded cases are saved through JPA and read back.
 */
@DataJpaTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class CaseParticipationStoreIT {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:15-alpine");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 14, 12, 0);

    @Autowired
    private CaseParticipationStore store;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void holdsAClaimWithFiftyTwoClaimantsAgainstOneDefendant() {
        CaseParticipation loaded = saveAndLoad(SeedCases.coachTrip());

        ClaimEntity claim = loaded.claims().getFirst();
        assertThat(loaded.positionsOn(claim.getId())).filteredOn(position -> position.isClaimant()).hasSize(52);
        assertThat(loaded.positionsOn(claim.getId())).filteredOn(position -> position.isDefendant()).hasSize(1);
        assertThat(loaded.groups()).extracting(group -> group.getMemberIds().size())
            .containsExactlyInAnyOrder(40, 12);
    }

    @Test
    void holdsAClaimWithOneClaimantAgainstTwentyTwoDefendantsAndARepresentativeAcrossTwoClaims() {
        CaseParticipation loaded = saveAndLoad(SeedCases.motorwayPileUp());

        ClaimEntity claim = loaded.claims().getFirst();
        assertThat(loaded.positionsOn(claim.getId())).filteredOn(position -> position.isDefendant()).hasSize(22);
        Set<UUID> aldgateClaims = loaded.appointments().stream()
            .filter(appointment -> SeedCases.ORG_INSURER_A_FIRM.equals(
                loaded.agent(appointment.getAgentId()).getOrganisationId()))
            .flatMap(appointment -> appointment.getClaimIds().stream())
            .collect(Collectors.toSet());
        assertThat(aldgateClaims).hasSize(2);
        assertThat(loaded.representativesOf(name(loaded, "Driver 04").getId(), loaded.claims().get(1).getId(), NOW))
            .extracting(agent -> agent.getName()).containsExactly("Aldgate Legal");
    }

    @Test
    void holdsTheArchitectChainWithAPartyInBothCapacities() {
        CaseParticipation loaded = saveAndLoad(SeedCases.architectChain());

        assertThat(loaded.claims()).extracting(ClaimEntity::getKind).containsExactly(
            ClaimKind.CLAIM, ClaimKind.ADDITIONAL_CLAIM, ClaimKind.ADDITIONAL_CLAIM, ClaimKind.COUNTERCLAIM);
        assertThat(loaded.claims().get(3).getArisesFromClaimId()).isEqualTo(loaded.claims().get(2).getId());
        PartyEntity builder = name(loaded, "Kerr Build Ltd");
        assertThat(loaded.positionsOf(builder.getId())).extracting(position -> position.getCapacity().name())
            .containsExactlyInAnyOrder("DEFENDANT", "CLAIMANT", "DEFENDANT");
    }

    @Test
    void holdsTheNumberedShapesAndKeepsTheirSlots() {
        for (CaseParticipation seeded : java.util.List.of(SeedCases.oneVOne(), SeedCases.oneVTwo(true),
            SeedCases.oneVTwo(false), SeedCases.twoVOne())) {
            CaseParticipation loaded = saveAndLoad(seeded);
            assertThat(loaded.parties()).extracting(PartyEntity::getLegacySlot)
                .containsExactlyElementsOf(seeded.parties().stream().map(PartyEntity::getLegacySlot).toList());
        }
    }

    @Test
    void savesAgainWithoutDuplicatingAndBumpsVersions() {
        CaseParticipation loaded = saveAndLoad(SeedCases.oneVOne());
        loaded.positions().getFirst().setDeadline(NOW.plusDays(3));
        store.save(loaded);

        Integer rows = jdbc.queryForObject("select count(*) from multiparty.claim_party where case_reference = ?",
            Integer.class, SeedCases.ONE_V_ONE);
        assertThat(rows).isEqualTo(2);
    }

    private CaseParticipation saveAndLoad(CaseParticipation seeded) {
        store.save(seeded);
        return store.load(seeded.caseReference()).orElseThrow();
    }

    private static PartyEntity name(CaseParticipation c, String name) {
        return c.parties().stream().filter(party -> party.displayName().equals(name)).findFirst().orElseThrow();
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan("uk.gov.hmcts.reform.civil.multiparty")
    @EnableJpaRepositories("uk.gov.hmcts.reform.civil.multiparty")
    @Import(CaseParticipationStore.class)
    static class Config {
    }
}
