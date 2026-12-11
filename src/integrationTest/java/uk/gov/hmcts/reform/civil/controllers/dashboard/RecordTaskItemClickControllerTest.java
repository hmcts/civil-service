package uk.gov.hmcts.reform.civil.controllers.dashboard;

import jakarta.persistence.EntityManager;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Testcontainers;
import uk.gov.hmcts.reform.civil.BaseIntegrationTest;
import uk.gov.hmcts.reform.dashboard.entities.TaskListEntity;
import uk.gov.hmcts.reform.dashboard.repositories.TaskListRepository;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Sql("/scripts/dashboardNotifications/record_task_item_click.sql")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
// Scenario tests delete every task row from a second CI fork. Hold the insert in this
// transaction, and lock the table in the script, so that delete waits until this test rolls back.
@Transactional
public class RecordTaskItemClickControllerTest extends BaseIntegrationTest {

    private static final UUID TASK_ITEM_IDENTIFIER = UUID.fromString("8c2712da-47ce-4050-bbee-650134a7b9e7");
    private static final String END_POINT_URL = "/dashboard/taskList/{task-item-identifier}";

    @Autowired
    private TaskListRepository taskListRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    @SneakyThrows
    void shouldReturnOkWithTaskItemStatusChangedWhenTaskItemClickRecorded() {

        TaskListEntity taskListEntity = taskListRepository.findById(TASK_ITEM_IDENTIFIER).get();

        assertEquals(taskListEntity.getCurrentStatus(), 1);
        taskListEntity.setCurrentStatus(6);
        entityManager.detach(taskListEntity);

        doPut(BEARER_TOKEN, null, END_POINT_URL, TASK_ITEM_IDENTIFIER)
            .andExpect(status().isOk())
            .andExpect(content().json(toJson(taskListEntity)));
    }

}
