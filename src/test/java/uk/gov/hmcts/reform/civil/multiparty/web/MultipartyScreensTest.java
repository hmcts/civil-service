package uk.gov.hmcts.reform.civil.multiparty.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUserResolver;
import uk.gov.hmcts.reform.civil.multiparty.journey.MultipartyActions;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.model.SeedCases;
import uk.gov.hmcts.reform.civil.multiparty.state.PositionState;
import uk.gov.hmcts.reform.civil.multiparty.store.CaseParticipationStore;
import uk.gov.hmcts.reform.civil.service.Time;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The service-owned screens against the seeded cases (CFTD-112, CFTD-113). Each rendered page is also written to
 * {@code build/multiparty-screens/} so it can be opened in a browser for the walkthrough screenshots.
 */
class MultipartyScreensTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 14, 12, 0);
    private static final Path OUT = Path.of("build", "multiparty-screens");

    private final InMemoryStore store = new InMemoryStore();
    private final CaseUserResolver users = mock(CaseUserResolver.class);
    private final Time time = () -> NOW;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        SeedCases.all().forEach(store::save);
        MultipartyActions actions = new MultipartyActions(store, time);
        mvc = MockMvcBuilders.standaloneSetup(new MultipartyScreensController(store, users,
            new uk.gov.hmcts.reform.civil.multiparty.journey.ScreenSubmissions(actions, null, null, null, false), time)).build();
    }

    @Test
    void representativeSeesALargeCaseItsClaimsAndDivergenceAndOnlyTheirOwnClientsDetail() throws Exception {
        signIn(CaseUser.solicitor("aldgate", SeedCases.ORG_INSURER_A_FIRM));

        String page = page("/multiparty/cases/" + SeedCases.MOTORWAY_PILE_UP, "01-solicitor-overview-pile-up");

        assertThat(page).contains("You act for <strong>14</strong> parties", "Claims on this case",
            "Additional claim brought in claim 1", "Respond for 9 clients", "Parties (23, page 1 of 2)",
            "Response due", "Claimant to decide", "Proceeding", "Your client");
        assertThat(page("/multiparty/cases/" + SeedCases.MOTORWAY_PILE_UP + "?page=2",
            "02-solicitor-overview-pile-up-page-2")).contains("Driver 22");
    }

    @Test
    void anotherRepresentativeSeesOnlyTheOutlineOfAClaimTheyAreNotOn() throws Exception {
        signIn(CaseUser.solicitor("bramley", SeedCases.ORG_INSURER_B_FIRM));

        String page = page("/multiparty/cases/" + SeedCases.MOTORWAY_PILE_UP, "03-solicitor-overview-other-firm");

        assertThat(page).contains("You act for <strong>5</strong> parties",
            "You are not a party to this claim, so you can see who is on it but not their responses");
    }

    @Test
    void representativeRespondsForASubsetOfTheirClientsWithDifferentResponses() throws Exception {
        signIn(CaseUser.solicitor("aldgate", SeedCases.ORG_INSURER_A_FIRM));
        CaseParticipation c = store.load(SeedCases.MOTORWAY_PILE_UP).orElseThrow();
        page("/multiparty/cases/" + SeedCases.MOTORWAY_PILE_UP + "/claims/1/respond", "04-solicitor-respond-form");

        mvc.perform(post("/multiparty/cases/" + SeedCases.MOTORWAY_PILE_UP + "/claims/1/respond")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("defendant", id(c, "Driver 06"), id(c, "Driver 07"))
                .param("response-" + id(c, "Driver 06"), "FULL_DEFENCE")
                .param("response-" + id(c, "Driver 07"), "PART_ADMISSION")
                .param("amount-" + id(c, "Driver 07"), "750.00")
                .param("response-" + id(c, "Driver 08"), "FULL_ADMISSION"))
            .andExpect(status().isSeeOther())
            .andExpect(header().string("Location", org.hamcrest.Matchers.containsString("done=Responses")));

        CaseParticipation after = store.load(SeedCases.MOTORWAY_PILE_UP).orElseThrow();
        assertThat(state(after, "Driver 06")).isEqualTo(PositionState.AWAITING_CLAIMANT_DECISION);
        assertThat(state(after, "Driver 07")).isEqualTo(PositionState.AWAITING_CLAIMANT_DECISION);
        assertThat(state(after, "Driver 08")).as("not ticked").isEqualTo(PositionState.AWAITING_RESPONSE);
        page("/multiparty/cases/" + SeedCases.MOTORWAY_PILE_UP + "?mine=true&done=Responses%20filed",
            "05-solicitor-after-responding");
    }

    @Test
    void representativeCannotRespondForSomeoneElsesClient() throws Exception {
        signIn(CaseUser.solicitor("bramley", SeedCases.ORG_INSURER_B_FIRM));
        CaseParticipation c = store.load(SeedCases.MOTORWAY_PILE_UP).orElseThrow();

        MvcResult result = mvc.perform(post("/multiparty/cases/" + SeedCases.MOTORWAY_PILE_UP + "/claims/1/respond")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("defendant", id(c, "Driver 06"))
                .param("response-" + id(c, "Driver 06"), "FULL_DEFENCE"))
            .andExpect(status().isBadRequest())
            .andReturn();

        assertThat(result.getResponse().getContentAsString()).contains("You do not act for Driver 06 on claim 1");
        assertThat(state(store.load(SeedCases.MOTORWAY_PILE_UP).orElseThrow(), "Driver 06"))
            .isEqualTo(PositionState.AWAITING_RESPONSE);
    }

    @Test
    void theClaimantsRepresentativeDecidesOnEachDefendantSeparately() throws Exception {
        signIn(CaseUser.solicitor("cartwright", SeedCases.ORG_PILE_UP_CLAIMANT_FIRM));
        CaseParticipation c = store.load(SeedCases.MOTORWAY_PILE_UP).orElseThrow();

        String form = page("/multiparty/cases/" + SeedCases.MOTORWAY_PILE_UP + "/claims/1/decide",
            "06-solicitor-decide-form");
        assertThat(form).contains("Driver 04: full admission", "Accept admission");

        mvc.perform(post("/multiparty/cases/" + SeedCases.MOTORWAY_PILE_UP + "/claims/1/decide")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("claimant", id(c, "Morgan Hale"))
                .param("decision-" + id(c, "Driver 01"), "PROCEED")
                .param("decision-" + id(c, "Driver 02"), "NOT_PROCEED")
                .param("decision-" + id(c, "Driver 04"), "ACCEPT_ADMISSION"))
            .andExpect(status().isSeeOther());

        CaseParticipation after = store.load(SeedCases.MOTORWAY_PILE_UP).orElseThrow();
        assertThat(state(after, "Driver 01")).isEqualTo(PositionState.PROCEEDING);
        assertThat(state(after, "Driver 02")).isEqualTo(PositionState.ENDED);
        assertThat(state(after, "Driver 03")).isEqualTo(PositionState.AWAITING_CLAIMANT_DECISION);
        assertThat(state(after, "Driver 04")).isEqualTo(PositionState.PROCEEDING);
    }

    @Test
    void theArchitectChainShowsHowTheClaimsRelate() throws Exception {
        signIn(CaseUser.solicitor("brennan", SeedCases.ORG_BUILDER_FIRM));

        String page = page("/multiparty/cases/" + SeedCases.ARCHITECT_CHAIN, "07-solicitor-architect-chain");

        assertThat(page).contains("Priya Shah v Ashby Design Partnership", "Counterclaim brought in claim 3",
            "Kerr Build Ltd v Northern Brick Co", "Respond for 1 client");
    }

    @Test
    void citizenSeesOnlyWhereTheyStandAndTheSamePageServesEveryStep() throws Exception {
        signIn(CaseUser.citizen(SeedCases.CITIZEN_DEFENDANT_IDAM_ID));
        String home = "/multiparty/citizen/cases/" + SeedCases.MOTORWAY_PILE_UP;

        String before = page(home, "08-citizen-not-responded");
        assertThat(before).contains("Morgan Hale v you", "You need to respond by", "Respond to the claim",
            "There are 21 other defendants on this claim. What they do does not change what you need to do.");
        assertThat(before).doesNotContain("Driver 01", "Aldgate");
        page(home + "/claims/1/respond", "09-citizen-respond-form");

        Map<UUID, PositionState> othersBefore = otherStates(store.load(SeedCases.MOTORWAY_PILE_UP).orElseThrow());
        mvc.perform(post(home + "/claims/1/respond").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("response", ResponseType.PART_ADMISSION.name()).param("amount", "300"))
            .andExpect(status().isSeeOther());

        CaseParticipation after = store.load(SeedCases.MOTORWAY_PILE_UP).orElseThrow();
        assertThat(state(after, "Driver 22")).isEqualTo(PositionState.AWAITING_CLAIMANT_DECISION);
        assertThat(otherStates(after)).as("no other party's state moves").isEqualTo(othersBefore);
        String responded = page(home + "?done=You%20have%20responded%20to%20the%20claim", "10-citizen-responded");
        assertThat(responded).contains("You have responded to the claim", "You responded on", "part admission",
            "The claimant has until");
    }

    @Test
    void citizenWhoseCoDefendantRespondedDifferentlySeesTheSamePage() throws Exception {
        CaseParticipation c = store.load(SeedCases.MOTORWAY_PILE_UP).orElseThrow();
        // driver 21 has already admitted; driver 22 has not responded
        new MultipartyActions(store, time).respond(CaseUser.staff("staff"), c, null,
            new MultipartyActions.RespondRequest(c.claims().getFirst().getId(), List.of(
                new MultipartyActions.DefendantResponse(UUID.fromString(id(c, "Driver 21")),
                    ResponseType.FULL_ADMISSION, null))), NOW);
        store.save(c);
        signIn(CaseUser.citizen(SeedCases.CITIZEN_DEFENDANT_IDAM_ID));

        String page = page("/multiparty/citizen/cases/" + SeedCases.MOTORWAY_PILE_UP,
            "11-citizen-co-defendant-differs");

        assertThat(page).contains("You need to respond by", "Respond to the claim").doesNotContain("admission");
    }

    @Test
    void exuiSendsAnExternalEventToTheRightScreen() throws Exception {
        signIn(CaseUser.solicitor("aldgate", SeedCases.ORG_INSURER_A_FIRM));

        mvc.perform(get("/multiparty/cases/" + SeedCases.MOTORWAY_PILE_UP + "/event/ext:mpRespond")
                .param("expected_sub", "aldgate"))
            .andExpect(status().isSeeOther())
            .andExpect(header().string("Location",
                "/multiparty/cases/" + SeedCases.MOTORWAY_PILE_UP + "/claims/1/respond"));
        mvc.perform(get("/multiparty/cases/" + SeedCases.MOTORWAY_PILE_UP + "/event/ext:mpRespond")
                .param("expected_sub", "someone-else"))
            .andExpect(status().isForbidden());
    }

    private void signIn(CaseUser user) {
        when(users.current()).thenReturn(Optional.of(user));
        when(users.currentToken()).thenReturn(Optional.of("Bearer " + user.userId()));
    }

    private String page(String url, String name) throws Exception {
        String[] parts = url.split("\\?", 2);
        var request = get(parts[0]);
        if (parts.length > 1) {
            for (String pair : parts[1].split("&")) {
                String[] kv = pair.split("=", 2);
                request.param(kv[0], java.net.URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
            }
        }
        String html = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
        Files.createDirectories(OUT);
        Files.writeString(OUT.resolve(name + ".html"), html);
        return html;
    }

    private static String id(CaseParticipation c, String name) {
        return c.parties().stream().filter(party -> party.displayName().equals(name)).findFirst()
            .map(PartyEntity::getId).orElseThrow().toString();
    }

    private static PositionState state(CaseParticipation c, String name) {
        UUID party = UUID.fromString(id(c, name));
        return c.position(c.claims().getFirst().getId(), party).orElseThrow().getState();
    }

    private static Map<UUID, PositionState> otherStates(CaseParticipation c) {
        UUID me = UUID.fromString(id(c, "Driver 22"));
        return c.positions().stream().filter(position -> !position.getPartyId().equals(me))
            .collect(Collectors.toMap(ClaimPartyEntity::getId, ClaimPartyEntity::getState));
    }

    /** Keeps cases in memory: each load returns the saved objects, as the JPA store's managed entities would. */
    static final class InMemoryStore extends CaseParticipationStore {

        private final Map<Long, CaseParticipation> cases = new HashMap<>();

        InMemoryStore() {
            super(null, null, null, null, null, null, null, null);
        }

        @Override
        public Optional<CaseParticipation> load(long caseReference) {
            return Optional.ofNullable(cases.get(caseReference));
        }

        @Override
        public boolean exists(long caseReference) {
            return cases.containsKey(caseReference);
        }

        @Override
        public void save(CaseParticipation participation) {
            cases.put(participation.caseReference(), participation);
        }
    }
}
