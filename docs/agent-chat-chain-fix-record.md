# Agent Chat 与文件查询链路修复记录

## 1. 文档信息

- 记录日期：2026-08-04
- 接口范围：`POST /api/v1/conversations/{conversationId}/messages/chat`
- 关联能力：普通对话、Agent 路由、FIND 文件查询、消息落库、历史文件卡片回放
- 记录口径：仅记录当前代码中已经实际落地的修改；未纳入本轮修改的延期项不在本文中标记为已修复

## 2. 修复后的调用链

```text
JWT 鉴权
  → MessageController.chat
  → AgentChatRequestDTO 参数校验
  → 会话存在性与归属校验
  → 设备 UUID、归属及撤销状态校验
  → ROUTE Agent 识别意图
  → AgentRouteResultParser 严格解析路由结果
  ├─ CHAT Agent：生成普通回答并接入会话记忆
  └─ FIND Agent：提取查询参数、检索云端文件索引、生成文件卡片
       → 用户消息、Assistant 消息、文件引用在事务中落库
  → AgentChatResponseVO + ApiEnvelope 返回客户端
```

## 3. 接口入口与契约问题

### 3.1 修复聊天接口使用零散请求参数、直接返回字符串的问题

原实现通过方法参数接收 `question`、`deviceId` 等字段，并直接返回模型字符串，无法稳定表达路由类型、文件列表或后续扩展数据。

当前实现：

- 使用 `@Valid @RequestBody AgentChatRequestDTO` 接收 JSON 请求体。
- 返回 `ApiEnvelope<AgentChatResponseVO>`，与其他 API 的响应结构保持一致。
- 响应中明确包含 `responseType`、`route`、`answer`、`queryPlan` 和 `files`。
- 继续支持通过 `X-DeepSeek-Api-Key` 请求头为访客请求传入临时 Key。

相关实现：

- `src/main/java/com/filemate/server/controller/MessageController.java`
- `src/main/java/com/filemate/server/domain/dto/AgentChatRequestDTO.java`
- `src/main/java/com/filemate/server/domain/vo/AgentChatResponseVO.java`
- `src/main/java/com/filemate/server/service/IAgentChatService.java`

### 3.2 修复问题文本和设备标识缺少输入校验的问题

当前请求 DTO 已增加以下约束：

- `question` 必填、不得为空白，最大长度为 4000 个字符。
- `deviceId` 必填，并且必须符合 UUID 格式。
- 参数不合法时由统一异常处理返回 `VALIDATION_ERROR`，不会进入 Agent 或数据库链路。

### 3.3 修复首条长问题直接写入会话标题的问题

会话标题原本可能直接使用完整问题，而问题允许达到 4000 个字符，超过数据库标题字段长度时会产生写入异常。

当前实现仅在会话标题为空时更新标题，并在写入前按 Unicode code point 截取前 20 个字符。该处理不会把 emoji 或其他辅助平面字符截断成非法的半个代理对。

相关实现：`src/main/java/com/filemate/server/service/impl/AgentServiceImpl.java`

## 4. 身份、会话与设备归属问题

### 4.1 修复聊天链路没有完整传递登录主体的问题

Agent 调用接口现在显式传递：

- `principalId`
- `principalType`
- 对话公开 UUID
- 设备内部 ID
- 可选的 DeepSeek Key

因此账号用户和访客用户可以沿用同一套接口，同时保持各自的数据隔离规则。

### 4.2 修复未验证会话归属就进入模型调用的问题

在路由模型执行前，`AgentServiceImpl` 会调用 `conversationService.get(...)`：

- 对话不存在或已软删除时返回 `CONVERSATION_NOT_FOUND`。
- 当前主体不是对话所有者时同样按不存在处理，避免泄露其他用户的对话状态。

### 4.3 修复客户端设备 UUID 与数据库内部 ID 混用的问题

新增 `IDeviceResolutionService`，负责在接口边界进行设备身份转换：

