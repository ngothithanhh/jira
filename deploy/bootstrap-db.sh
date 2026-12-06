#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")"
[[ "$(pwd -P)" == /opt/scrum ]] || { echo 'Expected /opt/scrum'; exit 1; }
set -a
source ./.env.production
set +a
# Tạo đúng login của DB Scrum trước migration GRANT; chỉ truyền mật khẩu qua môi trường riêng.
# Role đã có được giữ nguyên, không tự thay mật khẩu hoặc can thiệp role của DB khác.
docker compose -p scrum-prod --env-file .env.production -f compose.production.yml exec -T -e SCRUM_APP_PASSWORD="$DB_PASSWORD" postgres psql -X -v ON_ERROR_STOP=1 -U scrum_owner -d scrum_prod <<'SQL'
DO $$ BEGIN IF current_database()<>'scrum_prod' OR current_user<>'scrum_owner' THEN RAISE EXCEPTION 'Wrong deploy database'; END IF; END $$;
\getenv app_password SCRUM_APP_PASSWORD
SELECT format('CREATE ROLE scrum_app LOGIN PASSWORD %L', :'app_password') WHERE NOT EXISTS(SELECT 1 FROM pg_roles WHERE rolname='scrum_app') \gexec
REVOKE CONNECT ON DATABASE scrum_prod FROM PUBLIC;
GRANT CONNECT ON DATABASE scrum_prod TO scrum_app;
SQL
