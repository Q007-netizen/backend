# FileMate 后端 — 技术规范

> 本文档是所有技术选型、编码规范和架构约束的权威来源。
> 最后更新：2026-07-16

---

## 技术栈

| 层次 | 选型 | 版本 |
|---|---|---|
| 语言 | Java | 17 LTS |
| Web 框架 | Spring Boot | 4.1.x |
| AI 框架 | Spring AI | 2.0.x |
| 数据访问 | MyBatis-Plus | 3.5.17 |
| 数据库 | MySQL | 8.0.36+ |
| 迁移工具 | Flyway | Spring Boot 自带版本 |
| 鉴权 | Spring Security + Nimbus JWT | ES256 (ECDSA P-256) |
| 接口 | Spring MVC REST + JSON | 聊天统一使用非流式 JSON 响应 |
| 文件解析 | Apache Tika | 3.3.1 |
| Office 解析 | Apache POI | 5.5.1 |
| JSON | Jackson | Spring Boot 默认 |
| 构建 | Maven Wrapper | — |
| API 契约 | springdoc-openapi + OpenAPI 3.1 | — |
| 测试 | JUnit 5、Mockito、Testcontainers | — |
| 监控 | Actuator + Micrometer | — |

## JWT 规范

- 算法：ES256（ECDSA P-256 曲线）
- 签名方式：私钥签发，公钥验证
- Access Token 有效期：7200 秒（2 小时）
- Refresh Token 有效期：2592000 秒（30 天）
- Refresh Token 存储：只存 SHA-256 哈希
- 每次刷新必须轮换 Refresh Token，旧 Token 立即撤销
- JWT Claims 必须包含：`sub`、`principalType`、`scope`、`jti`、`iat`、`exp`

## 数据库规范

- 字符集：utf8mb4，排序规则：utf8mb4_0900_ai_ci
- 所有时间字段使用 UTC，Java 类型为 `Instant` 或 `LocalDateTime`
- 客户端可见 ID 使用 `CHAR(36)` UUID（`public_id`），数据库主键使用 `BIGINT AUTO_INCREMENT` 且不对外暴露
- 软删除使用 `deleted_at DATETIME(3)`，NULL 表示可见
- 外键不使用 `ON DELETE CASCADE`（对话与消息的关系除外—已修正为普通外键）
- 生产环境 Flyway 负责建表；禁止 Hibernate/MyBatis-Plus 自动 DDL

## 编码规范

### 分层架构

```
controller  →  接收请求、参数校验、返回响应
    ↓
service     →  业务逻辑
    ↓
mapper      →  数据访问
```

Controller 不得直接调用 Mapper 或 DeepSeek Client。

### 包结构

```
com.filemate.server
├── config/          # Security、JWT 过滤器、MyBatis-Plus、RequestIdFilter、SensitiveHeaderFilter
├── controller/      # REST 控制器（仅处理请求/响应，不调 Mapper）
├── service/         # 业务逻辑接口
│   └── impl/        # Service 实现类
├── support/         # 按业务域归类的内部协作组件（不作为 Controller 接口层）
│   ├── agent/       # Agent 编排、解析、校验与上下文组件
│   ├── attachment/  # 附件解析、清理、调度与领域事件
│   └── document/    # Office 文档解析组件
├── mapper/          # MyBatis-Plus Mapper 接口
├── domain/          # 领域模型
│   ├── po/          # 持久化对象（MyBatis-Plus 实体，对应 fm_* 表）
│   ├── dto/         # 数据传输对象（Service 层内部传输）
│   ├── vo/          # 视图对象（Controller 返回前端的响应）
│   └── query/       # 查询对象（游标分页等）
├── enums/           # 枚举（ApiErrorCode 等）
├── exception/       # 业务异常
├── handler/         # 全局异常处理
├── utils/           # 工具类（KeyGenerator、RequestContext）
└── infrastructure/  # 外部适配器
    └── ai/          # DeepSeek 等 AI 客户端工厂
```

### 命名约定

- Controller 类名：`{资源}Controller`
- Service 类名：`{资源}Service`
- Mapper 接口：`{实体}Mapper`
- 实体类名：与表名对应，如 `FmUser` → `fm_user`
- DTO 类名：`{用途}Request` / `{用途}Response` / `{用途}Dto`
- 方法名：驼峰命名，动词开头

### 响应格式

- 统一使用 `ApiEnvelope<T>` 包装
- 成功：`code = "OK"`，`data` 携带业务数据
- 失败：`code` 为具体错误码（如 `ATTACHMENT_TOO_LARGE`），`message` 为人类可读描述
- 每个响应必须包含 `requestId` 和 `timestamp`

### 异常处理

- 使用 `@RestControllerAdvice` 全局处理
- 业务异常使用自定义 `BusinessException`，携带 `ApiErrorCode`
- 未捕获异常返回 `INTERNAL_ERROR`，不暴露堆栈

### 日志规范

**严禁记录**：
- `Authorization` Header
- `X-DeepSeek-Api-Key` Header
- 密码、Refresh Token 明文
- 消息正文、附件正文
- Android `content://` URI 和私有目录路径

**允许记录**：
- RequestId、接口名、HTTP 状态、耗时
- 模型名、Token 数、DeepSeek 错误分类
- 附件大小、探测 MIME、解析状态（文件名需脱敏）

## 安全约束

- 所有数据查询必须同时校验主体类型（`principalType`）和主体 ID
- 删除对话使用 UPDATE 而非 DELETE（软删除）
- 删除消息使用 UPDATE 标记 `deleted_at`（软删除）
- 附件上传时同时校验扩展名、声明 MIME 和 Tika 探测 MIME
- 存储键使用随机 UUID，不保留原始文件名作为物理路径
- 路径拼接后必须 `normalize()` 并验证仍在存储根目录内
- 固定账号密码使用 BCrypt 12 轮
- 访客 `installationId` 使用 SHA-256 + Pepper 后存储
- 限流默认使用单实例内存令牌桶
- 测试和正式环境必须 HTTPS

## API 版本策略

- 路径前缀：`/api/v1`
- 已发布接口只允许增加可选字段，不允许修改字段含义
- 不兼容变更通过版本号隔离
