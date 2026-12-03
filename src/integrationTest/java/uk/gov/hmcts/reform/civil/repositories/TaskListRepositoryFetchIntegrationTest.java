package uk.gov.hmcts.reform.civil.repositories;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.test.context.jdbc.Sql;
import org.testcontainers.junit.jupiter.Testcontainers;
import uk.gov.hmcts.reform.civil.BaseIntegrationTest;
import uk.gov.hmcts.reform.dashboard.data.TaskList;
import uk.gov.hmcts.reform.dashboard.entities.TaskListEntity;
import uk.gov.hmcts.reform.dashboard.repositories.TaskListRepository;
import uk.gov.hmcts.reform.dashboard.services.TaskListService;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.AFTER_TEST_METHOD;

/**
 * Each task list row has its own template, so loading the templates one by one costs a select per row.
 * These tests count the statements Hibernate prepares to make sure the templates come back in the same query.
 */
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Sql("/scripts/dashboardNotifications/get_task_list_several_templates.sql")
@Sql(statements = {
    "DELETE FROM dbs.task_list WHERE reference = '1700000000000001'",
    "DELETE FROM dbs.task_item_template WHERE id IN (13001, 13002, 13003)"
}, executionPhase = AFTER_TEST_METHOD)
class TaskListRepositoryFetchIntegrationTest extends BaseIntegrationTest {

    private static final String REFERENCE = "1700000000000001";
    private static final String ROLE = "CLAIMANT";

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private TaskListRepository taskListRepository;

    @Autowired
    private TaskListService taskListService;

    private Statistics statistics;

    @BeforeEach
    void enableStatistics() {
        statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
    }

    @AfterEach
    void disableStatistics() {
        statistics.setStatisticsEnabled(false);
    }

    @Test
    void shouldLoadTheTaskListForTheDashboardInOneQuery() {
        List<TaskList> tasks = taskListService.getTaskList(REFERENCE, ROLE);

        assertThat(tasks).extracting(TaskList::getTaskNameEn)
            .containsExactly("task_two_en", "task_three_en", "task_one_en");
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
    }

    @Test
    void shouldFetchTemplatesInTheSameQueryForFiltersOnTemplateFields() {
        List<TaskListEntity> tasks = taskListRepository
            .findByReferenceAndTaskItemTemplateRoleAndCurrentStatusNotInAndTaskItemTemplateTemplateNameIn(
                REFERENCE, ROLE, List.of(99), List.of("Template.One", "Template.Three"));

        assertThat(tasks).extracting(t -> t.getTaskItemTemplate().getTemplateName())
            .containsExactlyInAnyOrder("Template.One", "Template.Three");
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
    }
}
