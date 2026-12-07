\set ON_ERROR_STOP on
-- Chỉ đọc bộ demo v2. Dừng trước khi đưa dữ liệu lên public nếu bất kỳ quan hệ/lịch sử nào sai.
-- Chỉ tạo bảng tạm lưu kết quả; ROLLBACK cuối lượt, không UPDATE/INSERT bảng nghiệp vụ.
BEGIN;
CREATE TEMP TABLE demo_checks AS
SELECT 'counts' AS name, (SELECT abs(count(*)-76) FROM issues)
 +(SELECT abs(count(*)-156) FROM issue_comments)
 +(SELECT abs(count(*)-16) FROM issue_attachments)
 +(SELECT abs(count(*)-10) FROM users WHERE enabled)
 +(SELECT abs(count(*)-2) FROM projects)
 +(SELECT abs(count(*)-2) FROM boards)
 +(SELECT abs(count(*)-8) FROM board_columns)
 +(SELECT abs(count(*)-5) FROM project_invitations) AS violations
UNION ALL SELECT 'issue_types', count(*) FROM
 (SELECT t.type_name,count(i.issue_id) n FROM issue_types t LEFT JOIN issues i USING(issue_type_id) GROUP BY t.type_name) x
 WHERE n<>CASE type_name WHEN 'Epic' THEN 6 WHEN 'Story' THEN 22 WHEN 'Task' THEN 32 WHEN 'Bug' THEN 16 ELSE -1 END
UNION ALL SELECT 'sprint_states',abs(count(*) FILTER(WHERE state='CLOSED')-4)+abs(count(*) FILTER(WHERE state='ACTIVE')-2)+abs(count(*) FILTER(WHERE state='FUTURE')-2) FROM sprints
UNION ALL SELECT 'parent_project_and_time',count(*) FROM issues i JOIN issues p ON p.issue_id=i.parent_issue_id
 WHERE i.project_id<>p.project_id OR i.created_at<=p.created_at
UNION ALL SELECT 'issue_time',count(*) FROM issues i JOIN projects p USING(project_id)
 WHERE i.created_at<p.created_at OR i.updated_at<i.created_at OR i.updated_at>'2026-12-07 23:59:59'
UNION ALL SELECT 'assignee_membership',count(*) FROM issues i LEFT JOIN project_members m ON m.project_id=i.project_id AND m.user_id=i.assignee_id
 WHERE i.assignee_id IS NOT NULL AND (m.user_id IS NULL OR m.assigned_at>i.created_at)
UNION ALL SELECT 'reporter_membership',count(*) FROM issues i LEFT JOIN project_members m ON m.project_id=i.project_id AND m.user_id=i.reporter_id
 WHERE m.user_id IS NULL OR m.assigned_at>i.created_at
UNION ALL SELECT 'comment_time_and_author',count(*) FROM issue_comments c JOIN issues i USING(issue_id)
 LEFT JOIN project_members m ON m.project_id=i.project_id AND m.user_id=c.user_id
 WHERE c.created_at<i.created_at OR c.updated_at<c.created_at OR (c.version=0 AND c.updated_at<>c.created_at)
 OR c.updated_at>'2026-12-07 23:59:59' OR m.user_id IS NULL OR c.created_at<m.assigned_at
UNION ALL SELECT 'attachment_content_and_time',count(*) FROM issue_attachments a JOIN issues i USING(issue_id)
 LEFT JOIN issue_attachment_contents c USING(attachment_id)
 LEFT JOIN project_members m ON m.project_id=i.project_id AND m.user_id=a.uploaded_by_user_id
 WHERE c.attachment_id IS NULL OR octet_length(c.content)<100 OR a.uploaded_at<i.created_at OR m.user_id IS NULL OR a.uploaded_at<m.assigned_at
UNION ALL SELECT 'transition_workflow_and_actor',count(*) FROM issue_transitions t JOIN issues i USING(issue_id)
 LEFT JOIN workflow_rules w ON w.from_status_id=t.from_status_id AND w.to_status_id=t.to_status_id
 LEFT JOIN project_members m ON m.project_id=i.project_id AND m.user_id=t.transition_by_user_id
 WHERE w.rule_id IS NULL OR m.user_id IS NULL OR t.transitioned_at<i.created_at OR t.transitioned_at<m.assigned_at
UNION ALL SELECT 'transition_sequence',count(*) FROM
 (SELECT *,lag(to_status_id) OVER(PARTITION BY issue_id ORDER BY transition_id) previous_status,
 lag(transitioned_at) OVER(PARTITION BY issue_id ORDER BY transition_id) previous_time FROM issue_transitions) t
 WHERE (previous_status IS NOT NULL AND from_status_id<>previous_status) OR transitioned_at<previous_time
UNION ALL SELECT 'last_transition_matches_issue',count(*) FROM issues i JOIN
 (SELECT DISTINCT ON(issue_id) issue_id,to_status_id FROM issue_transitions ORDER BY issue_id,transition_id DESC) t USING(issue_id) WHERE i.status_id<>t.to_status_id
