# CLAUDE.md — FileMate 后端项目

> 本文档是 AI 助手的项目级指引。每次开始工作时，按本文档确认项目全貌和标准文件位置。

---

## 项目概览

FileMate 是一个 Android 文件管理助手的后端服务。核心职责：账号鉴权、访客身份、对话记录、附件正文提取、DeepSeek 调用、Agent 结构化操作计划生成、用量审计。

**关键原则**：后端不管理手机文件，不保存完整文件目录。文件扫描、预览、写操作由 Android 执行。

## 标准文件路径

| 文件 | 路径 | 说明 |
|---|---|---|
| 需求文档 | `docs/requirements.md` | 产品需求、核心功能、身份策略、文件格式支持 |
| 技术规范 | `docs/tech-spec.md` | 技术栈版本、编码规范、安全约束、日志规范 |
| 设计文档 | `docs/design.md` | 系统架构、模块划分、数据流、依赖方向 |
| 执行步骤 | `docs/execution-steps.md` | 阶段划分、每日任务拆解、检查点清单 |
| 架构与计划 | `01-architecture-and-plan.md` | 原始架构设计文档（与 docs/design.md 互补） |
| 接口规范 | `02-api-specification.md` | REST/JSON 接口详细定义 |
| 部署文档 | `04-deployment-and-acceptance.md` | 部署配置、环境变量、Nginx、验收清单 |
| OpenAPI 契约 | `openapi.yaml` | API 3.1 规范，接口实现的唯一契约来源 |
| 数据库脚本 | `sql/V1__filemate_backend.sql` | Flyway 建表脚本（最终版本） |
| 实施计划 | `IMPLEMENTATION_PLAN.md` | 总体实施计划概览 |
| 开发日志 | `dev-logs/` | 每日开发记录文件夹 |

## 工作指引

### 每天开始

1. 在 `dev-logs/` 创建当日日志（格式 `YYYY-MM-DD.md`）
2. 查阅 `docs/execution-steps.md` 确认当前阶段和今日任务
3. 按任务清单逐项执行

### 每天结束

1. 更新当日 dev-log：已完成事项、遇到的问题、待办事项
2. 在 `docs/execution-steps.md` 中勾选已完成项
3. 如有偏离计划，记录原因并评估影响

### 编码规范

- 遵循 `docs/tech-spec.md` 中的分层架构和命名约定
- 严格三层架构：controller → service → mapper，禁止跨层调用
- Controller 只处理请求/响应，不调用 Mapper
- Service 处理业务逻辑，不直接暴露给外部
- 包结构：`controller/`、`service/`、`mapper/`、`domain/po`、`domain/dto`、`domain/vo`、`domain/query` 各自独立
- 所有响应使用 `ApiEnvelope<T>` 统一包装
- 数据库操作使用 MyBatis-Plus，复杂查询可写 XML
- 日志中严禁出现：密码、Token、API Key、消息正文、content:// URI

### Swagger UI

- 本地开发访问: `http://localhost:8080/swagger-ui.html`
- Swagger UI 路径已在 SecurityConfig 中开放（无需 JWT）
- 测试鉴权接口：先调 login/guest-session 获取 token，点右上角 Authorize 按钮填入

### 包结构

```text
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

### 文档变更

- API 字段变更 → 同步更新 `openapi.yaml` 和 `02-api-specification.md`
- 数据库结构变更 → 新增 Flyway 迁移脚本 + 更新 `sql/`
- 技术选型变更 → 更新 `docs/tech-spec.md`
- 需求变更 → 更新 `docs/requirements.md`
- 所有变更在当天的 dev-log 中记录

### 技术速查

- 语言：Java 17
- 框架：Spring Boot 4.1.x
- AI：Spring AI 2.0.x + DeepSeek
- 数据库：MySQL 8.0.36+，utf8mb4
- ORM：MyBatis-Plus 3.5.17
- 迁移：Flyway
- 鉴权：Spring Security + Nimbus JWT，ES256 算法
- 文件解析：Apache Tika 3.3.1 + POI 5.5.1
- 构建：Maven Wrapper
- 测试：JUnit 5 + Testcontainers

### 当前固定账号

| 用户名 | 密码 | BCrypt 已写入 V1 SQL |
|---|---|---|
| gyqnb | gyqnb | ✅ |
| admin | 031022 | ✅ |

### 安全红线

1. 禁止在代码/配置/日志中硬编码密码、API Key、Token
2. 禁止记录 Authorization、X-DeepSeek-Api-Key、消息正文
3. 所有数据查询必须校验主体类型和主体 ID
4. 附件存储使用 UUID 作为物理文件名
5. 删除对话用 UPDATE（软删除），不用 DELETE

### Swagger 访问说明

- Swagger UI: `http://localhost:8080/swagger-ui.html`
- OpenAPI JSON: `http://localhost:8080/v3/api-docs`
- 使用 `WebSecurityCustomizer.web.ignoring()` 绕过 Security Filter，无需 JWT 即可访问
- 测试鉴权接口时，先调 login 获取 token，点右上角 Authorize 填入
