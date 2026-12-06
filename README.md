# 商城全栈应用（后端 + 前端）

后端为单模块 Spring Boot 应用，根包为 `com.shangcheng.mall`，工程基线使用 Java 21、Maven Wrapper 3.3.4（Maven 3.9.11）、Spring Boot 3.5.16、MyBatis-Plus 3.5.18、Flyway（`V1`–`V13`）、Redisson 3.43.0 与 RocketMQ Java 客户端 5.2.2。前端位于 `frontend/`，基于 React 19、TypeScript、Vite 6、Tailwind CSS 4、React Router 7、TanStack Query 与 Zustand，覆盖买家商城（`/shop`）与运营管理台（`/admin`）。开发中间件为 MySQL 8.4.8、Redis 7.4.7 和 RocketMQ 5.3.4。

## 本地启动

需要 Java 21、Docker Engine 和 Docker Compose。首次执行 `./mvnw` 会下载 Maven 和项目依赖。

```sh
cp -n .env.example .env
docker compose up -d
docker compose ps -a
./mvnw -DskipTests package
```

等待 MySQL、Redis、NameServer、Broker 与 Proxy 显示 `healthy`，并确认 `rocketmq-init` 以状态码 0 退出。使用 `.env` 为 Compose 提供开发数据库凭据。样例值仅适用于本机开发。

### 在宿主机运行应用

```sh
set -a
. ./.env
set +a
SPRING_PROFILES_ACTIVE=dev java -jar target/mall.jar
```

在另一终端检查应用状态。

```sh
curl --fail http://127.0.0.1:8080/actuator/health/readiness
```

### 在 Compose 容器运行应用

先停止占用 8080 端口的宿主机应用。修改代码后重新执行 `./mvnw -DskipTests package` 生成 JAR。

```sh
docker compose --profile app up -d --build app frontend
curl --fail http://127.0.0.1:8080/actuator/health/readiness
```

前端应用同时部署在 `http://127.0.0.1:5173`（Nginx 静态托管并代理 `/api` 到后端容器），包含买家商城（`/shop`）、运营管理台（`/admin`）与注册登录页（`/register`、`/login`）。开发环境下，系统会自动初始化管理员账号（默认用户名为 `admin`，初始化密码可通过 `mall.auth.init-admin-password` 配置），买家可在 `/register` 自由注册登录。本地开发前端可运行 `cd frontend && pnpm install && pnpm run dev`；构建校验可运行 `cd frontend && pnpm run build`。

等待应用启动后，readiness 返回 `UP`，并在开发环境显示 MySQL 和 Redis 的探针结果。应用的 RocketMQ 连接由下方的收发探针验证。

| 服务 | 宿主机应用 | Compose 网络 |
| --- | --- | --- |
| MySQL | `127.0.0.1:3306` | `mysql:3306` |
| Redis | `127.0.0.1:6379` | `redis:6379` |
| RocketMQ gRPC Proxy | `127.0.0.1:18081` | `rocketmq:8081` |
| RocketMQ NameServer | 通过 Compose 容器执行管理命令 | `namesrv:9876` |

配置可通过 `MALL_DB_URL`、`MALL_DB_USERNAME`、`MALL_DB_PASSWORD`、`MALL_REDIS_HOST`、`MALL_REDIS_PORT` 和 `MALL_ROCKETMQ_ENDPOINT` 覆盖。默认环境要求显式提供连接配置，`dev` 使用上表的宿主机地址作为默认值，数据库密码仍需提供。Flyway 随应用启动，后续业务迁移放到 `src/main/resources/db/migration/`。

RocketMQ 使用独立的 gRPC Proxy，路由保留客户端请求的地址和端口，两种网络中的客户端都能收到可访问的路由。若需修改宿主机发布端口，在 `.env` 设置 `MALL_ROCKETMQ_HOST_PORT`，并为宿主机应用及探针设置相应的 `MALL_ROCKETMQ_ENDPOINT`。