UNION ALL SELECT 'sprint_link_project_time',count(*) FROM sprint_issues si JOIN issues i USING(issue_id) JOIN sprints s USING(sprint_id) LEFT JOIN sprint_metrics m USING(sprint_id)
 WHERE i.project_id<>s.project_id OR si.added_at<i.created_at OR si.added_at<s.created_at OR (s.state='CLOSED' AND si.added_at>m.finished_at)
UNION ALL SELECT 'multiple_open_sprints',count(*) FROM
 (SELECT issue_id FROM sprint_issues JOIN sprints USING(sprint_id) WHERE state<>'CLOSED' GROUP BY issue_id HAVING count(*)>1) x
UNION ALL SELECT 'multiple_active_sprints',count(*) FROM
 (SELECT project_id FROM sprints WHERE state='ACTIVE' GROUP BY project_id HAVING count(*)>1) x
UNION ALL SELECT 'metric_lifecycle',count(*) FROM sprints s LEFT JOIN sprint_metrics m USING(sprint_id)
 WHERE (s.state='FUTURE' AND m.metric_id IS NOT NULL) OR (s.state<>'FUTURE' AND m.metric_id IS NULL)
 OR (s.state='CLOSED' AND (m.finished_at IS NULL OR m.completed_points IS NULL OR m.finished_at<m.started_at))
 OR (s.state='ACTIVE' AND m.finished_at IS NOT NULL)
UNION ALL SELECT 'metric_point_bounds',count(*) FROM sprint_metric_points p JOIN sprint_metrics m USING(metric_id)
 WHERE p.recorded_at<m.started_at OR p.recorded_at>coalesce(m.finished_at,'2026-12-07 23:59:59')
 OR p.remaining_points>p.total_points OR p.remaining_points<0 OR p.remaining_count>p.issue_count OR p.invalid_estimate_count<>0
UNION ALL SELECT 'metric_event_order',count(*) FROM
 (SELECT *,lag(recorded_at)OVER(PARTITION BY metric_id ORDER BY point_id) previous FROM sprint_metric_points) p WHERE recorded_at<previous
UNION ALL SELECT 'metric_last_point',count(*) FROM sprint_metrics m JOIN
 (SELECT DISTINCT ON(metric_id) * FROM sprint_metric_points ORDER BY metric_id,point_id DESC) p USING(metric_id)
 WHERE m.last_total<>p.total_points OR m.last_remaining<>p.remaining_points OR m.last_count<>p.issue_count
UNION ALL SELECT 'board_project_and_status',count(*) FROM board_issues bi JOIN boards b USING(board_id) JOIN issues i USING(issue_id)
 LEFT JOIN board_columns c ON c.column_id=bi.column_id AND c.board_id=bi.board_id
 LEFT JOIN board_column_statuses bs ON bs.column_id=bi.column_id AND bs.status_id=i.status_id
 WHERE b.project_id<>i.project_id OR c.column_id IS NULL OR bs.status_id IS NULL
UNION ALL SELECT 'default_type',count(*) FROM
 (SELECT project_id FROM project_issue_types GROUP BY project_id HAVING count(*) FILTER(WHERE is_default)<>1) x
UNION ALL SELECT 'no_mail_or_registration_artifacts',
 (SELECT count(*) FROM mail_outbox)+(SELECT count(*) FROM registration_challenges)+(SELECT count(*) FROM email_verification_challenges)
UNION ALL SELECT 'bootstrap_admin_disabled',count(*) FROM users WHERE email='admin@jira.com' AND enabled
UNION ALL SELECT 'migration_ledger',abs(count(*)-16) FROM schema_migrations;
-- Snapshot kỳ vọng được tính từ phạm vi đã chốt; không tính commitment từ membership sau carryover.
INSERT INTO demo_checks
SELECT 'metric_expected_snapshots',count(*) FROM
 (VALUES ('SHOP',1,22,13,21,11),('SHOP',2,29,12,26,11),('SHOP',3,26,9,21,8),
 ('SHOP',4,31,10,NULL,NULL),('TEAM',1,13,6,16,7),('TEAM',2,12,7,NULL,NULL)) e(project_key,n,points,cnt,done,done_count)
 LEFT JOIN projects p USING(project_key) LEFT JOIN sprints s ON s.project_id=p.project_id AND s.sprint_name LIKE 'Sprint '||e.n||' ·%'
 LEFT JOIN sprint_metrics m USING(sprint_id)
 WHERE m.metric_id IS NULL OR (m.committed_points,m.committed_count,m.completed_points,m.completed_count) IS DISTINCT FROM (e.points::bigint,e.cnt::bigint,e.done::bigint,e.done_count::bigint)
