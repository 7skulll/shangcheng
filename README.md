# 商城后端

单模块 Spring Boot 应用，根包为 `com.shangcheng.mall`。工程基线使用 Java 21、Maven Wrapper 3.3.4（Maven 3.9.11）、Spring Boot 3.5.16、MyBatis-Plus 3.5.18 和 RocketMQ Java 客户端 5.2.2。开发中间件为 MySQL 8.4.8、Redis 7.4.7 和 RocketMQ 5.3.4。

## 本地启动

需要 Java 21、Docker Engine 和 Docker Compose。首次执行 `./mvnw` 会下载 Maven 和项目依赖。

```sh
cp -n .env.example .env
docker compose up -d
docker compose ps -a
./mvnw verify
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

先停止占用 8080 端口的宿主机应用。修改代码后重新执行 `./mvnw verify` 生成 JAR。

```sh
docker compose --profile app up -d --build app
curl --fail http://127.0.0.1:8080/actuator/health/readiness
```

等待应用启动后，readiness 返回 `UP`，并在开发环境显示 MySQL 和 Redis 的探针结果。应用的 RocketMQ 连接由下方的收发探针验证。

| 服务 | 宿主机应用 | Compose 网络 |
| --- | --- | --- |
| MySQL | `127.0.0.1:3306` | `mysql:3306` |
| Redis | `127.0.0.1:6379` | `redis:6379` |
| RocketMQ gRPC Proxy | `127.0.0.1:18081` | `rocketmq:8081` |
| RocketMQ NameServer | 通过 Compose 容器执行管理命令 | `namesrv:9876` |

配置可通过 `MALL_DB_URL`、`MALL_DB_USERNAME`、`MALL_DB_PASSWORD`、`MALL_REDIS_HOST`、`MALL_REDIS_PORT` 和 `MALL_ROCKETMQ_ENDPOINT` 覆盖。默认环境要求显式提供连接配置，`dev` 使用上表的宿主机地址作为默认值，数据库密码仍需提供。Flyway 随应用启动，后续业务迁移放到 `src/main/resources/db/migration/`。

RocketMQ 使用独立的 gRPC Proxy，路由保留客户端请求的地址和端口，两种网络中的客户端都能收到可访问的路由。若需修改宿主机发布端口，在 `.env` 设置 `MALL_ROCKETMQ_HOST_PORT`，并为宿主机应用及探针设置相应的 `MALL_ROCKETMQ_ENDPOINT`。

## RocketMQ 收发探针

`rocketmq-init` 在 Broker 和 Proxy 就绪后自动建立两个 Topic 和各自的订阅组。`mall_probe_normal` 类型为 `NORMAL`，`mall_probe_delay` 类型为 `DELAY`。如需重新执行初始化，可运行 `docker compose run --rm rocketmq-init`。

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

协作和任务分工见 [AGENTS.md](AGENTS.md) 与[第一批计划](docs/plan-01.md)。
