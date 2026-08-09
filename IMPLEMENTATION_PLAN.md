# FileMate 后端实施计划

> 基于文档审查后的最终版本，2026-07-16

> 2026-07-29 新增“双数据库/云端文件索引”扩展计划：  
> 详见 [`docs/cloud-index-sync-implementation-plan.md`](docs/cloud-index-sync-implementation-plan.md)。
>
> 当前执行原则：先完成可运行的 MVP。限流、监控、自动清理、复杂冲突合并和
> 游客云端索引延期；账号隔离、操作确认、同步幂等和 API Key 不落库仍为必做。

## 前置确认

| 项目 | 决定 |
|---|---|
| 工程路径 | `docs/backend/`（与文档同目录） |
| IDE | IntelliJ IDEA |
| Java 版本 | 17 |
| 数据库 | 本地 MySQL 8，无需 Docker |
| DeepSeek 模型 | `deepseek-v4-flash`（默认），`deepseek-v4-pro`（复杂规划） |
| DeepSeek Key | 已有，通过环境变量注入 |
| JWT 算法 | ES256（ECDSA P-256） |
| 固定账号 | gyqnb、admin（BCrypt 已写入 V1 SQL） |
| Android | 已有占位代码，后续对接 |

## 实施阶段

### 阶段 0：工程初始化（预计 0.5 天）

**目标**：Maven 工程可编译，Flyway 可执行建表。

- [ ] 创建 Maven pom.xml（锁定全部版本）
- [ ] 创建标准目录结构
- [ ] 复制 Flyway SQL 到 `src/main/resources/db/migration/`
- [ ] 配置 `application-local.yml`（本地 MySQL 连接）
- [ ] 配置 `application.yml`（通用配置）
- [ ] 验证：`mvnw compile` 通过，Flyway 建表成功

### 阶段 1：基础框架 + 鉴权（预计 3 天）

**目标**：登录/访客/刷新/退出接口可调通，JWT 签发和验证正确。

- [ ] Common 层：`ApiEnvelope`、`ApiError`、全局异常处理、RequestId 过滤器
- [ ] MyBatis-Plus 实体类：`FmUser`、`FmGuestIdentity`、`FmRefreshToken` 等
- [ ] Auth 模块：
  - 固定账号登录（BCrypt 校验、账号锁定）
  - 访客会话创建/恢复（SHA-256 + Pepper）
  - JWT ES256 签发（私钥签名，Access Token 2h + Refresh Token 30d）
  - Refresh Token 轮换 + 重放检测
  - 退出（撤销 Refresh Token）
- [ ] Spring Security 配置：JWT 验证过滤器（公钥验签）、路径白名单
- [ ] User 模块：`GET /users/me`
- [ ] 初始化日志脱敏过滤器

### 阶段 2：对话 + 附件（预计 3 天）

**目标**：对话 CRUD、消息分页、附件上传与 Tika 解析全部可调通。

- [ ] Conversation 模块：
  - 创建对话、对话列表（游标分页）、详情、修改（标题/归档）、删除（软删除 + 级联标记消息）
- [ ] Message 模块：
  - 消息列表（游标分页）、归属校验
- [ ] Attachment 模块：
  - Multipart 上传、SHA-256 校验、`clientAttachmentId` 幂等去重
  - 存储抽象层（本地文件系统实现，`storage_key` 用 UUID）
  - Tika 格式识别和正文提取
  - POI 精细解析（Excel sheet、PPT slide 标记）
  - 解析状态轮询接口
  - 删除附件（软删除 + 异步清理文件）
- [ ] 附件清理定时任务（默认 7 天物理删除）

### 阶段 3：DeepSeek + Agent（预计 4 天）

**目标**：统一 JSON 聊天、附件问答、云端索引查询、Agent 结构化计划、确认与执行回执闭环。

- [ ] DeepSeek 适配：
  - Spring AI DeepSeek Starter 接入
  - 动态 Key 选择：ACCOUNT → 服务器 Key，GUEST → 请求头 `X-DeepSeek-Api-Key`
  - 多轮对话上下文拼接
  - `POST /conversations/{conversationId}/messages/chat` 统一 JSON 响应
  - `clientMessageId` 幂等与请求指纹冲突校验
  - Token 统计与错误映射
