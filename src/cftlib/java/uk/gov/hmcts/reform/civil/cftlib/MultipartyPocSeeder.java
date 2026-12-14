package uk.gov.hmcts.reform.civil.cftlib;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.multiparty.access.UserOrganisations;
import uk.gov.hmcts.reform.civil.multiparty.model.AgentEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.AppointmentEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.Capacity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.SeedCases;
import uk.gov.hmcts.reform.civil.multiparty.state.CaseStateDeriver;
import uk.gov.hmcts.reform.civil.multiparty.store.CaseParticipationStore;
import uk.gov.hmcts.rse.ccd.lib.Database;
import uk.gov.hmcts.rse.ccd.lib.api.CFTLib;
import uk.gov.hmcts.rse.ccd.lib.api.IdamUser;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Seeds the CFTD-109 multiparty PoC into the local stack: a user for each firm in {@link SeedCases} (listed on the
 * IDAM simulator's login page under "Multiparty PoC"), a citizen defendant, and the seeded cases, written where a
 * decentralised case lives (CCD's pointer in data-store, the case in this service's database, and the multiparty
 * tables) and assigned to the firms through CCD case roles, which only admit them: the service's policy decides the
 * rest. It also stands in for PRD's user-to-organisation lookup for those firms, since cftlib's PRD stub gives every
 * user the same organisation.
 *
 * <p>Runs only under cftlib with {@code CIVIL_MULTIPARTY_POC=true} (see docs/multiparty-poc/README.md).
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "civil.multiparty-poc.seed", havingValue = "true")
public class MultipartyPocSeeder implements UserOrganisations {

    static final String LOGIN_LABEL = "Multiparty PoC";
    static final String CITIZEN_EMAIL = "mp.driver22@example.com";

    /** A firm's user. */
    record FirmUser(String email, String firm, String organisationId) {
    }

    static final List<FirmUser> FIRM_USERS = List.of(
        new FirmUser("mp.cartwright@example.com", "Cartwright Solicitors", SeedCases.ORG_PILE_UP_CLAIMANT_FIRM),
        new FirmUser("mp.aldgate@example.com", "Aldgate Legal", SeedCases.ORG_INSURER_A_FIRM),
        new FirmUser("mp.bramley@example.com", "Bramley & Co", SeedCases.ORG_INSURER_B_FIRM),
        new FirmUser("mp.hollis@example.com", "Hollis Legal", SeedCases.ORG_HOMEOWNER_FIRM),
        new FirmUser("mp.ashdown@example.com", "Ashdown Solicitors", SeedCases.ORG_ARCHITECT_FIRM),
        new FirmUser("mp.brennan@example.com", "Brennan LLP", SeedCases.ORG_BUILDER_FIRM),
        new FirmUser("mp.stowe@example.com", "Stowe & Partners", SeedCases.ORG_SUPPLIER_FIRM),
        new FirmUser("mp.pennine@example.com", "Pennine Law LLP", SeedCases.ORG_PASSENGERS_FIRM),
        new FirmUser("mp.harbour@example.com", "Harbour Solicitors", SeedCases.ORG_PASSENGERS_SECOND_FIRM),
        new FirmUser("mp.meridian@example.com", "Meridian Legal", SeedCases.ORG_HOLIDAY_CO_FIRM),
        new FirmUser("mp.claimant@example.com", "Claimant Firm", SeedCases.ORG_CLAIMANT_FIRM),
        new FirmUser("mp.defendant@example.com", "Defendant Firm", SeedCases.ORG_DEFENDANT_FIRM)
    );

    private final CaseParticipationStore store;
    private final JdbcTemplate civilDatabase;
    private final ObjectMapper mapper = new ObjectMapper();

    public MultipartyPocSeeder(CaseParticipationStore store, JdbcTemplate civilDatabase) {
        this.store = store;
        this.civilDatabase = civilDatabase;
    }

    @Override
    public Optional<String> organisationOf(String userId, String email) {
        return FIRM_USERS.stream()
            .filter(user -> user.email().equalsIgnoreCase(email))
            .map(FirmUser::organisationId)
            .findFirst();
    }

