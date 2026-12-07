#!/usr/bin/env bash
set -Eeuo pipefail
[[ $(pwd -P) == /opt/scrum ]] || { echo 'Expected /opt/scrum'; exit 1; }
compose=(docker compose -p scrum-prod --env-file .env.production -f compose.production.yml)
site=/www/server/panel/vhost/nginx/scrum.vteach.site.conf
for file in demo-v2/before.env demo-v2/before.compose.yml demo-v2/before.nginx.conf demo-v2/compose.next.yml demo-v2/internal.cjs tools/credentials.local.json; do
 [[ -f $file ]] || { echo 'Missing reviewed backup or configuration'; exit 1; }
done
[[ $(grep -c '^APP_DB_NAME=scrum_demo_v2$' .env.production || true) == 0 ]] || { echo 'Already switched; inspect instead of replay'; exit 1; }
"${compose[@]}" exec -T postgres psql -X -v ON_ERROR_STOP=1 -U scrum_owner -d scrum_demo_v2 < demo-v2/validate.sql
# Chỉ mở site khi backend được xác nhận healthy; lỗi cutover tự thử quay kết nối về DB cũ.
healthy() {
 for i in $(seq 1 90); do
  id=$("${compose[@]}" ps -q backend)
  if [[ -n $id && $(docker inspect -f '{{.State.Health.Status}}' "$id") == healthy ]]; then return 0; fi
  sleep 2
 done
 return 1
}
open_site() { cp -p demo-v2/before.nginx.conf "$site"; nginx -t && nginx -s reload; }
rollback() {
 trap - ERR
 set +e
 echo 'Cutover failed; restoring only Scrum backend connection'
 # Restore/recreate lỗi thì giữ bảo trì; không dùng health của container DB mới để nhận nhầm rollback thành công.
 if ! cp -p demo-v2/before.env .env.production || ! cp -p demo-v2/before.compose.yml compose.production.yml; then
  echo 'Rollback configuration restore failed; Scrum maintenance retained'; exit 1
 fi
 if ! "${compose[@]}" up -d --no-deps backend; then
  echo 'Rollback backend recreation failed; Scrum maintenance retained'; exit 1
 fi
 if healthy && "${compose[@]}" exec -T backend bash -c '[[ "$DB_URL" == jdbc:postgresql://postgres:5432/scrum_prod ]]'; then
  open_site || echo 'Rollback Nginx validation/reload failed; inspect Scrum site before reopening'
 else echo 'Rollback backend/connection not confirmed; Scrum maintenance retained'; fi
 exit 1
}
trap rollback ERR
# Thay riêng proxy_pass của site Scrum bằng bảo trì; giữ chứng chỉ và các site khác.
python3 - <<'PY'
from pathlib import Path
p=Path('/www/server/panel/vhost/nginx/scrum.vteach.site.conf')
s=p.read_text(); needle='proxy_pass http://127.0.0.1:13130;'
assert s.count(needle)==1, 'Unexpected Scrum site layout'
p.write_text(s.replace(needle,'return 503;'))
PY
nginx -t
nginx -s reload
cp -p demo-v2/compose.next.yml compose.production.yml
# Chỉ đổi tên DB của backend; không sửa secret, PG init database hoặc dịch vụ khác.
python3 - <<'PY'
from pathlib import Path
p=Path('.env.production'); lines=p.read_text().splitlines()
lines=[x for x in lines if not x.startswith('APP_DB_NAME=')]
p.write_text('\n'.join(lines+['APP_DB_NAME=scrum_demo_v2'])+'\n'); p.chmod(0o600)
PY
"${compose[@]}" config --quiet
"${compose[@]}" up -d --no-deps backend
healthy
"${compose[@]}" exec -T backend bash -c '[[ "$DB_URL" == jdbc:postgresql://postgres:5432/scrum_demo_v2 ]]'
# Dùng tài khoản admin demo đã bảo toàn để kiểm DB qua API thật; không in credential hoặc token.
python3 - <<'PY'
import json,subprocess
from pathlib import Path
c=json.loads(Path('tools/credentials.local.json').read_text())
admin=next(u for u in c['users'] if u['userName']=='admin')
prefix='globalThis.demoAccount='+json.dumps({'email':admin['email'],'password':c['password']})+';\n'
subprocess.run(['docker','compose','-p','scrum-prod','--env-file','.env.production','-f','compose.production.yml',
 'exec','-T','frontend','node','-'],input=prefix+Path('demo-v2/internal.cjs').read_text(),text=True,check=True)
PY
open_site
trap - ERR
echo 'PASS Scrum backend healthy on scrum_demo_v2; original database retained'
