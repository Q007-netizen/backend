# FileMate 后端 — 设计规范

> 本文档描述系统架构设计、模块划分和数据流。
> 所有代码实现必须符合本文约定的依赖方向和模块边界。
> 最后更新：2026-08-09

---

## 系统边界

```
Android App (Room 文件索引)
    │
    ├── 基线 / Outbox 增量元数据 ──→ 云端文件索引
    │                                    │
    ├── /messages/chat ──→ Agent 编排服务 ──→ DeepSeek API
    │   deviceId + selectedFileUids       │
    │                                    │
    ├── 用户主动上传的附件 ──→ 附件解析服务 (Tika/POI)
    │                                    │
    │                              MySQL + 文件存储
    │                                    │
    │  ←── JSON 回答 / 文件列表 / 结构化计划 ───────┘
    │
    ├── Activity 查询计划 ──→ Room 本地时间线
    │  ←── activityQueryPlanId + activityCandidates
    │
    ├── 用户确认 ──→ Android SAF / Shizuku 本地执行
    │
    └── 执行结果 ──→ 后端记录
```

## 模块职责

### common — 通用组件

- `ApiEnvelope<T>`：统一响应包装，含 code、message、data、requestId、timestamp
- `ApiErrorCode`：错误码枚举
- `GlobalExceptionHandler`：全局异常处理
- `RequestIdFilter`：请求 ID 过滤器（客户端传入则沿用，未传则生成 UUID）
- 分页游标编码/解码工具

### config — 配置

- `SecurityConfig`：Spring Security 配置，JWT 过滤器注册，路径白名单
- `JwtConfig`：JWT 私钥/公钥加载，Nimbus JWTProcessor Bean
- `DeepSeekConfig`：DeepSeek ChatClient Bean，动态 API Key 策略
- `JacksonConfig`：ObjectMapper 配置（蛇形命名等）
- `ThreadPoolConfig`：附件解析线程池
- `CorsConfig`：CORS 配置（测试环境可选开放）

### auth — 鉴权

- 固定账号登录：BCrypt 校验 → 签发 JWT → 保存 Refresh Token 哈希
- 访客会话：按 `SHA-256(installationId + pepper)` 查找或创建 → 签发 Guest JWT
- JWT 刷新：验证 Refresh Token → 轮换（旧 Token 撤销，新 Token 生成）
- 退出：撤销 Refresh Token
- 账号锁定：连续 5 次失败锁定 15 分钟

### user — 用户

- 当前身份查询
- `principalType`：ACCOUNT / GUEST
- 不返回密码或 API Key

### conversation — 对话

- 对话 CRUD（创建、列表、详情、修改标题/归档、删除）
- 消息列表（游标分页）
- 删除对话时：软删除对话 → 级联标记消息 `deleted_at` → 附件进入延迟清理
- 游标分页避免页码漂移
- 所有查询校验主体归属

### attachment — 附件

- 上传：Multipart → 校验大小/MIME/扩展名 → 保存文件（UUID storage key）→ 入队解析
- 解析：Tika 识别格式 → 提取正文 → POI 精细处理（Office）→ 分段 → 更新状态
- 查询：按 `attachmentId` 查询解析状态和元数据
- 删除：软删除 → 撤销访问 → 异步清理物理文件
- 清理定时任务：默认 7 天后物理删除 `deleted_at` 附件
- 限制：单文件最大 20MB，单消息最多 5 个附件，总计不超 50MB

### agent — Agent

- 统一入口：`POST /conversations/{conversationId}/messages/chat`，返回完整 JSON
- 文件查询：按主体和 `deviceId` 查询服务端云端索引，不接收 Android 构造的文件候选元数据
- 精确选择：Android 只回传用户明确选择的 `selectedFileUids`，服务端重新校验设备归属和有效性
- Activity 例外：首次返回受限 `LOCAL_ACTIVITY_QUERY_PLAN`，Android 查询本地时间线后
  通过同一聊天入口提交 `activityQueryPlanId` 和最多 30 条 `activityCandidates`