    public void seed(CFTLib lib) throws Exception {
        Map<String, String> userIds = new LinkedHashMap<>();
        for (FirmUser user : FIRM_USERS) {
            String[] names = user.firm().split(" ", 2);
            userIds.put(user.email(), createUser(lib, IdamUser.quickLogin(LOGIN_LABEL, names[0],
                names.length > 1 ? names[1] : "Solicitor", user.email(), CivilCftlibConfig.SOLICITOR)));
            lib.createProfile(user.email(), "CIVIL", "CIVIL", "CASE_ISSUED");
        }
        String citizenId = createUser(lib, IdamUser.quickLogin(LOGIN_LABEL, "Driver", "22", CITIZEN_EMAIL,
            "citizen"));

        for (CaseParticipation seeded : List.of(SeedCases.motorwayPileUp(), SeedCases.architectChain(),
            SeedCases.coachTrip(), SeedCases.oneVTwo(true))) {
            Optional<CaseParticipation> existing = store.load(seeded.caseReference());
            if (existing.isPresent()) {
                // a stack restarted on the same database: the case is there, so only re-grant its roles
                assignCaseRoles(lib, existing.get(), userIds, citizenId);
                log.info("Multiparty PoC case {} already seeded", seeded.caseReference());
                continue;
            }
            CaseParticipation c = seeded;
            c.parties().stream()
                .filter(party -> SeedCases.CITIZEN_DEFENDANT_IDAM_ID.equals(party.getIdamUserId()))
                .forEach(party -> party.setIdamUserId(citizenId));
            CaseState state = CaseStateDeriver.derive(c, null);
            long id = insertPointer(lib, c.caseReference());
            insertCase(id, c, state);
            store.save(c);
            assignCaseRoles(lib, c, userIds, citizenId);
            log.info("Seeded multiparty PoC case {} ({}) in {}", c.caseReference(), title(c), state);
        }
    }

    /** The simulator answers a repeat creation too, but if it does not, its ids are derived from the email. */
    private static String createUser(CFTLib lib, IdamUser user) {
        try {
            String id = lib.createIdamUser(user);
            if (id != null) {
                return id;
            }
        } catch (RuntimeException e) {
            log.info("Could not create {} ({}); assuming it exists", user.email(), e.getMessage());
        }
        return UUID.nameUUIDFromBytes(user.email().getBytes(StandardCharsets.UTF_8)).toString();
    }

    /** CCD's pointer, as data-store writes it for a decentralised case: no data or state, only what routes requests. */
    private static long insertPointer(CFTLib lib, long reference) throws Exception {
        try (Connection connection = lib.getConnection(Database.Datastore)) {
            var existing = connection.prepareStatement("select id from case_data where reference = ?");
            existing.setLong(1, reference);
            try (ResultSet rows = existing.executeQuery()) {
                if (rows.next()) {
                    return rows.getLong(1);
                }
            }
            var insert = connection.prepareStatement(
                "insert into case_data (reference, jurisdiction, case_type_id, state, data, data_classification,"
                    + " security_classification, created_date, resolved_ttl)"
                    + " values (?, 'CIVIL', 'CIVIL', '', '{}'::jsonb, '{}'::jsonb, 'RESTRICTED', now(),"
                    + " current_date + 365) returning id");
            insert.setLong(1, reference);
            try (ResultSet ids = insert.executeQuery()) {
                ids.next();
                return ids.getLong(1);
            }
        }
    }

