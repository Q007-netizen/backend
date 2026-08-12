# 部署、配置、安全与验收

## 1. 环境规划

| 环境 | 后端 | 数据库 | 文件存储 | 网络 |
|---|---|---|---|---|
| local | 本机 Java 进程 | 本机 Docker MySQL | `./work/attachments` | HTTP，仅调试 |
| test | 单台云服务器 Docker | 同机 MySQL 独立容器 | 持久化数据盘 | HTTPS |
| production（后续） | 至少 2 实例 | 云 MySQL/主从 | MinIO/S3 | HTTPS + 网关 |

测试阶段用户很少，可以单机部署，但 MySQL 数据和附件目录必须挂载持久卷并每日备份。

## 2. 必需环境变量

```text
SPRING_PROFILES_ACTIVE=test
DB_URL=jdbc:mysql://mysql:3306/filemate?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC
DB_USERNAME=filemate_app
DB_PASSWORD=<strong-password>
DEEPSEEK_API_KEY=<server-key-for-account-users>
DEEPSEEK_MODEL=deepseek-v4-flash
JWT_PRIVATE_KEY_PATH=/run/secrets/jwt-private.pem
JWT_PUBLIC_KEY_PATH=/run/secrets/jwt-public.pem
JWT_ALGORITHM=ES256
JWT_ISSUER=filemate-api
GUEST_ID_PEPPER=<random-32+-bytes>
AUTH_AUDIT_PEPPER=<another-random-32+-bytes>
FILEMATE_STORAGE_ROOT=/data/filemate/attachments
FILEMATE_ATTACHMENT_MAX_BYTES=20971520
FILEMATE_ATTACHMENT_RETENTION_DAYS=7
FILEMATE_ATTACHMENT_CHUNK_SIZE=4000
FILEMATE_ATTACHMENT_CHUNK_OVERLAP=400
FILEMATE_ATTACHMENT_PARSER_CORE_SIZE=2
FILEMATE_ATTACHMENT_PARSER_MAX_SIZE=4
FILEMATE_ATTACHMENT_PARSER_QUEUE_CAPACITY=20
FILEMATE_ATTACHMENT_PARSER_TIMEOUT_SECONDS=60
FILEMATE_ATTACHMENT_CLEANUP_QUEUE_CAPACITY=100
FILEMATE_ATTACHMENT_CLEANUP_BATCH_SIZE=100
FILEMATE_ATTACHMENT_CLEANUP_CRON=0 0 3 * * *
FILEMATE_ATTACHMENT_CLEANUP_ZONE=UTC
FILEMATE_CORS_ORIGINS=
```

JWT 密钥对首次部署前由运维生成。私钥必须是 Java 可读取的 PKCS#8 格式：

```bash
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out jwt-private.pem
openssl pkey -in jwt-private.pem -pubout -out jwt-public.pem
```

私钥权限设为 `600` 且仅应用进程可读，公钥权限可放宽至 `644`。

Windows 本地开发可在项目根目录执行：

```powershell
.\scripts\generate-jwt-keys.ps1
```

脚本默认写入已被 `.gitignore` 排除的 `secrets/`。`local` Profile 会读取
`./secrets/jwt-private.pem` 和 `./secrets/jwt-public.pem`；也可以使用
`JWT_PRIVATE_KEY_PATH`、`JWT_PUBLIC_KEY_PATH` 覆盖。

Android 原生 App 不依赖浏览器 CORS。测试环境除 Swagger 调试页面外建议不开放 CORS。

## 3. application.yml 参考

```yaml
server:
  port: 8080
  shutdown: graceful
  forward-headers-strategy: framework

spring:
  application:
    name: filemate-server
  datasource:
    url: ${DB_URL}
    username: ${DB_USERNAME}
    password: ${DB_PASSWORD}
    hikari:
      maximum-pool-size: 10
      minimum-idle: 2
  servlet:
    multipart:
      max-file-size: 20MB
      max-request-size: 50MB
  flyway:
    enabled: true
    locations: classpath:db/migration
  ai:
    deepseek:
      api-key: ${DEEPSEEK_API_KEY}
      chat:
        model: ${DEEPSEEK_MODEL:deepseek-v4-flash}
        max-tokens: 4096
  lifecycle:
    timeout-per-shutdown-phase: 30s

filemate:
  jwt:
    algorithm: ${JWT_ALGORITHM:ES256}
    issuer: ${JWT_ISSUER:filemate-api}
    private-key-path: ${JWT_PRIVATE_KEY_PATH}
    public-key-path: ${JWT_PUBLIC_KEY_PATH}
  auth-audit-pepper: ${AUTH_AUDIT_PEPPER}

management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics,prometheus
  endpoint:
    health:
      probes:
        enabled: true
```

配置字段最终以所使用 Spring AI 2.0.x 小版本的官方文档为准。不得把真实 Key 写入 `application.yml`。

## 4. MySQL 初始化

```sql
CREATE DATABASE filemate CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'filemate_app'@'%' IDENTIFIED BY '<strong-password>';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES
ON filemate.* TO 'filemate_app'@'%';
```

生产环境可将 Flyway 迁移账号与应用运行账号拆分，运行账号不保留 DDL 权限。

固定账号由运维使用 BCrypt 12 轮离线生成哈希后，直接写入 Flyway SQL 脚本。

新增账号步骤：
1. 使用 BCryptPasswordEncoder(12) 离线计算密码哈希。
2. 在 V1 建表脚本末尾追加 `INSERT INTO fm_user (username, password_hash, display_name, status) VALUES (...)`。
3. 如果数据库已运行，也可直接在 MySQL 中执行 INSERT，但禁止写入明文密码。

