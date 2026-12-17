#!/usr/bin/env bash
# OCI PostgreSQL -> OpenSSL 암호화 -> Cloudflare R2 자동 백업 + 텔레그램 알림
# 권장 크론탭 등록 (매일 새벽 03:00 KST):
#   0 3 * * * /opt/msl/backend/scripts/backup-postgres-r2.sh >> /var/log/msl-backup.log 2>&1

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
source "${SCRIPT_DIR}/../.env"

TIMESTAMP="$(date +%Y%m%d_%H%M%S)"
BACKUP_FILE="/tmp/msl_pg_${TIMESTAMP}.sql.gz.enc"

notify_telegram() {
  local msg="$1"
  if [[ -n "${TELEGRAM_BOT_TOKEN:-}" && -n "${TELEGRAM_CHAT_ID:-}" ]]; then
    curl -sS -X POST "https://api.telegram.org/bot${TELEGRAM_BOT_TOKEN}/sendMessage"       -d "chat_id=${TELEGRAM_CHAT_ID}"       --data-urlencode "text=${msg}" >/dev/null || true
  fi
}

trap 'rm -f "${BACKUP_FILE}"; notify_telegram "🚨 [MSL DB Backup FAILED] ${TIMESTAMP} — OCI 백업 실패 확인 필요"' ERR

echo "[${TIMESTAMP}] Starting encrypted PostgreSQL backup..."
docker exec msl-postgres pg_dump -U "${POSTGRES_USER}" -d "${POSTGRES_DB}"   | gzip -9   | openssl enc -aes-256-cbc -pbkdf2 -salt -pass "pass:${BACKUP_ENCRYPTION_PASSPHRASE}" -out "${BACKUP_FILE}"

AWS_ACCESS_KEY_ID="${R2_ACCESS_KEY_ID}" AWS_SECRET_ACCESS_KEY="${R2_SECRET_ACCESS_KEY}" aws s3 cp "${BACKUP_FILE}" "s3://${R2_BUCKET}/postgres/msl_pg_${TIMESTAMP}.sql.gz.enc"   --endpoint-url "${R2_ENDPOINT}"

FILE_SIZE="$(du -h "${BACKUP_FILE}" | cut -f1)"
rm -f "${BACKUP_FILE}"

echo "[${TIMESTAMP}] Backup uploaded successfully (${FILE_SIZE})."
notify_telegram "✅ [MSL DB Backup OK] ${TIMESTAMP} (${FILE_SIZE}) -> Cloudflare R2"
