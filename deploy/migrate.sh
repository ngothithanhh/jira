#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")"
compose=(docker compose -p scrum-prod --env-file .env.production -f compose.production.yml)
# Chỉ chạy trong DB của stack Scrum; checksum và ledger commit cùng thay đổi schema.
batch=$(mktemp)
trap 'rm -f -- "$batch"' EXIT
{
  printf '%s\n' '\set ON_ERROR_STOP on'
  cat <<'SQL'
DO $$ BEGIN
 IF current_database()<>'scrum_prod' OR current_user<>'scrum_owner' THEN RAISE EXCEPTION 'Wrong deploy database'; END IF;
END $$;
SELECT pg_advisory_lock(hashtext('jira_schema_migrations'));
SELECT to_regclass('public.schema_migrations') IS NULL AS unmanaged \gset
\if :unmanaged
DO $$ BEGIN
 IF EXISTS(SELECT 1 FROM information_schema.tables WHERE table_schema='public' AND table_type='BASE TABLE') THEN
  RAISE EXCEPTION 'Nonempty unmanaged DB: stop and inspect';
 END IF;
END $$;
CREATE TABLE public.schema_migrations(name varchar(100) PRIMARY KEY,sha256 varchar(64) NOT NULL,applied_at timestamp NOT NULL DEFAULT current_timestamp);
\endif
SQL
  for file in migrations/*.sql; do
    name=$(basename -- "$file")
    [[ "$name" =~ ^[0-9]{3}_[a-z0-9_]+\.sql$ ]] || exit 1
    hash=$(sed 's/\r$//' "$file" | sha256sum | cut -d' ' -f1)
    printf "DO \$\$ BEGIN IF EXISTS(SELECT 1 FROM public.schema_migrations WHERE name='%s' AND sha256<>'%s') THEN RAISE EXCEPTION 'Migration checksum changed'; END IF; END \$\$;\n" "$name" "$hash"
    printf "SELECT NOT EXISTS(SELECT 1 FROM public.schema_migrations WHERE name='%s') AS pending \\gset\n" "$name"
    printf '%s\n' '\if :pending' 'BEGIN;'
    sed -e 's/\r$//' -e '/^[[:space:]]*\(BEGIN;\|COMMIT;\|\\restrict .*\|\\unrestrict .*\)[[:space:]]*$/d' "$file"
    printf "\nSET search_path TO public;\nINSERT INTO public.schema_migrations(name,sha256) VALUES('%s','%s');\nCOMMIT;\n" "$name" "$hash"
    printf '%s\n' '\endif'
  done
  cat <<'SQL'
GRANT CONNECT ON DATABASE scrum_prod TO scrum_app;
GRANT USAGE ON SCHEMA public TO scrum_app;
GRANT SELECT,INSERT,UPDATE,DELETE ON ALL TABLES IN SCHEMA public TO scrum_app;
GRANT USAGE,SELECT ON ALL SEQUENCES IN SCHEMA public TO scrum_app;
ALTER DEFAULT PRIVILEGES FOR ROLE scrum_owner IN SCHEMA public GRANT SELECT,INSERT,UPDATE,DELETE ON TABLES TO scrum_app;
ALTER DEFAULT PRIVILEGES FOR ROLE scrum_owner IN SCHEMA public GRANT USAGE,SELECT ON SEQUENCES TO scrum_app;
SELECT pg_advisory_unlock(hashtext('jira_schema_migrations'));
SQL
} > "$batch"
"${compose[@]}" exec -T postgres psql -X -U scrum_owner -d scrum_prod < "$batch"
