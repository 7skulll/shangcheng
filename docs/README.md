# 商城项目文档索引

本目录收录商城项目的开发路线、分批计划、模块契约、任务交付记录与运维发布手册。

> 根入口：[项目 README](../README.md) ｜ [协作与一致性规范](../AGENTS.md) ｜ [开发总路线](roadmap.md)

---

## 1. 开发路线与阶段计划

| 文档 | 范围 | 状态 |
| --- | --- | --- |
| [roadmap.md](roadmap.md) | 总体架构、各阶段状态与里程碑汇总 | 已更新至最新基线 |
| [plan-01.md](plan-01.md) | 第一批：普通订单闭环（工程、商品、购物车、库存、模拟支付、延时关单） | 已完成 |
| [plan-02.md](plan-02.md) | 第二批：优惠券与履约（领券、锁券、核销/释放、地址快照、发货签收） | 已完成 |
| [plan-03.md](plan-03.md) | 第三批：售后、退款与评价（仅退款、退货退款、库存回补、明细评价） | 已完成 |
| [plan-04.md](plan-04.md) | 第四批：异步业务与并发治理（积分、通知、死信、限流、分布式锁、压测基线） | 已完成 |
| [plan-05.md](plan-05.md) | 第五批：支付接入与发布准备（渠道端口、演示闭环、账单对账、正式认证与发布治理） | 演示版全链路已完成 |

---

## 2. 接口与状态契约

修改接口、事件格式、表归属或状态语义时，须同步维护以下契约：

| 契约文档 | 覆盖范围 |
| --- | --- |
| [checkout-v1.md](contracts/checkout-v1.md) | 首批结算、商品/购物车、库存预占、下单幂等与超时关单事件 |
| [checkout-v2.md](contracts/checkout-v2.md) | 优惠券领取/锁券/核销/释放、地址快照与发货签收状态流转 |
| [aftersale-v1.md](contracts/aftersale-v1.md) | 仅退款/退货退款申请资格、事务锁顺序、退款幂等、库存回补与评价 |
| [async-governance-v1.md](contracts/async-governance-v1.md) | `OrderPaid`/`OrderCompleted`/`OrderRefunded` 事件、积分与通知幂等、死信与并发治理 |
| [payment-v1.md](contracts/payment-v1.md) | 支付渠道端口、回调验签与去重、待核实状态机、零实付订单与 V9 对账标识 |

---

## 3. 任务单总览（SC-001 ~ SC-020）

历史任务单按 [AGENTS.md](../AGENTS.md) 保留当时的协作与验证记录：

| 任务号 | 主题 | 批次 | 状态 |
| --- | --- | --- | --- |
| [SC-001](tasks/SC-001.md) | 工程基线（Java 21 / Spring Boot 3.5 / Compose / RocketMQ 探针） | 第一批 | 已完成 |
| [SC-002](tasks/SC-002.md) | 交易核心（库存、幂等下单、模拟支付、关单） | 第一批 | 已完成 |
| [SC-003](tasks/SC-003.md) | 商品、购物车与消息（Outbox / MQ 消费与关单触发） | 第一批 | 已完成 |
| [SC-004](tasks/SC-004.md) | 第一批联调与验收 | 第一批 | 已完成 |
| [SC-005](tasks/SC-005.md) | 优惠券核心与交易扩展 | 第二批 | 已完成 |
| [SC-006](tasks/SC-006.md) | 地址簿与发货履约 | 第二批 | 已完成 |
| [SC-007](tasks/SC-007.md) | 第二批联调与验收 | 第二批 | 已完成 |
| [SC-008](tasks/SC-008.md) | 售后交易占位、退款流水与库存回补 | 第三批 | 已完成 |
| [SC-009](tasks/SC-009.md) | 售后工单、退货验收与商品评价 | 第三批 | 已完成 |
| [SC-010](tasks/SC-010.md) | 第三批联调与验收 | 第三批 | 已完成 |
| [SC-011](tasks/SC-011.md) | 异步积分、通知与死信治理 | 第四批 | 已完成 |
| [SC-012](tasks/SC-012.md) | 入口限流、Redisson 锁与热点基线 | 第四批 | 已完成 |
| [SC-013](tasks/SC-013.md) | 第四批联调与压测验收 | 第四批 | 已完成 |
| [SC-014](tasks/SC-014.md) | 支付、关单与退款交易内核（V9） | 第五批 | 已完成 |
| [SC-015](tasks/SC-015.md) | 演示支付渠道闭环适配（`TEST_PAY` 收银台、回调、退款与账单读取） | 第五批 | 演示版已完成 |
| [SC-016](tasks/SC-016.md) | 账单对账与异常差异处置（V10） | 第五批 | 已完成 |
| [SC-017](tasks/SC-017.md) | 正式 JWT 认证、审计、发布隔离与备份恢复准备（V11） | 第五批 | 已完成 |
| [SC-018](tasks/SC-018.md) | 第五批集成验收、演示闭环与前端联调复验 | 第五批 | 演示版全链路通过 |
| [SC-019](tasks/SC-019.md) | 防止同一购物车条目版本重复下单（V12） | 稳定性加固 | 已合入并验收 |
| [SC-020](tasks/SC-020.md) | 隔离定时关单的单笔处理异常 | 稳定性加固 | 已合入并验收 |

