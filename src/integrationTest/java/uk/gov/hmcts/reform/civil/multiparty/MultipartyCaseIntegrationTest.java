package uk.gov.hmcts.reform.civil.multiparty;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import uk.gov.hmcts.reform.authorisation.ServiceAuthorisationApi;
import uk.gov.hmcts.reform.civil.BaseIntegrationTest;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUserResolver;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraphLoader;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraphStore;
import uk.gov.hmcts.reform.civil.multiparty.seed.SeedCases;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The multiparty tables against a real database: a case is stored and loaded, its numbered fields are rebuilt for CCD,
 * and two solicitors on the same case get different views and can only act on their own line.
 */
@TestPropertySource(properties = {"civil.decentralised.enabled=true", "multiparty.enabled=true"})
public class MultipartyCaseIntegrationTest extends BaseIntegrationTest {

    private static final long ONE_V_TWO = 1700000000000101L;
    private static final long CHAIN = 1700000000000102L;
    private static final long FIFTY_V_ONE = 1700000000000103L;
    private static final LocalDateTime ISSUED = LocalDateTime.now().minusDays(5);
    private static final CaseUser SOLICITOR_A = CaseUser.professional("u-a", SeedCases.DEFENDANT_FIRM_A);
    private static final CaseUser SOLICITOR_B = CaseUser.professional("u-b", SeedCases.DEFENDANT_FIRM_B);
    private static final CaseUser CLAIMANT_SOLICITOR = CaseUser.professional("u-c", SeedCases.CLAIMANT_FIRM);

    @Autowired
    private CaseGraphStore store;
    @Autowired
    private CaseGraphLoader loader;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ServiceAuthorisationApi serviceAuthorisationApi;
    @MockitoBean
    private CaseUserResolver caseUserResolver;

    @BeforeEach
    void seed() {
        List.of(ONE_V_TWO, CHAIN, FIFTY_V_ONE).forEach(store::delete);
        store.save(SeedCases.oneVTwo(ONE_V_TWO, ISSUED).graph());
        store.save(SeedCases.constructionChain(CHAIN, ISSUED).graph());
        store.save(SeedCases.manyClaimants(FIFTY_V_ONE, 50, ISSUED).graph());
    }

    @Test
    void storesAndLoadsEveryShape() {
        CaseGraph chain = loader.load(CHAIN);
        assertThat(chain.claims()).hasSize(4);
        assertThat(chain.parties()).hasSize(4);
        assertThat(chain.lines()).hasSize(4);
        assertThat(chain.claimsInOrder().get(3).getOriginClaimId())
            .isEqualTo(chain.claimsInOrder().get(2).getId());

        CaseGraph fifty = loader.load(FIFTY_V_ONE);
        assertThat(fifty.lines()).hasSize(1);
        assertThat(fifty.claimantPartyIds(fifty.lines().getFirst())).hasSize(50);
    }

    @Test
    @SneakyThrows
    void ccdReadsTheNumberedFieldsRebuiltFromTheTables() {
        when(serviceAuthorisationApi.getServiceName(any())).thenReturn("ccd_data");
        jdbcTemplate.update("delete from ccd.case_data where reference = ?", ONE_V_TWO);
        jdbcTemplate.update(
            """
                insert into ccd.case_data (id, reference, security_classification, jurisdiction, case_type_id, state,
                                           data)
                values (101, ?, 'PUBLIC'::ccd.securityclassification, 'CIVIL', 'CIVIL', 'CASE_ISSUED', ?::jsonb)
                """,
            ONE_V_TWO, "{\"legacyCaseReference\": \"000MC101\", \"respondent1\": {\"companyName\": \"stale\"}}");

        String body = mockMvc.perform(get("/ccd-persistence/cases")
                                          .param("case-refs", String.valueOf(ONE_V_TWO))
                                          .header("Authorization", BEARER_TOKEN)
                                          .header("ServiceAuthorization", "s2s-token"))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();

        JsonNode data = objectMapper.readTree(body).get(0).path("case_details").path("case_data");
        assertThat(data.path("legacyCaseReference").asText()).isEqualTo("000MC101");
        assertThat(data.path("applicant1").path("companyName").asText()).isEqualTo("Northern Lettings Ltd");
        assertThat(data.path("respondent1").path("companyName").asText()).isEqualTo("Dale Joinery Ltd");
        assertThat(data.path("respondent2").path("companyName").asText()).isEqualTo("Fell Roofing Ltd");
        assertThat(data.path("addRespondent2").asText()).isEqualTo("Yes");
        assertThat(data.path("addApplicant2").asText()).isEqualTo("No");
        assertThat(data.path("respondent2ResponseDeadline").asText()).isNotEmpty();
    }