## 开发环境认证与交易链路

在 `dev` / `test` 环境支持两种认证方式（受保护接口统一使用 `Authorization: Bearer <token>`）：

- **正式账号登录（推荐，前后端一致）**：`POST /api/v1/auth/register` 注册买家账号、`POST /api/v1/auth/login` 登录获取 Redis 会话令牌、`GET /api/v1/auth/me` 查询当前用户、`POST /api/v1/auth/logout` 登出；`dev` 环境启动时会初始化管理员账号。
- **脚本快捷令牌（兼容自动化测试）**：`POST /api/v1/dev/auth/token` 提供 `username` 和 `role`，分别获取 `ADMIN` 和 `BUYER` 的测试令牌。

| 身份 | 操作 |
| --- | --- |
| 管理员 | `POST /api/v1/admin/products` 创建商品，`POST /api/v1/admin/products/{productId}/publish` 上架。 |
| 管理员 | `POST /api/v1/dev/inventory/{skuId}/init`，请求体为 `{"availableQty":10}`。 |
| 买家 | `POST /api/v1/cart/items` 加购，保存响应中的 `version`。 |
| 买家 | `POST /api/v1/orders`，请求体包含 `skuId`、`quantity` 和 `cartVersion`，请求头提供 `Idempotency-Key`。 |
| 买家 | 方式一（标准演示支付闭环）：`POST /api/v1/orders/{orderNo}/payments` 获取 `paymentNo` 和 `payUrl`，访问 `GET /api/v1/dev/payments/{paymentNo}/cashier` 在演示收银台点击支付，或调用 `POST /api/v1/dev/payments/{paymentNo}/confirm?sendCallback=true` 触发带签名回调；`sendCallback=false` 时可通过 `GET /api/v1/orders/{orderNo}/payment` 演示主动查单。 |
| 买家 | 方式二（快捷模拟支付）：`POST /api/v1/dev/orders/{orderNo}/mock-pay` 直接模拟支付，或等待超时关单后通过 `GET /api/v1/orders/{orderNo}` 查询。 |

下单请求格式见[首批结算契约](docs/contracts/checkout-v1.md)与[优惠券及履约契约](docs/contracts/checkout-v2.md)。默认待支付时长为 15 分钟，可在本机给启动命令追加 `--mall.trade.order-timeout=PT10S` 缩短。关单由 RocketMQ 延时消息触发，定时扫描负责补偿。

带券履约可在同一套开发环境验证。

| 身份 | 操作 |
| --- | --- |
| 管理员 | `POST /api/v1/admin/coupons/campaigns` 创建满减活动。 |
| 买家 | `POST /api/v1/coupons/campaigns/{campaignId}/claim` 领券，`POST /api/v1/addresses` 建立地址。下单时传入 `couponId` 和 `addressId`。 |
| 管理员 | 支付后调用 `POST /api/v1/admin/orders/{orderNo}/ship`，提交 `carrier` 和 `trackingNo`。 |
| 买家 | `GET /api/v1/orders/{orderNo}/shipment` 查询物流，`POST /api/v1/orders/{orderNo}/confirm-receipt` 确认收货。 |

售后与评价入口如下。退款模拟需要管理员身份及已通过审核的待退款工单。退货退款须先登记物流并验收。

