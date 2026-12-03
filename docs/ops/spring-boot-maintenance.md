# Spring Boot 维护路径与 4.x 升级评估

运行时基线为 Spring Boot 3.5.16。按第五批计划的记录，Spring 已将其列为 3.5.x 最后一个开源发布版本，继续停留在 3.5.16 意味着不再有开源补丁。本文件给出可验证的升级路径与实测改动面。

## 1. 版本现状

截至 2026-12-03，Maven Central 上可选的开源版本：

| 版本线 | 可用版本 | 说明 |
| --- | --- | --- |
| 3.5.x | 3.5.16（当前） | 3.5 最后一版开源发布，无后续开源补丁 |
| 4.0.x | 4.0.2 – 4.0.10 | 首个 4.x 系列，迁移成本与 4.1/4.2 相同 |
| 4.1.x | 4.1.0 – 4.1.3 | 中间版本线 |
| 4.2.x | 4.2.0 | 最新开源版本线 |

三条 4.x 线的迁移步骤一致（见第 3 节），差异只在补丁成熟度。若追求稳定，选最新的补丁版本；若追求最长维护窗口，选最新版本线。

## 2. 实测方法

在临时副本中把 `spring-boot-starter-parent` 改为 `4.2.0`，逐项修复编译错误，直到 `compile` 与 `test-compile` 通过；再在空库上跑 `ReleaseSecurityIntegrationTest`（9 项：JWT 验签边界、开发入口隔离、后台审计、健康与指标）与 4 组单元测试。临时副本在评估后删除，仓库仍停留在 3.5.16。

## 3. 实测改动面

### 3.1 依赖（pom.xml）

| 改动 | 原因 |
| --- | --- |
| `mybatis-plus-spring-boot3-starter` 3.5.18 → `mybatis-plus-spring-boot4-starter` 3.5.19 | Boot 4 需要对应的 starter，坐标不同 |
| 新增 `spring-boot-starter-flyway` | **关键**：Boot 4 把 Flyway 自动配置移到独立模块，只留 `flyway-core` 时迁移完全不执行，且启动不报错——空库会静默跑起来，表全不存在 |
| 新增 `spring-boot-starter-jackson` | Boot 4 默认装配 Jackson 3（`tools.jackson`），不再提供 `com.fasterxml.jackson.databind.ObjectMapper` Bean |
| 新增 `spring-boot-starter-webmvc-test`（test） | `@AutoConfigureMockMvc` 迁到新模块 |

### 3.2 代码

| 改动 | 文件数 | 内容 |
| --- | --- | --- |
| 健康检查 API 包名 | 2 | `org.springframework.boot.actuate.health.{Health,HealthIndicator}` → `org.springframework.boot.health.contributor.*` |
| 数据源属性包名 | 1 | `org.springframework.boot.autoconfigure.jdbc.DataSourceProperties` → `org.springframework.boot.jdbc.autoconfigure.DataSourceProperties` |
| MockMvc 测试注解 | 14 | `…test.autoconfigure.web.servlet.AutoConfigureMockMvc` → `…webmvc.test.autoconfigure.AutoConfigureMockMvc` |
| Jackson 2 兼容 | 1 或 24 | 见下 |

Jackson 是这次升级里唯一需要做决策的地方。Boot 4 自动配置的是 Jackson 3，而项目有 10 个主代码文件、14 个测试文件直接使用 `com.fasterxml.jackson.databind.ObjectMapper`，注入时会报 `No qualifying bean of type 'com.fasterxml.jackson.databind.ObjectMapper'`。两条路：

- **兼容路线**（评估时采用）：保留 Jackson 2 依赖，补一个 `@Bean @ConditionalOnMissingBean ObjectMapper` 工厂。改动 1 个文件，但等于长期维护两套 Jackson。
- **迁移路线**（建议正式升级时采用）：改用 `tools.jackson.databind.ObjectMapper`，同时把 `JsonProcessingException` 换成 Jackson 3 的 `JacksonException`，约 24 个文件的 import 与异常处理。

### 3.3 验证结果

| 检查 | 结果 |
| --- | --- |
| `mvn compile`（4.2.0） | 通过 |
| `mvn test-compile`（4.2.0） | 通过 |
| `JwtVerifierTest` + `AdminAuditRecorderTest` + `DevProfileGatingTest` + `DevAuthProfileIsolationTest` | 21 项全部通过 |
| `ReleaseSecurityIntegrationTest`（含 Flyway V1–V11 空库迁移） | 9 项全部通过 |

未验证的部分：98 项全量回归（需要 RocketMQ 与多个隔离库）、Redisson 分布式锁、RocketMQ 客户端、压测表现。这几块在 Boot 4 下没有编译期依赖，但需要真实中间件复验后才能认为升级完成。

## 4. 建议路径

结合本次发布的时间要求，建议：

1. **首个待发布版本仍用 3.5.16**，与本批其他任务保持同一基线，避免在 SC-014/015/016 并行期间引入跨模块改动。
2. 发布评审材料中把「3.5.16 无开源补丁」登记为已知风险，并确认维护安排：要么购买商业支持，要么接受冻结并加强外围防护（WAF、依赖扫描、及时替换受影响组件）。
3. **升级作为独立任务在 SC-018 之后立即启动**，目标 4.2.x，采用 3.2 节的迁移路线（Jackson 3 + 新增四个依赖 + 17 个 import 调整），验收标准为：空库与 V8/V11 存量库均迁移成功、98 项全量回归通过、真实中间件下锁与消息行为不变。

若发布可以推迟两周以上，也可以直接把升级并入本批，代价是与 SC-014 的分支冲突，以及需要在合流后重跑全量回归。

预计工作量：编译与 import 调整半天，Jackson 迁移与异常处理一天，真实中间件复验一天。

## 5. 升级时必须复查的位置

| 位置 | 关注点 |
| --- | --- |
| `application-release.yml` 的 `management.defaults.metrics.export.enabled` | 指标导出条件在 3.5.16 上实测为不满足，已显式开启；升级后确认该属性仍生效，`/actuator/prometheus` 可访问 |
| `ReleaseSafetyGuard` | 依赖 `requestMappingHandlerMapping` 与 `AuthContext` Bean，Boot 4 下 actuator 会额外注册映射表，按名称取 Bean 的逻辑已验证可用 |
| Flyway 迁移记录 | 升级后确认 `flyway_schema_history` 仍为 V1–V11 且校验和不变，未因 Flyway 版本变化触发重新校验失败 |
| `RedisCartService` / `NotificationDeliveryLock` | Redisson 与 Spring Data Redis 的版本组合需要在真实 Redis 上复验 |
| 本地 `MAX_CONNECTIONS` | 全量回归会启动多个 Spring 上下文，MySQL 默认 151 连接在本机不够用（实测出现 `Too many connections`），CI 需相应调高或限制连接池 |
