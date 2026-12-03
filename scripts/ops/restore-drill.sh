#!/usr/bin/env bash
# 在隔离库中恢复备份并核对 Flyway、在途订单、支付退款流水、Outbox 与库存，
# 输出可归档的恢复演练报告。只写 mall_restore_drill_* 库，拒绝恢复回生产库。
#
# 用法: scripts/ops/restore-drill.sh <备份文件.sql.gz> [隔离库名]
set -euo pipefail

CONTAINER="${MYSQL_CONTAINER:-shangcheng-mysql-1}"
ROOT_USER="${MYSQL_ROOT_USER:-root}"
ROOT_PASSWORD="${MYSQL_ROOT_PASSWORD:?需要设置 MYSQL_ROOT_PASSWORD}"
DUMP_FILE="${1:?用法: scripts/ops/restore-drill.sh <备份文件.sql.gz> [隔离库名]}"
SOURCE_DB="${MALL_DB_NAME:-mall}"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
DRILL_DB="${2:-mall_restore_drill_$(printf %s "$STAMP" | tr "A-Z" "a-z")}"
REPORT_DIR="${REPORT_DIR:-target/ops}"
REPORT="$REPORT_DIR/restore-drill-${STAMP}.md"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

[[ -f "$DUMP_FILE" ]] || { echo "备份文件不存在: $DUMP_FILE" >&2; exit 1; }
[[ "$DRILL_DB" =~ ^mall_restore_drill_[a-z0-9_]+$ ]] || {
    echo "隔离库名必须以 mall_restore_drill_ 开头: $DRILL_DB" >&2; exit 2; }
[[ "$DRILL_DB" != "$SOURCE_DB" ]] || { echo "拒绝恢复到源库 $SOURCE_DB" >&2; exit 2; }

# 不带库名执行，用于 CREATE/DROP
mysql_admin() {
    docker exec -e MYSQL_PWD="$ROOT_PASSWORD" "$CONTAINER" \
        mysql --user="$ROOT_USER" --batch --skip-column-names -e "$1"
}

# 指定库执行
mysql_db() {
    docker exec -e MYSQL_PWD="$ROOT_PASSWORD" "$CONTAINER" \
        mysql --user="$ROOT_USER" --batch --skip-column-names "$1" -e "$2"
}

mkdir -p "$REPORT_DIR"

echo "==> 备份校验和"
EXPECTED_SHA="$(shasum -a 256 "$DUMP_FILE" | awk '{print $1}')"
echo "    sha256=$EXPECTED_SHA"

echo "==> 重建隔离库 ${DRILL_DB}"
mysql_admin "DROP DATABASE IF EXISTS \`${DRILL_DB}\`; CREATE DATABASE \`${DRILL_DB}\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"

echo "==> 恢复备份"
RESTORE_START=$(date +%s)
gunzip -c "$DUMP_FILE" | docker exec -i -e MYSQL_PWD="$ROOT_PASSWORD" "$CONTAINER" \
    mysql --user="$ROOT_USER" "$DRILL_DB"
RESTORE_END=$(date +%s)
RESTORE_SECONDS=$((RESTORE_END - RESTORE_START))

METRICS_SQL="
SELECT 'flyway_applied', COUNT(*) FROM flyway_schema_history
UNION ALL SELECT 'flyway_failed', COALESCE(SUM(success = 0), 0) FROM flyway_schema_history
UNION ALL SELECT 'flyway_latest_rank', COALESCE(MAX(CAST(version AS UNSIGNED)), 0) FROM flyway_schema_history
UNION ALL SELECT 'order_total', COUNT(*) FROM trade_order
UNION ALL SELECT 'order_pending_payment', COUNT(*) FROM trade_order WHERE status = 'PENDING_PAYMENT'
UNION ALL SELECT 'order_paid_like', COUNT(*) FROM trade_order WHERE status IN ('PAID','SHIPPED','COMPLETED')
UNION ALL SELECT 'order_pay_amount_sum', COALESCE(SUM(pay_amount), 0) FROM trade_order
UNION ALL SELECT 'payment_total', COUNT(*) FROM payment_record
UNION ALL SELECT 'payment_amount_sum', COALESCE(SUM(amount), 0) FROM payment_record
UNION ALL SELECT 'refund_succeeded', COUNT(*) FROM refund_record WHERE status = 'SUCCEEDED'
UNION ALL SELECT 'refund_amount_sum', COALESCE(SUM(CASE WHEN status = 'SUCCEEDED' THEN amount ELSE 0 END), 0) FROM refund_record
UNION ALL SELECT 'outbox_pending', COUNT(*) FROM outbox_event WHERE status = 'PENDING'
UNION ALL SELECT 'outbox_total', COUNT(*) FROM outbox_event
UNION ALL SELECT 'inventory_available_sum', COALESCE(SUM(available_qty), 0) FROM sku_inventory
UNION ALL SELECT 'inventory_reserved_sum', COALESCE(SUM(reserved_qty), 0) FROM sku_inventory
UNION ALL SELECT 'dlq_open', COUNT(*) FROM mq_dead_letter_event WHERE status = 'OPEN';
"

mysql_db "$SOURCE_DB" "$METRICS_SQL" > "$TMP_DIR/source.tsv"
mysql_db "$DRILL_DB" "$METRICS_SQL" > "$TMP_DIR/drill.tsv"

