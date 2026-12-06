# 发布运行手册

SC-017 交付的发布配置、认证边界、审计、健康基线与恢复演练说明。适用于以 `release` profile 部署的待发布版本。

## 1. 发布配置

```bash
SPRING_PROFILES_ACTIVE=release java -jar mall.jar
```

`release` 与 `dev` 的差异：

| 项目 | dev | release |
| --- | --- | --- |
| 认证 | 账号密码会话（`/api/v1/auth/**` + Redis）与开发内存令牌（`/api/v1/dev/auth/token`） | JWT 验签（`mall.auth.mode=jwt`），`/api/v1/auth/**` 与 `/api/v1/dev/**` 均不装配 |
| 模拟支付 | `POST /api/v1/dev/orders/{orderNo}/mock-pay` | 不装配 `MockPaymentService` |
| 模拟退款 / 库存初始化 | `/api/v1/dev/aftersales/**`、`/api/v1/dev/inventory/**` | 不装配 |
| 健康详情 | `show-details: always` | `never` |
| 指标端点 | 仅 `health` | `health`、`info`、`prometheus` |
| 错误响应 | 含异常信息 | 不含 message / stacktrace / binding errors |
| 转发头 | 不信任 | `server.forward-headers-strategy: none`，审计使用实际连接来源 |

必需环境变量：

| 变量 | 说明 |
| --- | --- |
| `MALL_DB_URL` / `MALL_DB_USERNAME` / `MALL_DB_PASSWORD` | 数据库，密码由密钥管理系统注入，不写入镜像 |
| `MALL_REDIS_HOST` / `MALL_REDIS_PORT` | Redis |
| `MALL_ROCKETMQ_ENDPOINT` | RocketMQ gRPC 代理地址 |
| `MALL_AUTH_ISSUER` | 令牌 iss，必须与身份服务完全一致 |
| `MALL_AUTH_KEY_KID` | 验签密钥标识 |
| `MALL_AUTH_JWKS_URI` **或** `MALL_AUTH_PUBLIC_KEY` | 二选一：远端 JWKS 地址，或 X.509 SPKI PEM 公钥（单行时用 `\n` 转义） |
| `MALL_AUTH_AUDIENCE` | 可选，默认 `mall-api` |
| `MALL_DB_POOL_SIZE` | 可选，默认 32 |

启动时 `mall.auth.mode` 固定为 `jwt`。若身份服务尚未就绪，不要改用 `disabled` 上线——那样所有受保护接口只会返回 401，接口层等同不可用。

## 2. 启动自检（开发入口强隔离）

`ReleaseSafetyGuard` 在 Tomcat 开始监听前检查三件事，任一不满足即终止启动：

1. 业务映射表中不存在 `/api/v1/dev` 开头的接口；
2. 不存在 `*.dev.*` 包下或 `Dev*Controller` / `MockPaymentService` / `TestPaymentChannel` / `TestPaymentChannelBillReader` 类型的 Bean；
3. `AuthContext` 只有 JWT 实现，且密钥环与校验器已装配。

失败示例：

```
发布配置自检失败，拒绝启动：存在开发/模拟接口 [/api/v1/dev/auth/token]；
认证上下文仍是开发实现 com.shangcheng.mall.user.dev.DevAuthContext
```

该检查不依赖 profile 是否配置正确，用于兜住「误把 dev 一起激活上线」。发布后可用下列请求确认（都应返回 404）：

```bash
curl -s -o /dev/null -w '%{http_code}\n' -X POST $BASE/api/v1/dev/auth/token
curl -s -o /dev/null -w '%{http_code}\n' -X POST $BASE/api/v1/dev/orders/ANY/mock-pay
curl -s -o /dev/null -w '%{http_code}\n' -X POST $BASE/api/v1/dev/inventory/1/init
```

## 3. 正式认证边界

验签顺序：结构 → 算法白名单 → `kid` 退役窗口 → 签名 → `iss` / `aud` / `exp` / `nbf` / `iat`。

