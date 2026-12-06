-- V3 của schema Flyway cũ bắt buộc trạng thái mặc định trên project.
-- Schema baseline hiện tại không có cột đó và không cần trigger.
DO $migration$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name = 'projects'
          AND column_name = 'default_issue_status_id'
          AND is_nullable = 'NO'
    ) THEN
        CREATE OR REPLACE FUNCTION public.fill_project_default_issue_status()
        RETURNS trigger
        LANGUAGE plpgsql
        AS $function$
        BEGIN
            -- Giữ quy tắc của V3 và của luồng tạo issue: TO_DO có ID nhỏ nhất.
            SELECT status_id INTO NEW.default_issue_status_id
            FROM public.issue_statuses
            WHERE status_category = 'TO_DO'
            ORDER BY status_id
            LIMIT 1;
            RETURN NEW;
        END;
        $function$;

        CREATE OR REPLACE TRIGGER fill_project_default_issue_status
        BEFORE INSERT ON public.projects
        FOR EACH ROW
        WHEN (NEW.default_issue_status_id IS NULL)
        EXECUTE FUNCTION public.fill_project_default_issue_status();
    END IF;
END;
$migration$;
