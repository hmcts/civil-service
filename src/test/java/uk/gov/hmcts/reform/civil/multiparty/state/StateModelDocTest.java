package uk.gov.hmcts.reform.civil.multiparty.state;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Keeps the committed state model document in step with the machines: every diagram in it is generated from the
 * transition tables, and the counts it quotes are the tables' own. A change to a machine fails this test until the
 * document is regenerated (the expected text is written to {@code build/multiparty-state-machines.md}).
 */
class StateModelDocTest {

    private static final Path DOC = Path.of("docs", "multiparty-poc", "state-model.md");

    static Map<String, Machine<?, ?, ?>> machines() {
        Map<String, Machine<?, ?, ?>> machines = new LinkedHashMap<>();
        machines.put("claim", ClaimMachine.MACHINE);
        machines.put("defendant", DefendantMachine.MACHINE);
        machines.put("claimant", ClaimantMachine.MACHINE);
        machines.put("stay", CrossCuttingMachines.STAY);
        machines.put("breathing-space", CrossCuttingMachines.BREATHING_SPACE);
        machines.put("online", CrossCuttingMachines.ONLINE);
        return machines;
    }

    static String generated() {
        StringBuilder out = new StringBuilder();
        int states = 0;
        int edges = 0;
        for (Map.Entry<String, Machine<?, ?, ?>> entry : machines().entrySet()) {
            Machine<?, ?, ?> machine = entry.getValue();
            states += machine.states().size();
            edges += machine.edgeCount();
            out.append("<!-- machine:").append(entry.getKey()).append(" states=").append(machine.states().size())
                .append(" transitions=").append(machine.edgeCount()).append(" -->\n```mermaid\n")
                .append(machine.toMermaid()).append("```\n\n");
        }
        out.append("<!-- totals states=").append(states).append(" transitions=").append(edges).append(" -->\n");
        return out.toString();
    }

    @Test
    void theDocumentCarriesTheGeneratedDiagramsAndCounts() throws IOException {
        String expected = generated();
        Files.createDirectories(Path.of("build"));
        Files.writeString(Path.of("build", "multiparty-state-machines.md"), expected);

        String doc = Files.readString(DOC);
        for (String block : expected.split("\n\n")) {
            assertThat(doc).as("docs/multiparty-poc/state-model.md is out of date; see build/"
                + "multiparty-state-machines.md").contains(block.strip());
        }
    }
}