| 情况 | HTTP | code |
| --- | --- | --- |
| 未携带令牌访问受保护资源 | 401 | `UNAUTHORIZED` |
| 令牌格式错误 / 无签名 | 401 | `TOKEN_MALFORMED` |
| 算法不在白名单（含 HS256 冒充、`alg=none`） | 401 | `TOKEN_ALGORITHM_REJECTED` |
| 签名不匹配、`kid` 未知 | 401 | `TOKEN_SIGNATURE_INVALID` |
| 过期 / 未生效 / 签发时间在未来 | 401 | `TOKEN_EXPIRED` / `TOKEN_NOT_YET_VALID` / `TOKEN_ISSUED_IN_FUTURE` |
| `iss` 或 `aud` 不符 | 401 | `TOKEN_ISSUER_MISMATCH` / `TOKEN_AUDIENCE_MISMATCH` |
| 密钥已退役 | 401 | `TOKEN_KEY_RETIRED` |
| 外部身份未绑定且令牌无 `uid` | 401 | `IDENTITY_NOT_LINKED` |
| 绑定用户被停用 | 403 | `USER_DISABLED` |
| 角色不足 | 403 | `FORBIDDEN` |
| 非 Bearer 认证方案 | 401 | `AUTH_SCHEME_UNSUPPORTED` |

声明映射：`sub` → `user_identity_link.external_subject`；`uid` → 首次绑定的 `mall_user.id`；`preferred_username` → 审计展示名；`role` 只用于比对漂移并记录 WARN，**不参与授权**。

授权一律以 `mall_user.role` 为准。这样即使身份服务被配置成给所有人发 `ADMIN`，后台接口仍然只认库里的角色。首次登录在 `user_identity_link` 建立绑定（独立事务提交，不受业务请求回滚影响），之后仅凭 `sub` 解析。

## 4. 密钥轮换

```yaml
mall:
  auth:
    jws:
      keys:
        - kid: 2026-12          # 旧密钥，进入退役倒计时
          public-key: ${MALL_AUTH_PUBLIC_KEY_2026_12}
          retire-after: 2026-12-10T00:00:00Z
        - kid: 2027-01          # 新密钥，先发布再切流量
          jwk-set-uri: https://identity.example.com/.well-known/jwks.json
```

轮换步骤：

1. 在配置中**新增**新 `kid`，旧 `kid` 保持不变，发布；此时两把密钥都可信；
2. 身份服务切换签发密钥，观察 `mall_auth` 相关 401 是否上升（健康端点 `authKey` 会列出当前 `kid`）；
3. 给旧 `kid` 设置 `retire-after`（建议 ≥ 一个令牌最长有效期 + 时钟偏差），发布；
4. 到期后旧令牌返回 `TOKEN_KEY_RETIRED`，确认无流量后再从配置删除该条目。

注意：环境变量占位符只支持单密钥。多密钥需要通过挂载配置文件（`--spring.config.additional-location`）提供 `keys` 列表，否则只能逐次替换单条 `kid`，轮换期间会出现短暂不可验证窗口。

远端 JWKS 由 nimbus 自带 5 分钟缓存，`kid` 切换的传播延迟不超过该窗口；需要更快生效时缩短缓存或改用静态公钥。

## 5. 管理端操作审计

`/api/v1/admin/**` 的每次调用都会写入 `admin_audit_log`：

| 字段 | 说明 |
| --- | --- |
| `request_id` | 取网关 `X-Request-Id`，缺失时生成并回写响应头 |
| `actor_user_id` / `actor_username` / `actor_role` | 操作者；未认证尝试为空 |
| `http_method` / `request_path` / `path_pattern` | 实际路径与映射模板 |
| `target_ref` | 路径变量拼接（如 `orderNo=SC20261203...,aftersaleNo=AS...`），便于按单据检索 |
| `outcome` / `http_status` / `error_code` | `SUCCESS` / `FAILURE` / `DENIED` |
| `client_ip` / `user_agent` / `duration_ms` | 来源与耗时 |

实现要点：

- 记录在 `afterCompletion` 阶段、以 `REQUIRES_NEW` 独立事务写入，业务事务回滚不会丢掉失败记录；
- 被认证层直接拒绝的后台请求（无效令牌）由 `JwtAuthFilter` 补记 `DENIED`，避免针对管理端口的凭据猜测不留痕迹；
- 查询串中的 `token` / `password` / `secret` / `signature` / `key` 类参数替换为 `***`，请求体不记录；
- 审计写入失败只记录错误日志，不影响业务响应。

查询：

```bash
GET /api/v1/admin/audit-logs?actorUserId=1&outcome=DENIED&pathPrefix=/api/v1/admin&from=2026-12-01T00:00:00&limit=50
```

仅 `ADMIN` 可访问，`limit` 上限 200。该查询本身也会被审计。

保留期建议：≥ 180 天，按月归档。当前没有清理任务，长期运行需要补一个定时归档作业（见第 9 节）。

## 6. 健康与告警基线

`/actuator/health`（liveness/readiness 探针已启用）与 `/actuator/prometheus`。

