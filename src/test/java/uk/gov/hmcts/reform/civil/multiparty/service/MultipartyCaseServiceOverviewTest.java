package uk.gov.hmcts.reform.civil.multiparty.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.multiparty.access.AccessDeniedOnCaseException;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraphLoader;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraphStore;
import uk.gov.hmcts.reform.civil.multiparty.seed.SeedCases;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MultipartyCaseServiceOverviewTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 15, 10, 0);
    private static final long CASE = 1L;

    private final CaseGraphLoader loader = mock(CaseGraphLoader.class);
    private final MultipartyCaseService service = new MultipartyCaseService(loader, mock(CaseGraphStore.class));

    @BeforeEach
    void setUp() {
        when(loader.load(CASE)).thenReturn(SeedCases.constructionChainInProgress(CASE, NOW).graph());
    }

    @Test
    void shouldGiveTheCourtTheWholeCase() {
        assertThat(service.overview(CASE, CaseUser.courtUser("judge"), NOW).claims()).hasSize(4);
    }

    @Test
    void shouldRefuseASolicitorEvenOneWhoActsOnTheCase() {
        CaseUser solicitor = CaseUser.professional("solicitor", SeedCases.GROUP_FIRM);

        assertThat(service.view(CASE, solicitor, NOW).claims()).isNotEmpty();
        assertThatThrownBy(() -> service.overview(CASE, solicitor, NOW))
            .isInstanceOf(AccessDeniedOnCaseException.class);
    }

    @Test
    void shouldRefuseAParty() {
        assertThatThrownBy(() -> service.overview(CASE, CaseUser.person("idam-homeowner"), NOW))
            .isInstanceOf(AccessDeniedOnCaseException.class);
    }
}