UNION ALL SELECT 'metric_full_first_and_last',count(*) FROM sprint_metrics m
 LEFT JOIN LATERAL(SELECT * FROM sprint_metric_points WHERE metric_id=m.metric_id ORDER BY point_id LIMIT 1) first ON true
 LEFT JOIN LATERAL(SELECT * FROM sprint_metric_points WHERE metric_id=m.metric_id ORDER BY point_id DESC LIMIT 1) last ON true
 WHERE first.point_id IS NULL OR last.point_id IS NULL OR m.origin<>'START_EVENT'
 OR (first.recorded_at,first.total_points,first.issue_count) IS DISTINCT FROM(m.started_at,m.committed_points,m.committed_count)
 OR (last.total_points,last.remaining_points,last.issue_count,last.remaining_count,last.invalid_estimate_count)
 IS DISTINCT FROM(m.last_total,m.last_remaining,m.last_count,m.last_remaining_count,m.last_invalid_count)
UNION ALL SELECT 'active_totals',count(*) FROM
 (VALUES('SHOP',38,36,11,9),('TEAM',17,17,8,7)) e(project_key,total,remaining,cnt,remaining_cnt)
 JOIN projects p USING(project_key) JOIN sprints s ON s.project_id=p.project_id AND s.state='ACTIVE' LEFT JOIN sprint_metrics m USING(sprint_id)
 WHERE (m.last_total,m.last_remaining,m.last_count,m.last_remaining_count) IS DISTINCT FROM(e.total::bigint,e.remaining::bigint,e.cnt::bigint,e.remaining_cnt::bigint)
UNION ALL SELECT 'project_counts',count(*) FROM
 (VALUES('SHOP',52,3),('TEAM',24,1)) e(project_key,n,closed) LEFT JOIN projects p USING(project_key)
 WHERE p.project_id IS NULL OR (SELECT count(*) FROM issues i WHERE i.project_id=p.project_id)<>e.n
 OR (SELECT count(*) FROM sprints s WHERE s.project_id=p.project_id AND state='CLOSED')<>e.closed
 OR (SELECT count(*) FROM sprints s WHERE s.project_id=p.project_id AND state='ACTIVE')<>1
 OR (SELECT count(*) FROM sprints s WHERE s.project_id=p.project_id AND state='FUTURE')<>1
UNION ALL SELECT 'all_board_mappings_and_wip',count(*) FROM boards b CROSS JOIN issue_statuses st
 LEFT JOIN board_columns c ON c.board_id=b.board_id AND EXISTS(SELECT 1 FROM board_column_statuses bs WHERE bs.column_id=c.column_id AND bs.status_id=st.status_id)
 WHERE c.column_id IS NULL OR (st.status_name='Chờ kiểm thử' AND c.wip_limit IS DISTINCT FROM 2)
 OR (c.wip_limit>0 AND (SELECT count(*) FROM issues i WHERE i.project_id=b.project_id AND i.status_id IN(SELECT status_id FROM board_column_statuses WHERE column_id=c.column_id))>c.wip_limit)
UNION ALL SELECT 'invitation_states_and_identity',count(*) FROM project_invitations inv JOIN users u ON u.user_id=inv.invited_user_id
 LEFT JOIN project_members pm ON pm.project_id=inv.project_id AND pm.user_id=inv.accepted_user_id
 WHERE inv.email_normalized<>lower(trim(u.email)) OR (inv.state='ACCEPTED' AND (pm.user_id IS NULL OR pm.role_id<>inv.role_id))
 OR (SELECT count(*) FROM project_invitations x WHERE x.state=inv.state)<>1
UNION ALL SELECT 'invitation_audit_actor',count(*) FROM project_invitations inv LEFT JOIN audit_logs a
 ON a.project_id=inv.project_id AND a.action='INVITE_'||inv.state
 WHERE a.audit_id IS NULL OR a.user_id IS DISTINCT FROM CASE WHEN inv.state IN('ACCEPTED','DECLINED') THEN inv.invited_user_id WHEN inv.state='EXPIRED' THEN NULL ELSE inv.inviter_user_id END
UNION ALL SELECT 'pending_invitation_notification',count(*) FROM project_invitations inv LEFT JOIN notifications n ON n.invitation_id=inv.invitation_id
 WHERE inv.state='PENDING' AND (n.notification_id IS NULL OR n.user_id<>inv.invited_user_id OR n.actor_id<>inv.inviter_user_id);
SELECT json_agg(row_to_json(c)) AS checks FROM demo_checks c;
DO $$ BEGIN IF EXISTS(SELECT 1 FROM demo_checks WHERE violations<>0) THEN RAISE EXCEPTION 'Demo consistency checks failed'; END IF; END $$;
SELECT json_build_object('projects',(SELECT count(*) FROM projects),'issues',(SELECT count(*) FROM issues),
 'comments',(SELECT count(*) FROM issue_comments),'attachments',(SELECT count(*) FROM issue_attachments),
 'sprints',(SELECT count(*) FROM sprints),'audit',(SELECT count(*) FROM audit_logs),'notifications',(SELECT count(*) FROM notifications)) AS totals;
ROLLBACK;
