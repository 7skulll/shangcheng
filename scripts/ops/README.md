# 运维脚本

发布准备相关的两个脚本，均只依赖 `docker exec` 与 `shasum`，在仓库根目录执行。

## backup-mysql.sh

```bash
export MYSQL_ROOT_PASSWORD=***
scripts/ops/backup-mysql.sh [数据库名] [输出目录]
```

- 默认数据库 `mall`，默认输出 `target/ops/backups/`；
- `--single-transaction` 取 InnoDB 一致性快照，不阻塞写入；
- `--source-data=2` 把 binlog 位点写进注释，便于后续做时间点恢复；
- 刻意不使用 `--databases`，导出文件不含 `CREATE DATABASE` / `USE`，同一份备份可以导入任意隔离库；
- 同时生成 `.manifest.txt`：sha256、大小、git 提交、Flyway 应用数与业务表行数。

容器名可用 `MYSQL_CONTAINER` 覆盖，默认 `shangcheng-mysql-1`。

## restore-drill.sh

```bash
export MYSQL_ROOT_PASSWORD=***
export MALL_DB_NAME=mall            # 源库，仅用于读取对比指标
scripts/ops/restore-drill.sh <备份文件.sql.gz> [隔离库名]
```

- 目标库名必须以 `mall_restore_drill_` 开头，且不能等于源库，否则直接拒绝；
- 先校验备份 sha256，再重建目标库并导入；
- 在源库与恢复库执行同一段指标 SQL，逐项比对，任何一项不一致即判不通过；
- 额外检查三条对账底线：退款总额不超过支付总额、已支付订单都有支付流水、Outbox 无超过 1 小时的积压；
- 报告写入 `target/ops/restore-drill-<时间戳>.md`，通过返回 0，不通过返回 3。

退出码：

| 码 | 含义 |
| --- | --- |
| 0 | 通过 |
| 1 | 参数或备份文件问题 |
| 2 | 目标库名不合规 |
| 3 | 比对不一致或对账底线不成立 |

## 注意

- 两个脚本都通过 `MYSQL_PWD` 传密码，避免密码出现在进程参数里；密码本身仍由环境变量提供，不要写进脚本。
- 恢复演练会重建同名隔离库（`DROP DATABASE IF EXISTS`），请只对 `mall_restore_drill_*` 使用。
- 演练不覆盖 binlog 时间点恢复，需要时应单独编排。
