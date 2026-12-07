#!/usr/bin/env bash
set -euo pipefail
# Chỉ nhập DB demo mới trong PostgreSQL riêng của Scrum, không ghi vào scrum_prod.
[[ $(pwd -P) == /opt/scrum ]] || { echo 'Expected /opt/scrum'; exit 1; }
compose=(docker compose -p scrum-prod --env-file .env.production -f compose.production.yml)
archive=/opt/scrum/backups/demo-v2.dump
[[ -f "$archive" && -f demo-v2/validate.sql ]] || { echo 'Missing demo artifact'; exit 1; }
exists=$("${compose[@]}" exec -T postgres psql -X -U scrum_owner -d postgres -Atc "SELECT count(*) FROM pg_database WHERE datname='scrum_demo_v2';")
[[ $exists == 0 ]] || { echo 'Target already exists; stop for inspection, never overwrite'; exit 1; }
"${compose[@]}" exec -T postgres createdb -U scrum_owner -O scrum_owner scrum_demo_v2
# Restore giữ FK/constraint bật. Nếu lỗi thì giữ DB dở để kiểm tra, chưa chuyển kết nối backend.
"${compose[@]}" exec -T postgres pg_restore --no-owner --no-privileges --exit-on-error -U scrum_owner -d scrum_demo_v2 < "$archive"
"${compose[@]}" exec -T postgres psql -X -v ON_ERROR_STOP=1 -U scrum_owner -d scrum_demo_v2 <<'SQL'
DO $$ BEGIN IF current_database()<>'scrum_demo_v2' THEN RAISE EXCEPTION 'Wrong database'; END IF; END $$;
REVOKE CONNECT ON DATABASE scrum_demo_v2 FROM PUBLIC;
GRANT CONNECT ON DATABASE scrum_demo_v2 TO scrum_app;
GRANT USAGE ON SCHEMA public TO scrum_app;
GRANT SELECT,INSERT,UPDATE,DELETE ON ALL TABLES IN SCHEMA public TO scrum_app;
GRANT USAGE,SELECT ON ALL SEQUENCES IN SCHEMA public TO scrum_app;
ALTER DEFAULT PRIVILEGES FOR ROLE scrum_owner IN SCHEMA public GRANT SELECT,INSERT,UPDATE,DELETE ON TABLES TO scrum_app;
ALTER DEFAULT PRIVILEGES FOR ROLE scrum_owner IN SCHEMA public GRANT USAGE,SELECT ON SEQUENCES TO scrum_app;
SQL
"${compose[@]}" exec -T postgres psql -X -v ON_ERROR_STOP=1 -U scrum_owner -d scrum_demo_v2 < demo-v2/validate.sql
echo 'PASS imported and validated new database; existing backend/database unchanged'
