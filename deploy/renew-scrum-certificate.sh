#!/usr/bin/env bash
set -euo pipefail
# Certbot có thể gia hạn app khác; chỉ reload khi chứng chỉ riêng Scrum vừa được cập nhật.
if [[ "${RENEWED_LINEAGE:-}" == /etc/letsencrypt/live/scrum.vteach.site ]]; then
  /www/server/nginx/sbin/nginx -t
  /www/server/nginx/sbin/nginx -s reload
fi
