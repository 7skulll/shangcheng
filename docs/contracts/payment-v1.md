# 支付、关单与退款契约（v1 — SC-014 冻结）

适用于第五批单渠道接入。SC-014 已冻结端口接口、状态机与 V9 数据库标识，供 SC-015（沙箱适配）与 SC-016（账单对账）直接对接。与[结算契约](checkout-v1.md)、[售后契约](aftersale-v1.md)和[异步契约](async-governance-v1.md)配套。

## 1. 接口与数据归属

| 边界 | 冻结入口与约定 |
| --- | --- |
| 买家支付入口 | `POST /api/v1/orders/{orderNo}/payments`（发起或复用支付请求）、`GET /api/v1/orders/{orderNo}/payment`（查询并在 `PENDING`/`VERIFYING` 时主动向渠道查证）。校验订单归属，服务端金额与币种快照决定支付金额。 |
| 渠道适配端口 | `com.shangcheng.mall.payment.channel.PaymentChannelPort`（`channelCode`、`merchantId`、`productCode`、`createPayment`、`queryPayment`、`closePayment`、`createRefund`、`queryRefund`、`verifyCallback`），由 `PaymentChannelRegistry` 按渠道代码路由。所有方法严禁在数据库事务内调用。 |
| 渠道回调入口 | `POST /api/v1/payments/callbacks/{channel}`：事务外先验签并解析 `VerifiedChannelCallback`；再按 `payment_callback_event(channel, merchant_id, callback_event_id)` 去重；确认渠道/商户/金额/币种一致后提交交易确认。验签或字段不符无交易写入。 |
| 交易与补偿收口 | `PaymentTxService` 独占订单、支付、退款、库存、券和 Outbox 的原子写入；`PaymentOrchestrationService` 编排外部调用与本地确认；延时关单与定时扫描共用 `closeExpiredOrderWithChannelCheck`。 |

## 2. 冻结状态与流转语义

- **支付状态（`PaymentStatus`）**：`PENDING` → `VERIFYING`（超时/未知）→ 终态 `SUCCEEDED` / `CLOSED` / `FAILED`。
- **退款状态（`RefundRecordStatus`）**：`PENDING` → `VERIFYING`（渠道受理中或超时未知，订单保持 `REFUND_PENDING`）→ 终态 `SUCCEEDED`；`FAILED` 可复用原 `refund_no` 重试。向渠道提交前校验关联工单处于待退款；确认成功时按关联订单和售后单同步工单，与退款、库存和 Outbox 同事务提交。
- **关单结果（`OrderCloseOutcome` / `OrderCloseActionResult`）**：新增 `PENDING_VERIFICATION`。有渠道请求且结果未知或适配器不可用时保留待核实并保持库存预占与锁券，待渠道确认关闭后才在同一事务关闭订单并释放库存与券。无渠道支付单的本地关单在订单锁内重新核对支付流水。
- **零实付订单（`payAmount == 0`）**：`POST /api/v1/orders/{orderNo}/payments` 本地直接确认（`channel = ZERO_PAY`、`merchant_id = LOCAL_ZERO_PAY`、`product_code = ZERO_PAY`、`status = SUCCEEDED`），同事务完成库存确认、核销锁券与 `OrderPaid` Outbox，不调用外部渠道。
- **矛盾结果处置**：订单已 `CLOSED` 后收到已验证渠道成功回调，或金额/币种/商户不符时，通过独立事务（`REQUIRES_NEW`）写入 `payment_exception_record`（如 `PAID_AFTER_CLOSED`、`AMOUNT_MISMATCH`），不篡改已关闭订单或库存。

## 3. V9 冻结标识与数据库约束（供 SC-016 对账使用）

- `payment_record`：
  - 唯一请求号 `payment_no`（`uk_payment_record_no`）、单订单唯一 `order_no`（`uk_payment_record_order_no`）
  - 渠道归属与交易号 `channel`、`merchant_id`、`product_code`、`channel_trade_no`（`uk_payment_channel_trade_no(channel, merchant_id, channel_trade_no)`）
  - 补偿索引 `idx_payment_status_next_verify(status, next_verify_at)`；历史 `MOCK` 流水默认归属 `merchant_id = 'MOCK_MERCHANT'`、`product_code = 'MOCK'`。
- `refund_record`：
  - 唯一退款号 `refund_no`（`uk_refund_record_no`）、单售后单唯一 `aftersale_no`（`uk_refund_record_aftersale_no`）
  - 渠道关联 `channel`、`merchant_id`、`channel_refund_no`（`uk_refund_channel_refund_no(channel, merchant_id, channel_refund_no)`）
  - 补偿索引 `idx_refund_status_next_verify(status, next_verify_at)`。
- `payment_callback_event`：唯一去重键 `uk_payment_callback_dedup(channel, merchant_id, callback_event_id)`（不落敏感凭据或银行卡原文）。
- `payment_exception_record`：记录 `biz_type`、`order_no`、`biz_no`、`channel`、`merchant_id`、`channel_trade_no`、`reason_code`、`status`、`next_verify_at`。

## 4. 渠道环境隔离

`TEST_PAY` 仅在 `dev` 或 `test` profile 注册并作为这两个环境的默认值。其他环境由部署方显式配置 `mall.payment.default-channel` 并注册相应适配器。无可用默认渠道时，新的非零支付请求返回 `503 PAYMENT_CHANNEL_UNAVAILABLE`。已有请求的查询和重试按已持久化的渠道路由，零实付确认依旧在本地完成。

## 5. V10 对账与账单读入约定（SC-016）

- **账单读入端口**：`com.shangcheng.mall.reconciliation.bill.ChannelBillReaderPort`（`channelCode`、`fetchBill(merchantId, billDate, currency)`），由渠道适配层实现并注册到 `ChannelBillReaderRegistry`，严禁在数据库事务内调用。演示环境已由 `TestPaymentChannelBillReader`（仅 `dev`/`test` 生效，并纳入 `ReleaseSafetyGuard` 启动拦截）实现。
- **管理端接口**（均需 `ADMIN` 角色）：`/api/v1/admin/reconciliation/batches/import`、`/batches/fetch`、`/batches`、`/discrepancies`、`/discrepancies/{discrepancyNo}` 与 `/discrepancies/{discrepancyNo}/resolve`。
- **V10 表约束**：`reconciliation_batch` 以 `(channel, merchant_id, bill_date, currency)` 保证批次唯一；`reconciliation_discrepancy` 以 `(batch_id, dedup_key)` 保证重导无重复差异；`reconciliation_discrepancy_action` 记录所有处置及被拦截的非法自动补偿审计。
- **补偿边界**：仅精确同金额的 `STATUS_LAG` 允许执行 `COMPENSATE_PAYMENT` / `COMPENSATE_REFUND`，并统一收口至 `PaymentTxService`；其余歧义差异拒绝自动动账并进入人工处置。
