package uk.gov.hmcts.reform.civil.multiparty.view;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.multiparty.access.AccessPolicy;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.seed.SeedCases;
import uk.gov.hmcts.reform.civil.multiparty.view.CourtOverview.PartyRow;
import uk.gov.hmcts.reform.civil.multiparty.view.CourtOverview.Standing;
import uk.gov.hmcts.reform.civil.multiparty.view.MultipartyView.ClaimView;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CourtOverviewBuilderTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 15, 10, 0);

    private final CourtOverview overview = overview();

    @Test
    void shouldShowEveryClaimAndPartyOnTheCase() {
        assertThat(overview.claims()).extracting(ClaimView::summary).containsExactly(
            "Defective extension", "Unpaid design fees", "Contribution for defective building work",
            "Defective bricks");
        assertThat(overview.parties()).extracting(PartyRow::name).containsExactly(
            "Helen Marsh", "Arc Design Ltd", "Stone Build Ltd", "Kiln Bricks Ltd");
        assertThat(overview.claims()).allSatisfy(
            claim -> assertThat(claim.lines()).allSatisfy(line -> assertThat(line.detail()).isTrue()));
    }

    @Test
    void shouldGiveEachPartysPlaceOnEachClaim() {
        assertThat(party("Arc Design Ltd").standings())
            .extracting(Standing::claimSequence, Standing::capacity)
            .containsExactly(tuple(1, "DEFENDANT"), tuple(2, "CLAIMANT"), tuple(3, "CLAIMANT"));
        assertThat(party("Helen Marsh").standings())
            .extracting(Standing::claimSequence, Standing::capacity)
            .containsExactly(tuple(1, "CLAIMANT"), tuple(2, "DEFENDANT"));
    }

    @Test
    void shouldNameAFirmOnlyOnTheClaimsItActsOn() {
        List<Standing> architect = party("Arc Design Ltd").standings();
        assertThat(architect.get(0).representedBy()).containsExactly("Group Action LLP");
        assertThat(architect.get(1).representedBy()).containsExactly("Group Action LLP");
        // The firm acts for the architect and the builder together, so not on the claim between them.
        assertThat(architect.get(2).representedBy()).isEmpty();
        assertThat(party("Helen Marsh").standings()).allSatisfy(s -> assertThat(s.representedBy()).isEmpty());
    }

    @Test
    void shouldCountOpenLinesAndPassedDeadlines() {
        assertThat(overview.totals().parties()).isEqualTo(4);
        assertThat(overview.totals().claims()).isEqualTo(4);
        assertThat(overview.totals().openLines()).isEqualTo(4);
        assertThat(overview.totals().endedLines()).isZero();
        // The contribution claim was served 35 days ago and has had no response.
        assertThat(overview.totals().deadlinesPassed()).isEqualTo(1);
        assertThat(overview.claims().get(0).state()).isEqualTo("DIRECTIONS");
    }

    private PartyRow party(String name) {
        return overview.parties().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow();
    }

    private static org.assertj.core.groups.Tuple tuple(Object... values) {
        return org.assertj.core.groups.Tuple.tuple(values);
    }

    private static CourtOverview overview() {
        CaseGraph graph = SeedCases.constructionChainInProgress(1L, NOW).graph();
        AccessPolicy policy = new AccessPolicy(graph, CaseUser.courtUser("judge"), NOW.toLocalDate());
        return new CourtOverviewBuilder(graph, policy, NOW).build();
    }
}
