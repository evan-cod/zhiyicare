# 本地与生产 Compose

## 隔离部署验证

在仓库根目录执行。`docker-compose.verify.yml` 覆盖配置固定入口为
`127.0.0.1:18080`，限制四个业务服务合计最多 2.5 GiB 内存；项目名固定为
`zhiyiyunhu-verify`，使用独立网络与 MySQL/Redis/文件卷，不连接其他项目。
需要支持 `!override` 的 Compose（本次使用 v5.6.0）。

第一次运行时，请按[首页的本地启动步骤](../../README.md#本地启动)生成 `.local/docker-verify.env` 并启动四个业务服务。这一步不调用外部模型。已有环境请保留原有口令，只补缺失项。

| 配置项 | 用途 |
| --- | --- |
| `MYSQL_ROOT_PASSWORD`、`REDIS_PASSWORD` | 业务数据库和 Redis 的口令 |
| `MONGO_INITDB_ROOT_PASSWORD` | MongoDB 的初始化口令。Compose 在选择服务前会检查该值，即使只启用四个业务服务也需填写 |
| `ZYAI_SERVICE_TOKEN` | Java 与 Python 共用的内部服务令牌 |
| `ZYHH_FILE_GRANT_SECRET` | 独立的文件授权签名密钥，至少 32 个字符，不与服务令牌复用 |

仅在独立的本地演示库上运行以下命令。`seed` 会经 API 写入合成档案、入住、转床、护理计划和任务，完成或取消任务并办理退住。它还会写入本机验证状态，便于重建后用 `check` 核对。

```bash
python3 tools/ops/verify-docker.py seed
```

重建验证（保留数据卷）：

```bash
bash tools/ops/docker-verify.sh down
bash tools/ops/docker-verify.sh up -d --wait --wait-timeout 180
python3 tools/ops/verify-docker.py check
```

查看状态用 `bash tools/ops/docker-verify.sh ps`；停止用
`bash tools/ops/docker-verify.sh stop`。请保留 `.local/docker-verify.env`，
已有数据卷不会因更改该文件自动更换数据库密码。

验证栈默认只启动 mysql、redis、business-api、web 四个业务服务。
`ai-service` 与 `mongodb` 归在 `ai` profile 下，因为 AI 服务需要真实模型密钥；
将真实的 `ZYAI_LLM_API_KEY` 填入本地环境文件，按需填写 `ZYAI_EMBEDDING_API_KEY`，再启动六个服务。

```bash
bash tools/ops/docker-verify.sh --profile ai up -d --build --wait --wait-timeout 180
```

脚本在密钥缺失时补占位值，只为让 Compose 插值通过；占位值只在 shell 与
`.local/docker-verify.env` 都没有该变量时才使用，不会覆盖已有的真实密钥。
不带 `ai` profile 时不启动 AI 服务，带 profile 但仍用占位值时会打印警告。
`.local/docker-verify.env` 不存在时脚本直接报错退出（退出码 1），不会静默使用空口令。

`/health` 只检查 Nginx，不能证明 Java/数据库可用；验收还应包含
Java 健康检查与上述登录、读写业务测试。实测范围见
`docs/quality/04-docker-verification.md`。

## 启动

普通 Compose 的实际配置文件为 `deploy/compose/.env`；隔离验证脚本读取
`.local/docker-verify.env`。`deploy/env/.env.example` 只是模板，不填写真实密钥。
两种启动方式分别读取自己的配置文件，不会自动同步。

配置文件中的 `MYSQL_ROOT_PASSWORD`、`REDIS_PASSWORD` 为对应部署的数据库口令，
`ZYAI_LLM_API_KEY` 为模型密钥；`ZYAI_EMBEDDING_API_KEY` 不填时复用模型密钥。
`ZYAI_SERVICE_TOKEN` 是自定义的内部认证令牌，Compose 会把同一值传给 Java 与 Python。
Java 在容器内通过 `http://ai-service:8001` 访问 AI 服务。
已有数据库卷的密码不会随配置文件自动修改，请保留原密码。

```bash
cd deploy/compose
cp -n ../env/.env.example .env
# 编辑 .env，替换三个数据库口令、内部令牌、文件授权密钥和模型密钥
docker compose up -d --build
curl http://127.0.0.1:8080/health
```

浏览器打开 `http://127.0.0.1:8080`，使用演示账号登录（首次启动自动创建）：
`supervisor / Super@123456`、`caregiver / Care@123456`、`admin / Admin@123456`。

## 持久化

MongoDB 认证配置：在所用的本地环境文件中填写 `MONGO_INITDB_ROOT_USERNAME`
（默认 `root`）与 `MONGO_INITDB_ROOT_PASSWORD`。Compose 将凭据同步到 MongoDB
与 AI 服务连接地址（认证库 `admin`）。连接地址中的用户名和密码若含特殊字符，
需要使用 URL 编码，不能直接拼接原始特殊字符。
初始化变量只为全新数据卷创建账号；已有数据卷应先通过 MongoDB 创建用户或修改密码，
再同步环境文件并重建 MongoDB、AI 容器，不能只修改环境文件。

`mysql-data`、`redis-data`、`app-files` 分别保存业务数据库、会话与缓存、私有业务文件。`mongo-data` 保存会话和 AI 作业，`chroma-data` 保存知识向量。
`docker compose down`（不带 `-v`）重建容器后数据保留；`down -v` 会清空数据。

## 生产注意事项

- 替换默认口令、内部令牌与签名密钥。用 `ZYHH_SEED_ENABLED=false` 禁用演示账号初始化，单独处理已有演示账号。构建前端时将 `VITE_DEMO_ACCOUNTS` 设为 `false` 以隐藏演示入口。
- 前置 HTTPS 时把 `ZYHH_SESSION_SECURE` 设为 `true`，否则 Cookie 缺少 Secure 标记。
- 数据库迁移由 Flyway 在 Java 启动时执行；升级只需替换镜像并重启 `business-api`。
- 仅暴露 `web` 端口，MySQL 与 Redis 不对外发布。