    /** The case blob: just enough for CCD's lists and headers. The parties live in the multiparty tables. */
    private void insertCase(long id, CaseParticipation c, CaseState state) throws JsonProcessingException {
        ClaimEntity main = c.mainClaims().getFirst();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("CaseAccessCategory", main.getCategory() == ClaimCategory.SPECIFIED ? "SPEC_CLAIM" : "UNSPEC_CLAIM");
        data.put("caseNameHmctsInternal", title(c));
        data.put("caseNamePublic", title(c));
        data.put("legacyCaseReference", "000MP" + String.valueOf(c.caseReference()).substring(13));
        data.put("submittedDate", "2026-12-01T10:00:00");
        data.put("issueDate", "2026-12-01");
        civilDatabase.update(
            "insert into ccd.case_data (id, reference, jurisdiction, case_type_id, state, data,"
                + " security_classification, created_date, last_modified, last_state_modified_date)"
                + " values (?, ?, 'CIVIL', 'CIVIL', ?, ?::jsonb, 'PUBLIC', now(), now(), now())",
            id, c.caseReference(), state.name(), mapper.writeValueAsString(data));
    }

    /**
     * Admits each firm's user with the generic case role for the side it acts on (both, for a firm acting for a
     * claimant on one claim and a defendant on another), and the citizen as a defendant. The roles are written to AM
     * directly, as data-store's case-users endpoint would write them; that endpoint needs data-store's own IDAM system
     * user, which the local stack does not set up.
     */
    private void assignCaseRoles(CFTLib lib, CaseParticipation c, Map<String, String> userIds, String citizenId)
        throws JsonProcessingException {
        String reference = String.valueOf(c.caseReference());
        List<Map<String, Object>> users = new java.util.ArrayList<>();
        for (FirmUser user : FIRM_USERS) {
            Set<Capacity> sides = EnumSet.noneOf(Capacity.class);
            for (AppointmentEntity appointment : c.appointments()) {
                AgentEntity agent = c.agent(appointment.getAgentId());
                if (!agent.isRepresentative() || !user.organisationId().equals(agent.getOrganisationId())) {
                    continue;
                }
                Set<UUID> covered = c.partiesCoveredBy(appointment);
                sides.addAll(c.positions().stream()
                    .filter(position -> covered.contains(position.getPartyId()))
                    .map(ClaimPartyEntity::getCapacity)
                    .collect(Collectors.toSet()));
            }
            List<Map<String, Object>> roles = new java.util.ArrayList<>();
            if (sides.contains(Capacity.CLAIMANT)) {
                roles.add(caseRole(reference, "[APPLICANTSOLICITORONE]", "PROFESSIONAL"));
            }
            if (sides.contains(Capacity.DEFENDANT)) {
                roles.add(caseRole(reference, "[RESPONDENTSOLICITORONE]", "PROFESSIONAL"));
            }
            if (!roles.isEmpty()) {
                users.add(Map.of("id", userIds.get(user.email()), "overrideAll", false, "roleAssignments", roles));
            }
        }
        if (c.parties().stream().anyMatch(party -> citizenId.equals(party.getIdamUserId()))) {
            users.add(Map.of("id", citizenId, "overrideAll", false,
                "roleAssignments", List.of(caseRole(reference, "[DEFENDANT]", "CITIZEN"))));
        }
        if (!users.isEmpty()) {
            lib.configureRoleAssignments(mapper.writeValueAsString(users));
        }
    }

    private static Map<String, Object> caseRole(String reference, String role, String category) {
        return Map.of(
            "roleType", "CASE",
            "roleName", role,
            "grantType", "SPECIFIC",
            "roleCategory", category,
            "classification", "RESTRICTED",
            "readOnly", false,
            "attributes", Map.of("jurisdiction", "CIVIL", "caseType", "CIVIL", "caseId", reference),
            "authorisations", List.of()
        );
    }

    private static String title(CaseParticipation c) {
        ClaimEntity main = c.mainClaims().getFirst();
        return side(c, main, Capacity.CLAIMANT) + " v " + side(c, main, Capacity.DEFENDANT);
    }

    private static String side(CaseParticipation c, ClaimEntity claim, Capacity capacity) {
        List<String> names = c.positionsOn(claim.getId(), capacity).stream()
            .map(position -> c.party(position.getPartyId()).displayName())
            .toList();
        return names.size() <= 2 ? String.join(" and ", names)
            : names.getFirst() + " and " + (names.size() - 1) + " others";
    }
}