- 请求只接收客户端可见的设备 UUID。
- 查询时同时限制账号/访客归属。
- 已撤销设备不会被解析为有效内部 ID。
- 内部查询和关联表仅使用数据库设备主键。
- 返回历史文件卡片时再转换为客户端可见的设备 UUID。

相关实现：

- `src/main/java/com/filemate/server/service/IDeviceResolutionService.java`
- `src/main/java/com/filemate/server/service/impl/DeviceResolutionServiceImpl.java`

## 5. Agent 注册、路由与模型调用问题

### 5.1 修复 AgentService 职责和接口混用的问题

原 `AgentServiceImpl` 同时占用了消息发送服务接口，并包含未实现的 `send`、`stream` 空方法。

当前实现改为专门实现 `IAgentChatService`，聊天路由链路与原有 `/messages`、`/stream` 消息编排链路职责分离，避免 Bean 职责冲突和误注入。

### 5.2 修复 RouteAgent 未注册到 Spring 容器的问题

`RouteAgent` 已增加 `@Component`，可以被 Agent 查找逻辑稳定发现，不再依赖偶然的外部注册。

### 5.3 修复 Agent 只返回裸字符串、上下文信息丢失的问题

`Agent.process(...)` 已改为接收结构化请求和完整调用上下文，并返回 `AgentChatResponseVO`。不同 Agent 可以在统一响应模型下返回普通答案或文件卡片。

相关实现：

- `src/main/java/com/filemate/server/agent/Agent.java`
- `src/main/java/com/filemate/server/agent/AbstractAgent.java`

### 5.4 修复路由结果模糊匹配和静默降级的问题

新增 `AgentRouteResultParser`，只接受完整、大小写一致的枚举名称：

- 允许忽略传输产生的首尾空白。
- 拒绝说明文字、Markdown 代码块、引号、未知值和大小写变体。
- 明确拒绝路由 Agent 返回 `ROUTE` 形成自路由。
- 无效输出统一转换为 `AGENT_OUTPUT_INVALID`。
- 找不到目标 Agent 时不再静默降级到 CHAT，避免文件操作被当作普通聊天处理。

同时更新了路由系统提示词，要求模型只输出一个枚举值，并补充 CHAT、FIND 和禁止 ROUTE 的规则。

相关实现：

- `src/main/java/com/filemate/server/support/agent/AgentRouteResultParser.java`
- `src/main/resources/txt/route-agent-system-message.txt`
- `src/test/java/com/filemate/server/support/agent/AgentRouteResultParserTest.java`

### 5.5 修复路由中间结果污染聊天历史的问题

ROUTE Agent 的枚举输出属于内部控制数据，当前实现不会：

- 写入 `fm_message`；
- 加入 CHAT 会话记忆；
- 作为用户可见回答返回。

只有最终业务 Agent 的用户可见结果才进入消息历史。

### 5.6 修复 DeepSeek 客户端创建和调用异常直接外泄的问题

客户端创建异常与模型调用异常现在统一转换为业务错误：

- 已有 `BusinessException` 保留原错误码，例如 `AI_KEY_REQUIRED`。
- 其他客户端配置异常转换为 `AI_PROVIDER_ERROR`。
- 其他模型调用异常转换为 `AI_PROVIDER_ERROR`，对外只返回脱敏后的统一说明。

### 5.7 补齐 Agent 系统提示词上下文

当前 Agent system prompt 会：

- 将 `{{CURRENT_DATE}}` 替换为上海时区的当前日期。
- 根据会话的 `agentIdentity` 解析表达语气。
- 将 Agent 专属提示词和语气提示词组合后发送给模型。

## 6. FIND 文件查询问题

### 6.1 补齐 FIND Agent 的完整业务实现

新增 `FindAgent`，完成以下流程：

1. 调用模型提取结构化文件搜索参数。
2. 从纯 JSON、Markdown JSON 代码块或带前后说明的响应中提取 JSON 对象。
3. 解析为 `FileSearchParams`。
4. 在当前设备的云端文件索引中查询。
5. 将结果转换为客户端可用的 `AgentFileVO`。
6. 返回 `responseType=FILE_LIST`、`route=FIND` 和匹配数量。