> 后续演进：前端双端应用（`frontend/`，FE-0 ~ FE-3）与真实用户注册登录（V13 + Redis 会话）已合入 `main`，详见 [README.md](../README.md) 与 [roadmap.md](roadmap.md)。

---

## 4. 数据库迁移一览（Flyway V1 ~ V13）

迁移脚本位于 `src/main/resources/db/migration/`：

| 版本 | 脚本 | 核心内容 |
| --- | --- | --- |
| V1 | `V1__catalog_and_user.sql` | 商品、SKU 与基础用户表 `mall_user` |
| V2 | `V2__outbox_and_messaging.sql` | Outbox 事件表 `outbox_event` 与消息消费幂等表 `mq_consumed_event` |
| V3 | `V3__trade_core.sql` | 库存、库存流水、订单、订单明细与支付记录 |
| V4 | `V4__address_and_shipment.sql` | 用户地址簿与发货记录 |
| V5 | `V5__coupon_and_order_fulfillment.sql` | 优惠券活动、用户券、订单优惠/地址快照与履约字段 |
| V6 | `V6__aftersale_refund_core.sql` | 售后交易占位与退款流水核心表 |
| V7 | `V7__aftersale_and_review.sql` | 售后工单、退货物流与商品评价 |
| V8 | `V8__async_points_notification_dlq.sql` | 积分账户/流水、通知记录与消息死信表 |
| V9 | `V9__payment_channel_core.sql` | 支付渠道关联标识、回调去重与支付异常记录 |
| V10 | `V10__payment_reconciliation.sql` | 对账批次、差异与处置记录 |
| V11 | `V11__release_governance.sql` | 外部身份绑定 `user_identity_link` 与管理端操作审计 `admin_audit_log` |
| V12 | `V12__consume_cart_checkout_versions.sql` | 购物车条目版本防重消费表 `order_cart_consumption` 及历史回填 |
| V13 | `V13__user_password_auth.sql` | `mall_user` 新增 `password_hash`、`nickname` 字段支持密码登录 |

---

## 5. 运维与发布文档

| 文档 | 说明 |
| --- | --- |
| [release-runbook.md](ops/release-runbook.md) | `release` profile 配置、启动自检、JWT 认证边界、密钥轮换、审计、指标告警、备份恢复与回退流程 |
| [restore-drill-20261203.md](ops/restore-drill-20261203.md) | V11 隔离库备份恢复演练报告（16 项指标全通过） |
| [spring-boot-maintenance.md](ops/spring-boot-maintenance.md) | Spring Boot 3.5.16 维护状态与升级 4.x 的实测评估路径 |
| [scripts/ops/README.md](../scripts/ops/README.md) | `backup-mysql.sh` 与 `restore-drill.sh` 运维脚本使用说明 |
