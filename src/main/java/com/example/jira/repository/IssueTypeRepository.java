package com.example.jira.repository;

import com.example.jira.entity.IssueType;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IssueTypeRepository extends JpaRepository<IssueType, Integer> {
    /** Khởi động nhiều instance vẫn chỉ tạo một Task; giữ nguyên ID/tên đã có, kể cả khác hoa thường. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(value="INSERT INTO issue_types(type_name) SELECT 'Task' WHERE NOT EXISTS (SELECT 1 FROM issue_types WHERE lower(trim(type_name))='task') ON CONFLICT (type_name) DO NOTHING",nativeQuery=true)
    int ensureTask();
    boolean existsByTypeName(String name);
    boolean existsByTypeNameAndIssueTypeIdNot(String name,int id);
    // Service đã dọn liên kết legacy; bulk delete không cascade, FK DB chặn issue tham chiếu phát sinh đồng thời.
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("delete from IssueType t where t.issueTypeId=:id")
    int deleteCatalogRow(@org.springframework.data.repository.query.Param("id") int id);
}
