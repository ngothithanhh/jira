#!/usr/bin/env bash
set -euo pipefail
# Xác nhận đích cố định và chỉ đọc trước mọi lần deploy; không dọn hay dừng app khác.
[[ "$(pwd -P)" == /opt/scrum ]] || { echo 'Expected /opt/scrum'; exit 1; }
[[ $(df -Pm /opt/scrum | awk 'NR==2 {print $4}') -ge 4096 ]] || { echo 'Not enough disk'; exit 1; }
available=$(awk '/MemAvailable:/ {print int($2/1024)}' /proc/meminfo)
echo "Memory available: ${available} MiB; shared-host constrained deployment"
[[ "$available" -ge 256 ]] || { echo 'Memory pressure: stop Scrum deploy'; exit 1; }
if ss -lnt '( sport = :13130 )' | tail -n +2 | grep -q .; then
  docker compose -p scrum-prod --env-file .env.production -f compose.production.yml ps --status running -q frontend | grep -q . || { echo 'Port occupied by another app'; exit 1; }
fi
