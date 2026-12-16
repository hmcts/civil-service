package uk.gov.hmcts.reform.civil.multiparty;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import uk.gov.hmcts.reform.civil.BaseIntegrationTest;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The seed cases through the demo endpoints, as each persona. Each view is written to build/multiparty-demo so the
 * screen can be looked at without a running service.
 */
@TestPropertySource(properties = {"testing.support.enabled=true", "multiparty.demo.enabled=true"})
public class MultipartyDemoIntegrationTest extends BaseIntegrationTest {

    private static final String BASE = "/testing-support/multiparty";
    private static final long ONE_V_TWO = 1900000000000002L;
    private static final long MANY_DEFENDANTS = 1900000000000005L;
    private static final long CHAIN = 1900000000000006L;

    @Test
    @SneakyThrows
    void theSeedCasesAreSeenDifferentlyByEachPersona() {
        mockMvc.perform(post(BASE + "/seed")).andExpect(status().isOk());
        assertThat(mockMvc.perform(get(BASE)).andExpect(status().isOk())
                       .andReturn().getResponse().getContentAsString()).contains("Civil multiparty proof of concept");

        JsonNode tenant = view(MANY_DEFENDANTS, "tenant-4");
        JsonNode tenantLines = tenant.path("claims").get(0).path("lines");
        assertThat(tenantLines).hasSize(20);
        assertThat(tenantLines).filteredOn(l -> l.path("detail").asBoolean()).hasSize(1);
        assertThat(tenantLines).filteredOn(l -> !l.path("actions").isEmpty()).hasSize(1);

        JsonNode claimant = view(MANY_DEFENDANTS, "claimant-llp");
        assertThat(claimant.path("claims").get(0).path("lines"))
            .allSatisfy(l -> assertThat(l.path("actions").findValuesAsText("action"))
                .contains("REQUEST_DEFAULT_JUDGMENT"));

        assertThat(view(CHAIN, "homeowner").path("claims")).hasSize(2);
        assertThat(view(CHAIN, "court").path("claims")).hasSize(4);
        mockMvc.perform(get(BASE + "/cases/{ref}", CHAIN).param("as", "defence-a"))
            .andExpect(status().isNotFound());

        String lineA = lineId(view(ONE_V_TWO, "defence-a"), "Dale Joinery Ltd");
        String lineB = lineId(view(ONE_V_TWO, "defence-b"), "Fell Roofing Ltd");
        act(ONE_V_TWO, lineA, "defence-a", "{\"action\":\"RESPOND\",\"responseType\":\"FULL_DEFENCE\"}");
        act(ONE_V_TWO, lineB, "defence-b",
            "{\"action\":\"RESPOND\",\"responseType\":\"FULL_ADMISSION\",\"amountAdmitted\":24000}");
        view(ONE_V_TWO, "claimant-llp");
        view(ONE_V_TWO, "defence-a");
        act(ONE_V_TWO, lineB, "claimant-llp", "{\"action\":\"REQUEST_JUDGMENT_ON_ADMISSION\"}");
        act(ONE_V_TWO, lineA, "claimant-llp", "{\"action\":\"PROCEED\"}");
        JsonNode after = view(ONE_V_TWO, "court");
        assertThat(after.path("caseState").asText()).isEqualTo("JUDICIAL_REFERRAL");
        assertThat(after.path("claims").get(0).path("state").asText()).isEqualTo("DIRECTIONS");
    }

