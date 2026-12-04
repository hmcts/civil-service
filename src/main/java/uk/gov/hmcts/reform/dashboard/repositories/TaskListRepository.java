package uk.gov.hmcts.reform.dashboard.repositories;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.reform.dashboard.entities.TaskListEntity;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Every finder fetches {@code taskItemTemplate} in the same query. Without the entity graph Hibernate joins
 * the template only to filter on it, then loads each row's eager template with a separate select: about 18
 * extra selects per dashboard task list call in prod.
 */
@Transactional
@Repository
public interface TaskListRepository extends CrudRepository<TaskListEntity, UUID> {

    String TEMPLATE = "taskItemTemplate";

    @EntityGraph(attributePaths = TEMPLATE)
    List<TaskListEntity> findByReferenceAndTaskItemTemplateRole(String reference, String role);

    @EntityGraph(attributePaths = TEMPLATE)
    List<TaskListEntity> findByReferenceAndTaskItemTemplateRoleAndTaskItemTemplateTemplateName(
        String reference, String role, String templateName);

    @EntityGraph(attributePaths = TEMPLATE)
    List<TaskListEntity> findByReferenceAndTaskItemTemplateRoleAndCurrentStatusNotIn(
        String reference, String role, Collection<Integer> currentStatus);

    @EntityGraph(attributePaths = TEMPLATE)
    List<TaskListEntity> findByReferenceAndTaskItemTemplateRoleAndCurrentStatusNotInAndTaskItemTemplate_IdNotIn(
        String reference, String role, Collection<Integer> currentStatus, Collection<Long> templates);

    @EntityGraph(attributePaths = TEMPLATE)
    List<TaskListEntity> findByReferenceAndTaskItemTemplateRoleAndCurrentStatusNotInAndTaskItemTemplateTemplateNameIn(
        String reference, String role, Collection<Integer> currentStatus, Collection<String> templateNames);

    @EntityGraph(attributePaths = TEMPLATE)
    List<TaskListEntity> findByReferenceAndTaskItemTemplateRoleAndCurrentStatusNotInAndTaskItemTemplateTemplateNameNot(
        String reference, String role, Collection<Integer> currentStatus, String excludedTemplate);
}