- Prompt：原始指令 + 上下文消息 + 附件正文 + 服务端可信文件候选 + 工具 JSON Schema
- DeepSeek 调用：动态 Key 选择（ACCOUNT → 服务器 Key，GUEST → 请求头 Key）
- 结构化计划：Jackson 反序列化 → 枚举白名单校验 → 文件 ID 白名单校验 → 参数校验
- 计划状态机：PROPOSED → CONFIRMED → EXECUTING → SUCCEEDED/PARTIAL_SUCCESS/FAILED
- 计划过期：默认 15 分钟
- 幂等：同 `clientMessageId` 重试返回已有结果，不重复调用模型

### usage — 审计

- AI 调用记录：provider、model、operation_type、key_source、token 数、耗时、错误码
- `key_source` 只能记录 `SERVER` 或 `USER_PROVIDED`，不记录 Key 值
- 登录审计：事件类型、脱敏账号、IP 哈希

### infrastructure — 基础设施

- MyBatis-Plus 实体类（`FmUser`、`FmGuestIdentity` 等）
- MyBatis-Plus Mapper 接口
- 存储适配器接口 `AttachmentStorage`（本地文件系统实现，后续可换 MinIO/S3）
- DeepSeek 适配器（封装 Spring AI ChatClient）

## 数据流：统一聊天 → 云端索引查询 → 操作计划 → 执行

```
1. Android: 通过基线与 Outbox 增量同步不含 URI、路径和正文的文件元数据
   → 服务端按主体和设备维护云端索引

2. Android: POST /conversations/{id}/messages/chat
   → {clientMessageId, question, deviceId, selectedFileUids, attachmentIds, ...}

3. 后端: 校验会话和设备归属，按路由从云端索引解析可信候选
   → 构建 Prompt，调用 DeepSeek，严格校验结构化输出
   → 返回 ANSWER / FILE_LIST / CONFIRMATION_REQUIRED

4. 如果路由为 ACTIVITY：首次返回 LOCAL_ACTIVITY_QUERY_PLAN
   → Android 查询 Room 时间线
   → 携带 activityQueryPlanId + activityCandidates 再次调用同一 /messages/chat

5. Android: 展示计划，用户确认
   → POST /agent/plans/{planId}/decision  {decision: CONFIRMED}

6. Android: 使用 clientExecutionId 认领执行权
   → POST /agent/plans/{planId}/execution
   → 后端原子切换 CONFIRMED/PROPOSED → EXECUTING

7. Android: 认领成功后本地逐一执行文件操作
   → POST /agent/plans/{planId}/result
   → {status: SUCCEEDED/PARTIAL_SUCCESS/FAILED, items: [...]}

8. 后端: 更新计划最终状态，记录每项结果
```

## 依赖方向

```
controller ──→ service ──→ mapper
                  │
                  └──→ infrastructure 适配器
```

- Controller 层：接收 HTTP 请求，参数校验，调用 Service，返回响应
- Service 层：业务逻辑，事务管理，调用 Mapper 和基础设施
- Mapper 层：数据库访问（MyBatis-Plus）
- Infrastructure 层：外部系统适配（存储、AI 客户端）

**禁止**：Controller 直接调用 Mapper、Controller 直接调用 DeepSeek Client、Service 之间循环依赖。
## CLEANUP 清理建议架构

清理建议复用统一 Agent 编排链路，但不进入操作计划链路：

```text
聊天请求 → ROUTE(CLEANUP) → CleanupAgent
                         → 可信候选查询（最多 100）
                         → 服务端规则分析（最多 30 条）
                         → FILE_LIST / ANSWER
```

规则结果只保存为消息中的 `SEARCH_RESULT` 文件引用。Android 在候选文件卡片中选择后，携带 `selectedFileUids` 重新请求 `DELETE_FILE`；删除计划、确认和本地执行仍使用既有操作链路。