| 身份 | 操作 |
| --- | --- |
| 买家 | `POST /api/v1/aftersales` 提交售后，`POST /api/v1/aftersales/{aftersaleNo}/return-shipment` 登记退货物流，`GET /api/v1/aftersales/{aftersaleNo}` 查看本人进度。 |
| 管理员 | `POST /api/v1/admin/aftersales/{aftersaleNo}/approve` 审核，`POST /api/v1/admin/aftersales/{aftersaleNo}/return-acceptance` 验收已登记的退货。 |
| 管理员 | 开发环境调用 `POST /api/v1/dev/payments/refunds/{aftersaleNo}`（走 `TEST_PAY` 渠道退款，可配合对账演示）或 `POST /api/v1/dev/aftersales/{aftersaleNo}/mock-refund` 完成退款。 |
| 管理员 | 演示对账：`POST /api/v1/admin/reconciliation/batches/fetch`（`channel: "TEST_PAY"`, `merchantId: "MCH_TEST_001"`, `currency: "CNY"`, `billDate` 为当天 UTC 日期）自动拉取演示账单并核对。 |
| 买家 | `POST /api/v1/orders/{orderNo}/items/{orderItemId}/reviews` 发表评价，`GET /api/v1/products/{productId}/reviews` 查看商品评价。 |

## 集成测试

集成测试会写入和清理交易数据。使用独立的开发中间件和测试数据库，先为测试账号创建并授权测试库，再加载 `.env`。**如果测试与开发容器共用同一个 RocketMQ 实例，运行启用探针的集成测试前请先执行 `docker compose --profile app stop app`**，避免运行中的应用实例与测试消费组竞争消费同一 RocketMQ 队列。

```sh
set -a
. ./.env
set +a
MALL_TEST_DB_URL=jdbc:mysql://127.0.0.1:3306/mall_sc010_test \
MALL_ROCKETMQ_PROBE=true ./mvnw -B clean verify
```

测试环境可用 `MALL_REDIS_PORT` 和 `MALL_ROCKETMQ_ENDPOINT` 指定 Redis 与 RocketMQ 端点。真实 Broker 重启测试需要额外设置 `MALL_BROKER_OUTAGE_TEST=true`，并通过 `MALL_TEST_BROKER_CONTAINER` 指向隔离环境的 Broker 容器。

升级测试需要额外设置 `MALL_UPGRADE_DB_URL`，并指向隔离的 `mall_sc005_upgrade_test`。该用例会清空此测试库，再验证 V3 到 V5 的迁移。

SC-008、SC-010、SC-011、SC-014、SC-016、SC-019 的各阶段存量升级回归分别通过对应的 `MALL_*_UPGRADE_DB_URL` 环境变量显式启动（仅使用专用隔离测试库，切勿指向开发主库 `mall`）。前端构建与类型校验可执行 `cd frontend && pnpm run build`。

## RocketMQ 收发探针

`rocketmq-init` 在 Broker 和 Proxy 就绪后自动建立探针及关单 Topic 和各自的订阅组。`mall_probe_normal` 类型为 `NORMAL`，`mall_probe_delay` 和 `mall_order_expiry_delay` 类型为 `DELAY`。如需重新执行初始化，可运行 `docker compose run --rm rocketmq-init`。

从宿主机运行以下探针。它发送并接收一条普通消息和一条延时消息，随后确认消费。延时探针校验消息在约定时间到达后被接收。

```sh
MALL_ROCKETMQ_PROBE=true ./mvnw -Dtest=RocketMqProbeTest test
```

要验证容器网络中的 RocketMQ 连接，在项目根目录运行同一探针。两个探针共享测试订阅组，请依次运行。

```sh
docker run --rm --network shangcheng_default \
  -e MALL_ROCKETMQ_PROBE=true -e MALL_ROCKETMQ_ENDPOINT=rocketmq:8081 \
  -v "$PWD:/workspace" -v "$HOME/.m2/repository:/root/.m2/repository" -w /workspace \
  maven:3.9.11-eclipse-temurin-21 ./mvnw -Dtest=RocketMqProbeTest test
```

停止开发环境可运行 `docker compose --profile app down`。命名卷保留 MySQL、Redis 和 RocketMQ 数据。

协作约定见 [AGENTS.md](AGENTS.md)。文档总索引见 [docs/README.md](docs/README.md)，当前进度和实施顺序见[商城开发总路线](docs/roadmap.md)。