| 指标 | 含义 | 建议告警阈值 | 处置 |
| --- | --- | --- | --- |
| `mall_outbox_pending` | 未投递事件数 | > 200 持续 5 分钟 | 检查 Broker 与投递器日志；第四批基线为 24 并发下 120 条事件约 6.2 秒处理完 |
| `mall_outbox_oldest_pending_age` | 最早未投递事件积压秒数 | > 300 | 同上；超过 1 小时视为投递停摆 |
| `mall_outbox_retrying` | 已重试过的事件数 | > 50 | 查看 `last_error`，确认是否下游持续失败 |
| `mall_deadletter_open` | 未处理死信 | > 0 | 用 `POST /api/v1/admin/dead-letters/{id}/replay` 重放，重放前先定位根因 |
| `mall_order_pending_payment` | 待支付订单数 | 相对基线突增 3 倍 | 结合关单扫描与支付回调成功率判断 |
| HTTP 5xx 比例 | — | > 1% 持续 5 分钟 | 回退或摘流量 |

健康端点中 `outbox` 只上报数字（`pendingEvents`、`oldestPendingAgeSeconds`、`openDeadLetters`），**故意不判 DOWN**：数据库可用时应用仍能接单，积压应由告警处置，避免健康检查直接摘流量把积压放大。`authKey` 上报当前 `kid` 与退役时间。

readiness 组只包含 `readinessState,db,redis`——RocketMQ 短时不可用不应导致整机下线，事件会留在 Outbox 中等待重投。

## 7. 备份与恢复

```bash
export MYSQL_ROOT_PASSWORD=***
scripts/ops/backup-mysql.sh mall
scripts/ops/restore-drill.sh target/ops/backups/mall-<时间戳>.sql.gz
```

脚本细节与判定标准见 [scripts/ops/README.md](../../scripts/ops/README.md)。2026-12-03 在 V11 库上的实测结论见[恢复演练报告](restore-drill-20261203.md)：46 单 / 24 笔支付 / 8 笔退款 / 156 条 Outbox 全部逐项一致，`flyway_failed=0`，`refund_over_payment=NO`，`paid_orders_without_payment=0`。

恢复后依次核对 Flyway 记录、在途订单支付确认或关单、Outbox 补投和对账批次重跑。使用原账单重跑时核对批次号、账单摘要、匹配和差异结果。检查恢复报告中的 `outbox_pending_older_than_1h`，脚本会列出该值，退出码由指标比对、退款总额及支付流水检查决定。

## 8. 回退与在途事务

1. 在网关暂停发起支付的 `POST /api/v1/orders/{orderNo}/payments`，继续开放支付查询和渠道回调；
2. 保持关单扫描、Outbox 投递和消费运行，继续查证在途支付与退款，并导入渠道账单对账。核对渠道待核实流水与本地差异，再决定是否切换镜像；
3. 回退前，在隔离环境验证目标镜像能用当前数据库结构启动，并处理在途支付、退款、回调及对账。回退目标无法处理在途渠道流水时，保留能够处理这些流水的版本和入口；
4. 若必须恢复数据，只在确认镜像回退无效后执行，恢复后按第 7 节复核；
5. 回退期间关闭 Outbox 投递会造成积压，恢复后按 `next_retry_at` 自动补投，消费端按事件 ID 去重。

## 9. 已知缺口（发布前需确认）

| 缺口 | 影响 | 归属 |
| --- | --- | --- |
| 真实支付渠道尚未接入（`TEST_PAY` 与 `MockPaymentService` 仅用于 `dev`/`test`，在 `release` 已不装配并被启动拦截） | 演示版全链路已闭环；真实资金上线前须接入真实 `PaymentChannelPort` 并在真实沙箱复验 | 生产上线前置 |
| 真实渠道账单读取尚未接入（`TestPaymentChannelBillReader` 仅用于 `dev`/`test`） | 演示对账与样例导入已闭环；生产上线前须接入真实 `ChannelBillReaderPort` 并复验 | 生产上线前置 |
| 通知渠道仍是 `MockNotificationChannel`（`MOCK_SMS`） | `notification_log` 会记录"已送达"，实际未发短信；上线前必须确认业务可接受或替换为真实渠道 | 生产上线前置 |
| 审计记录无归档与清理任务 | 表持续增长 | 后续运维任务 |
| 身份绑定按请求查库，无本地缓存 | 每请求一次身份查询，高并发下需评估 | 后续优化 |
| 环境变量只支持单验签密钥 | 多密钥轮换需挂载配置文件 | 按需 |

真实资金上线前，上表前三项必须闭环。
