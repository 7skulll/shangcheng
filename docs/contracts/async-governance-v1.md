# 第四批异步业务与并发治理契约

本契约在[首批结算契约](checkout-v1.md)、[第二批交易与履约契约](checkout-v2.md)与[首版售后契约](aftersale-v1.md)基础上，定义业务事件、积分与通知异步消费、死信治理、入口限流与分布式锁约束。

## 1. 业务事件与 Outbox 语义

| 事件类型 | 触发事务 | 核心载荷字段 |
| --- | --- | --- |
| `OrderPaid` | `PaymentTxService` / `MockPaymentService` 支付确认同事务 | `eventId`、`orderNo`、`userId`、`payAmount`、`paidAt`、`occurredAt` |
| `OrderCompleted` | `OrderFulfillmentService` 确认收货同事务 | `eventId`、`orderNo`、`userId`、`payAmount`、`completedAt`、`occurredAt` |
| `OrderRefunded` | `OrderAftersaleTradeService` 退款成功同事务 | `eventId`、`orderNo`、`aftersaleNo`、`userId`、`refundAmount`、`refundedAt`、`occurredAt` |

- 所有事件必须拥有稳定且唯一的 `eventId`，随业务变更在同一本地数据库事务中写入 `outbox_event`，任一步失败整体回滚。
- 业务事件投递至 RocketMQ 普通消息 Topic（如 `mall_trade_events`），消息 Key 与属性携带 `eventId`、`eventType`、`orderNo`；Outbox 补发与死信重放必须沿用原 `eventId`。
- 延时关单 Topic（`mall_order_expiry_delay`）与原有 `OrderExpiryRequested` 语义保持不变。

## 2. 积分、通知与死信治理

- **积分模块**：
  - 独立消费组（如 `mall_points_group`）订阅 `OrderCompleted`（按 `payAmount / 100` 向下取整入账积分，至少为 0）与 `OrderRefunded`（扣回对应订单已入账的积分，若该订单尚未入账则记录扣回 0 分，迟到的签收事件记录入账 0 分，账户余额不得为负）。签收与退款消费在同一个积分账户锁下读取订单流水并更新余额。
  - 消费幂等以 `mq_consumed_event(consumer_group, event_id)` 唯一键与积分账户/流水更新同事务，事务提交后才 `ack`。
  - 买家可查询本人积分余额与明细，校验资源归属。
- **通知模块**：
  - 独立消费组（如 `mall_notification_group`）订阅 `OrderPaid`、`OrderCompleted`、`OrderRefunded`。
  - 外部通知渠道调用放在数据库事务外，按 `(event_id, channel)` 生成稳定 `request_no` 并在 `notification_log` 单独记录请求号、状态（`PENDING`/`SUCCEEDED`/`FAILED`）与失败原因；重试只针对未成功记录。
  - 消费者和管理端重放在同一个 MySQL 主库上以库名与 `request_no` 获取会话级互斥锁。锁覆盖读取投递状态、事务外调用通道、结果事务提交。等待锁超时可用原请求号重试。会话断开后锁由 MySQL 释放。
  - 通道使用 `request_no` 作为幂等键。发送已被渠道接收但本地结果未提交时，重试沿用原请求号，由真实渠道去重。
  - 开发与测试环境使用可注入故障的模拟通知通道，不连接真实短信/邮件服务商。
- **消费端限速与死信重放**：
  - 消费者按配置速率（每秒最大处理数 / 批大小）限速拉取或处理，防止积压回放压垮数据库。
  - 单条消息处理连续失败达到阈值后，落入 `mq_dead_letter_event`（记录原 `event_id`、`consumer_group`、`topic`、`payload`、失败次数、最后错误与状态 `OPEN`/`REPLAYED`）并 `ack` 原消息以防阻塞队列。
  - 管理端提供死信列表查询与单条/批量重放入口（校验 `ADMIN`），重放沿用原 `event_id` 重新投递或触发对应消费处理，成功后标记 `REPLAYED`。

## 3. Redis 滑动窗口限流与 Redisson 分布式锁

- **多维度滑动窗口限流**：
  - 使用 Redis Lua 脚本基于有序集合（ZSET）或原子滑动窗口计数实现，保证检查与计数原子性。
  - 首版保护核心写入口：`POST /api/v1/orders`（下单）、`POST /api/v1/coupons/campaigns/{campaignId}/claim`（领券）。
  - 至少支持用户维度（`userId`）、IP 维度与资源维度（如 `campaignId`）组合配置；超限返回 HTTP `429 Too Many Requests`、错误码 `RATE_LIMITED` 与 `Retry-After` 响应头，且不触达数据库。
  - 用户维度取认证上下文，未认证请求使用固定匿名桶。IP 维度取 Servlet 容器提供的远端地址，应用默认禁用转发头解析。经反向代理部署时，若需按终端 IP 限流，应由配置了可信代理的容器解析远端地址。
  - 下单在解析请求体前使用服务端固定的 `orders` 资源桶。领券按与控制器一致的数值转换将 `campaignId` 规范为十进制活动 ID。历史客户端可继续发送已有请求头，限流键只使用上述服务端来源。
  - 可通过配置开关与阈值参数在测试和压测环境灵活调整。
- **Redisson 分布式锁约束**：
  - 仅在压测验证存在明显锁等待收益的热点竞争点（如热点活动领券、单热点 SKU 下单）按需启用，支持开关降级。
  - 首版下单和领券 Redisson 锁默认关闭。三轮热点压测显示加锁消除了 InnoDB 行锁等待，同时降低吞吐、提高尾延迟。针对其他流量形态可通过 `mall.governance.lock.order-create-enabled` 和 `mall.governance.lock.coupon-claim-enabled` 单独验证开启效果。
  - **严格加锁边界**：锁获取与释放必须在数据库事务边界之外（外层 `tryLock` → 内层执行 `@Transactional` → 外层 `finally` 校验持有后 `unlock`），严禁在事务未提交前释放锁。
  - 获取锁超时返回明确冲突/限流错误；即使锁过期失效或关闭锁开关，MySQL 条件更新与唯一约束仍必须独立保证零超卖、零超发、零重复领券。