相关实现：`src/main/java/com/filemate/server/agent/FindAgent.java`

### 6.2 修复模型搜索参数异常导致整个接口返回内部错误的问题

对以下模型输出问题增加了用户可理解的兜底回答：

- 输出无法解析为 JSON。
- `action` 不是 `SEARCH`。
- 日期、大小或其他搜索参数不合法。
- 文件查询计划不受支持。

兜底结果仍按最终用户可见消息保存，但不会把模型生成的内部 JSON 写入聊天历史。

### 6.3 修复文件搜索未限定设备和文件有效状态的问题

`FileSearchService` 的所有查询现在强制包含：

- `device_id = 当前已验证设备内部 ID`；
- `deleted_at IS NULL`；
- `is_present = true`。

这避免了跨设备返回结果、返回已软删除索引或返回已经不在设备上的文件。

### 6.4 修复搜索参数缺少边界验证的问题

已增加以下校验：

- 日期必须符合 `yyyy-MM-dd`。
- `dateFrom` 不得晚于 `dateTo`。
- `sizeMin`、`sizeMax` 不得为负数。
- `sizeMin` 不得大于 `sizeMax`。
- 只包含空白关键词或空白目录且没有其他过滤条件时返回空列表，避免意外全表查询。

日期边界统一按 `Asia/Shanghai` 计算，其中结束日期覆盖到当天最后一纳秒。

### 6.5 修复文件类型与关键词筛选能力不足的问题

当前搜索支持：

- 多关键词按文件展示名匹配，并自动去除空值、空白和重复项。
- `image`、`video`、`audio`、`document` 等分类别名。
- 带点或不带点的扩展名，例如 `.pdf`、`pdf`、`csv`、`json`。
- 数据库存储的明确分类名称。
- 父目录展示名或来源类型匹配。
- 文件修改日期和文件大小范围。
- 按修改时间倒序，最多返回 50 条。

相关实现：`src/main/java/com/filemate/server/support/agent/FileSearchService.java`

## 7. 消息持久化与历史文件卡片问题

### 7.1 修复 FIND 最终结果没有完整落库的问题

新增 `persistFinalExchange(...)`，在同一数据库事务中完成：

- 插入 USER 消息。
- 插入回复该 USER 消息的 ASSISTANT 消息。
- 为 Assistant 消息写入文件卡片关联。
- 更新会话消息数、最后消息时间和摘要。

任何一步失败都会回滚该次最终交换，避免出现只有部分文件引用写入的结果。

### 7.2 修复内部查询参数被当作用户消息保存的问题

专业 Agent 的模型原始输出只用于生成搜索参数，不进入聊天历史。数据库只保存：

- 用户原始问题；
- 用户可见的最终回答；
- 最终回答关联的文件卡片快照。

### 7.3 修复文件卡片无法关联历史 Assistant 消息的问题

新增 `fm_message_file_ref` 对应的 PO、Mapper 和读写逻辑。每条引用保存：

- Assistant 消息 ID；
- 设备内部 ID；
- 当前文件索引 ID；
- 稳定的 `fileUid` 快照；
- 文件名快照；
- 引用类型和显示顺序。

相关实现：

- `src/main/java/com/filemate/server/domain/po/FmMessageFileRef.java`
- `src/main/java/com/filemate/server/mapper/FmMessageFileRefMapper.java`
- `src/main/java/com/filemate/server/agent/AbstractAgent.java`

### 7.4 修复历史消息无法恢复文件卡片的问题

`GET /api/v1/conversations/{conversationId}/messages` 在构建 `MessageVO` 时会读取消息的文件引用，并返回 `files` 数组。

解析顺序为：

1. 优先按保存时的文件索引 ID 查询。
2. 原索引不可用时，按 `deviceId + fileUid` 查找当前有效索引。
3. 当前文件仍存在时返回最新元数据。
4. 当前文件已不存在时保留快照文件名，并将 `localFileId` 等实时字段设为 `null`。

