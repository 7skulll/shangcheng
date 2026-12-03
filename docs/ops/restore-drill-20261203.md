# 备份恢复演练报告（2026-12-03）

按 SC-017 要求，在隔离库完成一次从备份恢复的完整演练，核验 Flyway、在途订单、支付退款流水、Outbox 补偿与对账底线，记录实际耗时与可恢复数据时点。

## 结论

**通过**。源库与恢复库 16 项指标逐项一致，迁移记录完整，对账底线成立。

## 环境与输入

| 项目 | 值 |
| --- | --- |
| 中间件 | 本地 Compose：MySQL 8.4.8 / Redis 7.4.7 / RocketMQ 5.3.4 |
| 源库 | `mall_sc017_test`（已迁移至 V11，含一次真实下单链路产生的数据） |
| 备份文件 | `mall_sc017_test-20261203T030957Z.sql.gz`，57,704 字节 |
| 备份 sha256 | `e75c71e78987f851299731bdaf4c88cda7d85bdb79135138739500fa70e33fa2` |
| 恢复库 | `mall_restore_drill_20261203t031000z` |
| 备份时刻（UTC） | 2026-12-03T03:09:57Z |
| 演练时刻（UTC） | 2026-12-03T03:10:00Z |

## 结果

| 指标 | 源库 | 恢复库 | 结果 |
| --- | --- | --- | --- |
| flyway_applied | 9 | 9 | PASS |
| flyway_failed | 0 | 0 | PASS |
| flyway_latest_rank | 11 | 11 | PASS |
| order_total | 46 | 46 | PASS |
| order_pending_payment | 14 | 14 | PASS |
| order_paid_like | 24 | 24 | PASS |
| order_pay_amount_sum | 1,070,900 | 1,070,900 | PASS |
| payment_total | 24 | 24 | PASS |
| payment_amount_sum | 249,500 | 249,500 | PASS |
| refund_succeeded | 8 | 8 | PASS |
| refund_amount_sum | 180,000 | 180,000 | PASS |
| outbox_pending | 1 | 1 | PASS |
| outbox_total | 156 | 156 | PASS |
| inventory_available_sum | 149 | 149 | PASS |
| inventory_reserved_sum | 14 | 14 | PASS |
| dlq_open | 0 | 0 | PASS |

恢复后业务一致性：

```text
refund_over_payment=NO
paid_orders_without_payment=0
outbox_pending_older_than_1h=0
```

## 耗时与可恢复时点

- 恢复耗时：**< 1 秒**（建库 + 整库导入，不含业务预热与缓存重建）。
- 数据可恢复时点：备份时刻 `2026-12-03T03:09:57Z`，距离演练开始约 3 秒，即本次观测的 RPO 上限取决于备份频率，而非恢复能力。
- 恢复后未发现需人工修补的数据：14 笔在途订单可直接进入支付确认或关单流程，1 条未投递事件可在投递器恢复后自动补偿。

## 需要说明的两点

1. **数据量偏小，耗时不代表生产**。本次 46 单、24 笔支付，整库 56 KB，恢复在 1 秒内完成。生产库恢复时间主要由数据量与磁盘吞吐决定，发布前应使用接近生产规模的备份重跑一次，用实测值确定回退窗口（RTO 承诺）。
2. **演练覆盖的是「整库恢复」，不含时间点恢复（PITR）**。备份保留了 binlog 位点注释，但没有验证按时间点回放到某一笔交易之前的能力。若业务要求「误操作后精确回到某时刻」，需要额外演练 binlog 回放，这一项尚未覆盖。

## 复现方式

```bash
export MYSQL_ROOT_PASSWORD=***
export MALL_DB_NAME=mall_sc017_test

scripts/ops/backup-mysql.sh mall_sc017_test
scripts/ops/restore-drill.sh target/ops/backups/mall_sc017_test-<时间戳>.sql.gz
```

脚本在 `target/ops/restore-drill-<时间戳>.md` 生成同样格式的报告；比对不一致或对账底线不成立时以退出码 3 失败，可直接接入发布流水线。