- [ ] Agent 模块：
  - Prompt 构建（含附件文本、服务端云端索引候选、工具定义）
  - 结构化计划输出与 Jackson 反序列化
  - 计划校验（action 枚举白名单、fileId 白名单、参数长度限制）
  - 计划过期（15 分钟）与状态机
  - 提交用户决定（CONFIRMED / REJECTED）
  - 回传执行结果（SUCCEEDED / PARTIAL_SUCCESS / FAILED）
- [ ] Usage 审计：`key_source` 只记录 `SERVER` 或 `USER_PROVIDED`，不记录 Key

### 阶段 4：安全加固 + 测试（预计 2 天）

**目标**：安全措施到位，核心流程集成测试通过。

- [ ] 限流（内存令牌桶）
- [ ] 日志脱敏（Authorization、X-DeepSeek-Api-Key、密码、Token 明文一律不记录）
- [ ] CORS 配置
- [ ] Testcontainers 集成测试：
  - Flyway 建表验证
  - 用户/访客数据隔离
  - Refresh Token 轮换与重放检测
  - 消息幂等
  - 计划状态机

## 目录结构

```
docs/backend/
├─ pom.xml
├─ src/
│  ├─ main/
│  │  ├─ java/com/filemate/server/
│  │  │  ├─ FileMateApplication.java
│  │  │  ├─ common/
│  │  │  │  ├─ ApiEnvelope.java
│  │  │  │  ├─ ApiErrorCode.java
│  │  │  │  ├─ GlobalExceptionHandler.java
│  │  │  │  └─ RequestIdFilter.java
│  │  │  ├─ config/
│  │  │  │  ├─ SecurityConfig.java
│  │  │  │  ├─ JwtConfig.java
│  │  │  │  ├─ DeepSeekConfig.java
│  │  │  │  └─ JacksonConfig.java
│  │  │  ├─ auth/
│  │  │  │  ├─ AuthController.java
│  │  │  │  ├─ AuthService.java
│  │  │  │  └─ JwtService.java
│  │  │  ├─ user/
│  │  │  │  ├─ UserController.java
│  │  │  │  └─ UserService.java
│  │  │  ├─ conversation/
│  │  │  │  ├─ ConversationController.java
│  │  │  │  ├─ ConversationService.java
│  │  │  │  ├─ MessageController.java
│  │  │  │  └─ MessageService.java
│  │  │  ├─ attachment/
│  │  │  │  ├─ AttachmentController.java
│  │  │  │  ├─ AttachmentService.java
│  │  │  │  ├─ AttachmentParser.java
│  │  │  │  └─ AttachmentStorage.java
│  │  │  ├─ controller/
│  │  │  │  ├─ AgentController.java
│  │  │  │  └─ MessageController.java
│  │  │  ├─ agent/            # 路由与具体 Agent
│  │  │  ├─ service/          # 业务接口
│  │  │  │  └─ impl/          # 接口实现
│  │  │  └─ support/
│  │  │     └─ agent/         # Agent 内部解析、校验与上下文组件
│  │  │  ├─ usage/
│  │  │  │  └─ UsageService.java
│  │  │  └─ infrastructure/
│  │  │     ├─ entity/        # MyBatis-Plus 实体
│  │  │     ├─ mapper/        # MyBatis-Plus Mapper
│  │  │     └─ adapter/       # DeepSeek 适配器等
│  │  └─ resources/
│  │     ├─ application.yml
│  │     ├─ application-local.yml
│  │     └─ db/migration/
│  │         └─ V1__filemate_backend.sql
│  └─ test/
│     └─ java/com/filemate/server/
│         ├─ auth/
│         ├─ conversation/
│         └─ agent/
├─ 01-architecture-and-plan.md
├─ 02-api-specification.md
├─ 03-android-integration.md
├─ 04-deployment-and-acceptance.md
├─ openapi.yaml
├─ sql/
│  └─ V1__filemate_backend.sql
└─ README.md
```

## 开发顺序

按阶段 0 → 1 → 2 → 3 → 4 顺序推进，每个阶段完成后确认再进入下一阶段。

## 注意事项

- 所有版本号锁定，不使用 `LATEST` 或 `+`
- 数据库连接使用 `localhost:3306`，库名 `filemate`，用户名 `filemate_app`
- DeepSeek API Key 通过环境变量 `DEEPSEEK_API_KEY` 注入，不写入配置文件
- JWT 密钥对首次运行前用 openssl 生成
- 禁止在日志中记录密码、Token、API Key、用户消息内容
- Controller 不直接调用 Mapper 或 DeepSeek Client