    @Test
    @SneakyThrows
    void twoSolicitorsOnOneCaseGetDifferentViewsAndDivergeOnline() {
        JsonNode asA = view(ONE_V_TWO, SOLICITOR_A);
        JsonNode lines = asA.path("claims").get(0).path("lines");
        JsonNode own = line(lines, "Dale Joinery Ltd");
        JsonNode other = line(lines, "Fell Roofing Ltd");
        assertThat(own.path("detail").asBoolean()).isTrue();
        assertThat(own.path("actions").findValuesAsText("action")).contains("RESPOND");
        assertThat(other.path("detail").asBoolean()).isFalse();
        assertThat(other.path("actions")).isEmpty();
        assertThat(other.path("defendant").has("details")).isFalse();

        // A cannot respond for B's client; the answer is the same as for a case that does not exist.
        act(ONE_V_TWO, other.path("id").asText(), SOLICITOR_A,
            "{\"action\": \"RESPOND\", \"responseType\": \"FULL_DEFENCE\"}", 404);

        act(ONE_V_TWO, own.path("id").asText(), SOLICITOR_A,
            "{\"action\": \"RESPOND\", \"responseType\": \"FULL_DEFENCE\"}", 200);
        act(ONE_V_TWO, other.path("id").asText(), SOLICITOR_B,
            "{\"action\": \"RESPOND\", \"responseType\": \"PART_ADMISSION\", \"amountAdmitted\": 9000}", 200);

        JsonNode asAAfter = view(ONE_V_TWO, SOLICITOR_A);
        JsonNode othersLine = line(asAAfter.path("claims").get(0).path("lines"), "Fell Roofing Ltd");
        assertThat(othersLine.path("state").asText()).isEqualTo("AWAITING_CLAIMANT");
        assertThat(othersLine.has("amountAdmitted")).isFalse();

        JsonNode asClaimant = view(ONE_V_TWO, CLAIMANT_SOLICITOR);
        JsonNode claimantsViewOfB = line(asClaimant.path("claims").get(0).path("lines"), "Fell Roofing Ltd");
        assertThat(claimantsViewOfB.path("amountAdmitted").asInt()).isEqualTo(9000);
        assertThat(claimantsViewOfB.path("actions").findValuesAsText("action"))
            .contains("PROCEED", "ACCEPT", "REQUEST_JUDGMENT_ON_ADMISSION");
        assertThat(asClaimant.path("caseState").asText()).isEqualTo("AWAITING_APPLICANT_INTENTION");
    }

    @Test
    @SneakyThrows
    void userWithNoStandingIsToldTheCaseIsNotFound() {
        when(caseUserResolver.resolve(any())).thenReturn(CaseUser.professional("u-x", "ORG-OTHER"));
        mockMvc.perform(get("/multiparty/cases/{ref}", ONE_V_TWO).header("Authorization", BEARER_TOKEN))
            .andExpect(status().isNotFound());
        mockMvc.perform(get("/multiparty/cases/{ref}", 1L).header("Authorization", BEARER_TOKEN))
            .andExpect(status().isNotFound());
    }

    @Test
    @SneakyThrows
    void firmSeesOnlyTheClaimsItIsEngagedOn() {
        JsonNode asGroupFirm = view(CHAIN, CaseUser.professional("u-g", SeedCases.GROUP_FIRM));
        assertThat(asGroupFirm.path("claims").findValuesAsText("summary"))
            .containsExactly("Defective extension", "Unpaid design fees");
        assertThat(asGroupFirm.path("actingFor")).extracting(JsonNode::asText)
            .containsExactlyInAnyOrder("Arc Design Ltd", "Stone Build Ltd");
    }

    @SneakyThrows
    private JsonNode view(long caseReference, CaseUser user) {
        when(caseUserResolver.resolve(any())).thenReturn(user);
        return objectMapper.readTree(
            mockMvc.perform(get("/multiparty/cases/{ref}", caseReference).header("Authorization", BEARER_TOKEN))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    @SneakyThrows
    private void act(long caseReference, String lineId, CaseUser user, String body, int expectedStatus) {
        when(caseUserResolver.resolve(any())).thenReturn(user);
        mockMvc.perform(post("/multiparty/cases/{ref}/lines/{line}/actions", caseReference, lineId)
                            .header("Authorization", BEARER_TOKEN)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
            .andExpect(status().is(expectedStatus));
    }

    private static JsonNode line(JsonNode lines, String defendantName) {
        for (JsonNode line : lines) {
            if (line.path("defendant").path("name").asText().equals(defendantName)) {
                return line;
            }
        }
        throw new AssertionError("No line for " + defendantName + " in " + lines);
    }
}