lookup() {
    awk -F'\t' -v key="$2" '$1 == key { print $2; found = 1 } END { if (!found) print "n/a" }' "$1"
}

ORDERED_KEYS="flyway_applied flyway_failed flyway_latest_rank order_total order_pending_payment \
order_paid_like order_pay_amount_sum payment_total payment_amount_sum refund_succeeded \
refund_amount_sum outbox_pending outbox_total inventory_available_sum inventory_reserved_sum dlq_open"

MISMATCH=0
: > "$TMP_DIR/rows.md"
for key in $ORDERED_KEYS; do
    src="$(lookup "$TMP_DIR/source.tsv" "$key")"
    dst="$(lookup "$TMP_DIR/drill.tsv" "$key")"
    verdict="PASS"
    if [[ "$src" != "$dst" ]]; then
        verdict="**MISMATCH**"
        MISMATCH=1
    fi
    echo "| ${key} | ${src} | ${dst} | ${verdict} |" >> "$TMP_DIR/rows.md"
done

RECON_SQL="
SELECT CONCAT('refund_over_payment=', IF(COALESCE(SUM(CASE WHEN status='SUCCEEDED' THEN amount ELSE 0 END),0)
        > (SELECT COALESCE(SUM(amount),0) FROM payment_record), 'YES', 'NO')) FROM refund_record
UNION ALL SELECT CONCAT('paid_orders_without_payment=', COUNT(*)) FROM trade_order o
        WHERE o.status IN ('PAID','SHIPPED','COMPLETED')
          AND NOT EXISTS (SELECT 1 FROM payment_record p WHERE p.order_no = o.order_no)
UNION ALL SELECT CONCAT('outbox_pending_older_than_1h=', COUNT(*)) FROM outbox_event
        WHERE status = 'PENDING' AND deliver_at < DATE_SUB(NOW(3), INTERVAL 1 HOUR);
"
mysql_db "$DRILL_DB" "$RECON_SQL" > "$TMP_DIR/recon.tsv"

RECON_VIOLATION=0
if grep -q 'refund_over_payment=YES' "$TMP_DIR/recon.tsv"; then RECON_VIOLATION=1; fi
if ! grep -q 'paid_orders_without_payment=0' "$TMP_DIR/recon.tsv"; then RECON_VIOLATION=1; fi

BACKUP_CREATED="$(basename "$DUMP_FILE" | grep -oE '[0-9]{8}T[0-9]{6}Z' || true)"
if [[ -z "$BACKUP_CREATED" ]]; then
    BACKUP_CREATED="unknown"
    RPO_SECONDS="unknown"
else
    # python3 避开 BSD/GNU date 的参数差异
    BACKUP_EPOCH="$(python3 - "$BACKUP_CREATED" <<'PY'
import datetime, sys
stamp = sys.argv[1]
print(int(datetime.datetime.strptime(stamp, "%Y%m%dT%H%M%SZ")
          .replace(tzinfo=datetime.timezone.utc).timestamp()))
PY
)"
    RPO_SECONDS=$(( $(date -u +%s) - BACKUP_EPOCH ))
fi

STATUS="通过"
if [[ $MISMATCH -ne 0 || $RECON_VIOLATION -ne 0 ]]; then STATUS="未通过"; fi

{
    echo "# 备份恢复演练报告（${STAMP}）"
    echo
    echo "- 结论：**${STATUS}**"
    echo "- 备份文件：\`$(basename "$DUMP_FILE")\`"
    echo "- 备份 sha256：\`${EXPECTED_SHA}\`"
    echo "- 源库：\`${SOURCE_DB}\`，恢复库：\`${DRILL_DB}\`"
    echo "- 备份生成时间（UTC）：\`${BACKUP_CREATED}\`"
    echo "- 实际恢复耗时：**${RESTORE_SECONDS}s**"
    echo "- 数据可恢复时点距演练时刻：约 **${RPO_SECONDS}s**"
    echo
    echo "## 源库与恢复库逐项比对"
    echo
    echo "| 指标 | 源库 | 恢复库 | 结果 |"
    echo "| --- | --- | --- | --- |"
    cat "$TMP_DIR/rows.md"
    echo
    echo "## 恢复后业务一致性"
    echo
    echo '```'
    cat "$TMP_DIR/recon.tsv"
    echo '```'
    echo
    echo "## 说明"
    echo
    echo "- Flyway 记录随备份一并恢复，\`flyway_failed=0\` 表示恢复库中没有失败迁移。"
    echo "- \`order_pending_payment\` 是恢复时点的在途订单，回退后需继续走支付确认或关单。"
    echo "- \`outbox_pending\` 是尚未投递的事件，恢复后由投递器按 next_retry_at 继续补偿；"
    echo "  重复投递由消费组 + 事件 ID 唯一键去重，不产生重复扣减。"
    echo "- \`refund_over_payment=NO\` 与 \`paid_orders_without_payment=0\` 是对账底线。"
    echo "- 恢复耗时含建库与整库导入，不含业务预热与缓存重建。"
} > "$REPORT"

echo "==> 比对结果: $STATUS"
if [[ $MISMATCH -ne 0 ]]; then echo "    存在源库与恢复库不一致的指标，见报告"; fi
if [[ $RECON_VIOLATION -ne 0 ]]; then echo "    业务一致性检查未通过，见报告"; fi
echo "==> 报告: $REPORT"

if [[ "$STATUS" != "通过" ]]; then exit 3; fi