## 5. 文件解析安全

- 上传时同时校验扩展名、声明 MIME 和 Tika 探测 MIME，不能只相信文件名。
- 使用 UUID storage key，经过 `normalize()` 后必须仍位于存储根目录。
- 解析任务使用独立受限线程池，单文件超时默认 60 秒。
- 限制压缩比、内部条目数、总解压大小和目录深度；P0 不自动解析压缩包。
- 禁止执行 Office 宏、脚本、APK 或附件中的外部命令。
- 解析失败只返回安全错误信息，详细堆栈进入内部日志，但不得记录正文。
- 下载/预览附件时必须校验主体归属，并返回 `Content-Disposition: attachment`。

## 6. 日志与隐私

严禁记录：

- `Authorization`
- `X-DeepSeek-Api-Key`
- 密码和 Refresh Token
- 完整请求体中的用户消息、附件正文
- Android `content://` URI 和私有目录路径

允许记录：

- RequestId、主体内部 ID、接口名、HTTP 状态、耗时。
- 模型名、Token 数、DeepSeek 错误分类。
- 附件大小、探测 MIME、解析状态，不记录原始文件名时可使用脱敏名。

用量表中的 `key_source` 只能保存 `SERVER` 或 `USER_PROVIDED`，绝不能保存 Key 值。

## 7. HTTPS 与反向代理

Nginx 对统一 REST/JSON 接口配置合理的 AI 请求超时：

```nginx
location /api/v1/ {
    proxy_pass http://filemate:8080;
    proxy_http_version 1.1;
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_set_header X-Request-Id $request_id;
    proxy_read_timeout 180s;
}
```

聊天接口返回完整 JSON，不需要关闭代理缓冲或配置事件流专用路由。必须使用可信
TLS 证书，APK 不关闭证书校验。

## 8. 备份和清理

- MySQL：每日全量备份，保留 7 份；上线前验证恢复。
- 附件：按产品策略保留；对话删除后默认 7 天清理。
- `fm_refresh_token`：每日删除过期或撤销超过 30 天的数据。
- `fm_api_usage_log`：默认保留 90 天。
- `fm_auth_audit`：默认保留 90 天。
- 清理任务必须分页执行，避免长事务。

## 9. 自动化测试最低要求

### 单元测试

- JWT 签发与验证。
- 密码校验和账号锁定。
- Agent 输出白名单校验。
- 附件文件名、MIME、大小、字符和路径穿越校验。
- API Key 选择器确保访客 Key 不落库。

### MySQL Testcontainers 集成测试

- Flyway 从空库成功执行。
- 用户/访客只能读取自己的对话。
- Refresh Token 轮换和重放检测。
- 消息 `clientMessageId` 幂等。
- 删除对话后的附件清理状态。
- 计划状态机不允许跳转或重复执行。

### 契约测试

- OpenAPI 响应字段与 Controller 一致。
- Android DTO 可以解析新增未知字段和未知枚举兜底值。
- `/messages/chat` 请求/响应字段、枚举和错误结构与 Android DTO 一致。
- 契约中不存在旧 `/messages/stream` 和独立文件/活动查询计划入口。

## 10. 首轮测试验收清单

- [ ] 固定账号存于 MySQL，数据库没有明文密码。
- [ ] 不登录也能创建访客会话，并保存属于该访客的对话。
- [ ] 登录用户使用服务器 DeepSeek Key。
- [ ] 访客未填写 Key 时不能调用 AI；填写后可以调用且服务端不保存 Key。
- [ ] 对话重新进入后能读取历史消息。
- [ ] PDF、DOC/DOCX、XLS/XLSX、PPT/PPTX、TXT/MD/JSON/代码文件能上传解析。
- [ ] 直接向 Agent 发送附件后能进行摘要和问答。
- [ ] 超大、不支持或损坏文件给出明确错误且服务不崩溃。
- [ ] 文件移动、重命名、删除只生成计划，不由服务器直接执行。
- [ ] Android 拒绝计划后本地文件不发生变化。
- [ ] 聊天超时或断网后复用 `clientMessageId` 重试，不生成重复消息和重复 AI 请求。
- [ ] 日志、数据库和错误响应中均不存在 API Key、密码或 Token 明文。
- [ ] 云测试环境 HTTPS、MySQL 和附件持久卷重启后数据仍存在。

## 11. 上线前人工审查

1. 对照 `openapi.yaml` 检查全部 Controller。
2. 对照 V1 SQL 检查实体字段、逻辑删除和索引。
3. 搜索日志配置中是否打印 Header 或请求体。
4. 使用错误 DeepSeek Key 验证不会回显 Key。
5. 上传路径穿越文件名、伪造 MIME 和压缩炸弹样例。
6. 模拟 DeepSeek 超时、429、5xx，以及客户端在响应返回前断网。
7. 真机验证用户确认前不存在任何写文件操作。
### CLEANUP 配置与验收补充

```yaml
filemate:
  cleanup:
    max-query-candidates: 100
    default-suggestions: 30
    max-suggestions: 30
    large-installer-bytes: 104857600   # 100 MiB
    large-archive-bytes: 524288000     # 500 MiB
```

部署验收应覆盖：自然日时间范围（含跨月、跨年和客户端时区）、最多 100 条候选和 30 条建议、重复请求顺序稳定、临时/空/重复/大型文件规则、保护条件排除，以及“CLEANUP 建议 → 文件卡片选择 → DELETE_FILE 计划 → 用户确认”的完整链路。CLEANUP 本身不得产生操作计划。