    /**
     * Records every persona's view of every seed case, then of the two-defendant case after each step of a
     * journey in which the defendants answer differently. Written to build/multiparty-demo/review.json so the
     * screens can be walked through from real responses without a running service.
     */
    @Test
    @SneakyThrows
    void recordsTheDivergentJourneyForReview() {
        mockMvc.perform(post(BASE + "/seed")).andExpect(status().isOk());
        JsonNode setup = objectMapper.readTree(mockMvc.perform(get(BASE + "/setup")).andExpect(status().isOk())
                                                   .andReturn().getResponse().getContentAsString());
        ObjectNode review = objectMapper.createObjectNode();
        review.set("setup", setup);
        ArrayNode steps = review.putArray("steps");

        ObjectNode seeded = step(steps, "As seeded", "Six cases, before anyone has done anything.");
        for (JsonNode demoCase : setup.path("cases")) {
            record(seeded, setup, demoCase.path("reference").asLong());
        }

        String lineA = lineId(view(ONE_V_TWO, "defence-a"), "Dale Joinery Ltd");
        String lineB = lineId(view(ONE_V_TWO, "defence-b"), "Fell Roofing Ltd");
        act(ONE_V_TWO, lineA, "defence-a", "{\"action\":\"RESPOND\",\"responseType\":\"FULL_DEFENCE\"}");
        record(step(steps, "Defence firm A defends for Dale Joinery",
                    "Only Dale Joinery's row moves. The claimant can answer it without waiting for Fell Roofing."),
               setup, ONE_V_TWO);
        act(ONE_V_TWO, lineB, "defence-b",
            "{\"action\":\"RESPOND\",\"responseType\":\"FULL_ADMISSION\",\"amountAdmitted\":24000}");
        record(step(steps, "Defence firm B admits in full for Fell Roofing",
                    "The defendants have answered differently. Today this case would go offline; here it stays."),
               setup, ONE_V_TWO);
        act(ONE_V_TWO, lineB, "claimant-llp", "{\"action\":\"REQUEST_JUDGMENT_ON_ADMISSION\"}");
        record(step(steps, "The claimant requests judgment on Fell Roofing's admission",
                    "Fell Roofing's row ends with judgment. Dale Joinery's row is untouched."),
               setup, ONE_V_TWO);
        act(ONE_V_TWO, lineA, "claimant-llp", "{\"action\":\"PROCEED\"}");
        record(step(steps, "The claimant proceeds against Dale Joinery",
                    "The defended row goes to a judge and the claim moves to directions."),
               setup, ONE_V_TWO);

        Files.writeString(Files.createDirectories(Path.of("build", "multiparty-demo")).resolve("review.json"),
                          objectMapper.writeValueAsString(review));
        assertThat(steps).hasSize(5);
    }

    private static ObjectNode step(ArrayNode steps, String title, String note) {
        ObjectNode step = steps.addObject();
        step.put("title", title);
        step.put("note", note);
        step.putObject("views");
        return step;
    }

    /** Stores what each persona gets for a case: the view, or the refusal. */
    @SneakyThrows
    private void record(ObjectNode step, JsonNode setup, long caseReference) {
        for (JsonNode persona : setup.path("personas")) {
            String id = persona.path("id").asText();
            var response = mockMvc.perform(get(BASE + "/cases/{ref}", caseReference).param("as", id))
                .andReturn().getResponse();
            ObjectNode entry = ((ObjectNode) step.path("views")).putObject(caseReference + "|" + id);
            entry.put("status", response.getStatus());
            entry.set("body", objectMapper.readTree(response.getContentAsString()));
        }
    }

    @SneakyThrows
    private JsonNode view(long caseReference, String persona) {
        String body = mockMvc.perform(get(BASE + "/cases/{ref}", caseReference).param("as", persona))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Path dir = Files.createDirectories(Path.of("build", "multiparty-demo"));
        int n = (int) Files.list(dir).count() + 1;
        Files.writeString(dir.resolve(String.format("%02d-%d-%s.json", n, caseReference, persona)), body);
        return objectMapper.readTree(body);
    }

    @SneakyThrows
    private void act(long caseReference, String lineId, String persona, String body) {
        mockMvc.perform(post(BASE + "/cases/{ref}/lines/{line}/actions", caseReference, lineId)
                            .param("as", persona).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk());
    }

    private static String lineId(JsonNode view, String defendant) {
        for (JsonNode line : view.path("claims").get(0).path("lines")) {
            if (line.path("defendant").path("name").asText().equals(defendant)) {
                return line.path("id").asText();
            }
        }
        throw new AssertionError("No line for " + defendant);
    }
}
