#!/usr/bin/env bash
# 备份单个商城数据库，附带校验和与迁移记录清单，供恢复演练与发布回退使用。
# 用法: scripts/ops/backup-mysql.sh [数据库名] [输出目录]
set -euo pipefail

CONTAINER="${MYSQL_CONTAINER:-shangcheng-mysql-1}"
DATABASE="${1:-${MALL_DB_NAME:-mall}}"
OUT_DIR="${2:-target/ops/backups}"
ROOT_USER="${MYSQL_ROOT_USER:-root}"
ROOT_PASSWORD="${MYSQL_ROOT_PASSWORD:?需要设置 MYSQL_ROOT_PASSWORD}"

mkdir -p "$OUT_DIR"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
DUMP_FILE="$OUT_DIR/${DATABASE}-${STAMP}.sql.gz"
MANIFEST="$OUT_DIR/${DATABASE}-${STAMP}.manifest.txt"

echo "==> 导出 ${DATABASE} 到 ${DUMP_FILE}"
# --single-transaction 保证 InnoDB 表一致性快照且不阻塞写入；
# --source-data=2 把 binlog 位点写入注释，便于按时间点恢复时定位起点。
# 刻意不加 --databases：导出文件里不含 CREATE DATABASE / USE，
# 恢复演练才能把同一份备份导入任意隔离库而不碰生产库。
docker exec -e MYSQL_PWD="$ROOT_PASSWORD" "$CONTAINER" \
    mysqldump --user="$ROOT_USER" \
    --single-transaction --quick --routines --triggers \
    --set-gtid-purged=OFF --source-data=2 \
    "$DATABASE" \
    | gzip -9 > "$DUMP_FILE"

CHECKSUM="$(shasum -a 256 "$DUMP_FILE" | awk '{print $1}')"
SIZE="$(wc -c < "$DUMP_FILE" | tr -d ' ')"

{
    echo "database=${DATABASE}"
    echo "container=${CONTAINER}"
    echo "created_at_utc=${STAMP}"
    echo "dump_file=$(basename "$DUMP_FILE")"
    echo "sha256=${CHECKSUM}"
    echo "size_bytes=${SIZE}"
    echo "git_commit=$(git rev-parse HEAD 2>/dev/null || echo unknown)"
    echo "git_branch=$(git rev-parse --abbrev-ref HEAD 2>/dev/null || echo unknown)"
    echo "--- flyway ---"
    docker exec -e MYSQL_PWD="$ROOT_PASSWORD" "$CONTAINER" \
        mysql --user="$ROOT_USER" --batch --skip-column-names \
        -e "SELECT CONCAT('applied=', COUNT(*), ' latest=', COALESCE(MAX(version),'none'), ' failed=', SUM(success=0)) FROM flyway_schema_history;" \
        "$DATABASE" 2>/dev/null || echo "flyway_schema_history 不可读"
    echo "--- row counts ---"
    docker exec -e MYSQL_PWD="$ROOT_PASSWORD" "$CONTAINER" \
        mysql --user="$ROOT_USER" --batch --skip-column-names -e "
            SELECT CONCAT('trade_order=', COUNT(*)) FROM trade_order
            UNION ALL SELECT CONCAT('payment_record=', COUNT(*)) FROM payment_record
            UNION ALL SELECT CONCAT('refund_record=', COUNT(*)) FROM refund_record
            UNION ALL SELECT CONCAT('outbox_event=', COUNT(*)) FROM outbox_event
            UNION ALL SELECT CONCAT('sku_inventory=', COUNT(*)) FROM sku_inventory;" \
        "$DATABASE" 2>/dev/null || echo "业务表不可读"
} > "$MANIFEST"

echo "==> 完成: $(basename "$DUMP_FILE") (${SIZE} bytes)"
echo "    sha256: ${CHECKSUM}"
echo "    清单:   ${MANIFEST}"
