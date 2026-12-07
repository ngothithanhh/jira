package com.example.jira.repository;
import com.example.jira.entity.ProjectWorkflowRule;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;

public interface ProjectWorkflowRuleRepository extends JpaRepository<ProjectWorkflowRule,Integer> {
    @EntityGraph(attributePaths={"fromStatus","toStatus"})
    List<ProjectWorkflowRule> findByProject_ProjectIdOrderByRuleId(int projectId);
    Optional<ProjectWorkflowRule> findByRuleIdAndProject_ProjectId(int ruleId,int projectId);
    boolean existsByProject_ProjectIdAndFromStatus_StatusIdAndToStatus_StatusId(int projectId,int from,int to);
    boolean existsByFromStatus_StatusIdOrToStatus_StatusId(int from,int to);
    @EntityGraph(attributePaths="toStatus")
    List<ProjectWorkflowRule> findByProject_ProjectIdAndFromStatus_StatusIdOrderByRuleId(int projectId,int from);

    /** Chụp bộ mẫu trong một câu INSERT SELECT, cùng transaction tạo project; không gọi lại khi project đã tồn tại. */
    @Modifying @Query(value="INSERT INTO project_workflow_rules(project_id,from_status_id,to_status_id) SELECT :projectId,from_status_id,to_status_id FROM workflow_rules",nativeQuery=true)
    int copyTemplate(@Param("projectId") int projectId);
}