这样历史消息不会因为文件索引重建而立即失去卡片，也能让客户端正确显示“文件已删除”。

相关实现：

- `src/main/java/com/filemate/server/service/impl/MessageServiceImpl.java`
- `src/main/java/com/filemate/server/domain/vo/MessageVO.java`
- `src/main/java/com/filemate/server/domain/vo/AgentFileVO.java`

### 7.5 修复会话记忆读取顺序和数据库枚举值不一致的问题

`JdbcChatMemoryRepository` 已调整：

- 先查询最新 100 条消息，再反转为正序提供给模型，避免长对话只读取最旧的 100 条。
- 数据库角色统一使用 `USER`、`ASSISTANT`、`SYSTEM`、`TOOL`。
- `contentType` 统一使用数据库约束支持的 `TEXT`。
- 保存 memory window 时使用事务。
- 不再按“角色 + 内容”进行全会话去重，避免用户在不同轮次发送相同文本时被错误丢弃。

相关实现：`src/main/java/com/filemate/server/memory/JdbcChatMemoryRepository.java`

## 8. API 文档与客户端契约问题

### 8.1 补齐 OpenAPI 中缺失的聊天接口

`openapi.yaml` 已增加：

- `/conversations/{conversationId}/messages/chat` 路径。
- `AgentChatRequest` 请求模型。
- `AgentChatResponse` 响应模型。
- `AgentFile` 文件卡片模型。
- `Message.files` 历史文件卡片字段。
- 400、404 等主要响应契约。

### 8.2 修复客户端无法判断历史文件已删除的问题

OpenAPI 和 Android 接入文档已明确：

- `localFileId` 允许为 `null`。
- `localFileId == null` 或本地 Room 找不到 `fileUid` 时，客户端保留卡片并显示“文件已被删除”。
- 已删除文件不可继续打开或执行文件操作。

相关文档：

- `openapi.yaml`
- `02-api-specification.md`
- `03-android-integration.md`

## 9. 验证记录

### 9.1 自动化测试

2026-08-04 执行：

```powershell
.\mvnw.ps1 test
```

结果：

- 编译成功：193 个主源码文件、26 个测试源码文件。
- 测试总数：86。
- 失败：0。
- 错误：0。
- 跳过：9，均来自需要外部集成环境的 `AuthFlowIntegrationTest`。
- Maven 构建结果：`BUILD SUCCESS`。

### 9.2 新增或扩展的关键测试

- `AgentRouteResultParserTest`：覆盖合法枚举、首尾空白、说明文字、Markdown、大小写变体、未知值和 ROUTE 自路由。
- `OpenApiContractTest`：确认 `AgentFile.localFileId` 不是必填字段，并允许 `integer | null`。

## 10. 主要修改文件索引

| 分类 | 文件 |
| --- | --- |
| Controller | `src/main/java/com/filemate/server/controller/MessageController.java` |
| 请求/响应 | `AgentChatRequestDTO.java`、`AgentChatResponseVO.java`、`AgentFileVO.java`、`MessageVO.java` |
| Agent 编排 | `Agent.java`、`AbstractAgent.java`、`RouteAgent.java`、`FindAgent.java` |
| 路由解析 | `AgentRouteResultParser.java`、`route-agent-system-message.txt` |
| 主业务服务 | `IAgentChatService.java`、`AgentServiceImpl.java` |
| 设备解析 | `IDeviceResolutionService.java`、`DeviceResolutionServiceImpl.java` |
| 文件搜索 | `FileSearchService.java` |
| 消息与文件引用 | `FmMessageFileRef.java`、`FmMessageFileRefMapper.java`、`MessageServiceImpl.java` |
| 会话记忆 | `JdbcChatMemoryRepository.java` |
| 契约与接入文档 | `openapi.yaml`、`02-api-specification.md`、`03-android-integration.md` |
| 测试 | `AgentRouteResultParserTest.java`、`OpenApiContractTest.java` |
