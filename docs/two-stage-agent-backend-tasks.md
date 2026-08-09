# 统一 Agent 聊天与 Activity 两阶段查询

> 状态：当前实现说明
> 更新时间：2026-08-09

## 1. 目标

后端只提供一个聊天写入口：

    POST /api/v1/conversations/{conversationId}/messages/chat

文件查找和文件操作由服务端查询云端文件元数据索引。Android 不解析自然语言文件
条件，也不向聊天接口上传自行组装的文件候选元数据。只有 Activity 时间线查询需要
Android 访问本地 Room，因此保留同一聊天入口内的受限两阶段交互。

## 2. 新版客户端请求

每次聊天请求至少包含 `clientMessageId`、`question` 和 `deviceId`，并可携带：

- `selectedFileUids`：用户明确勾选的稳定文件 UUID，最多 30 个且去重。
- `attachmentIds`：已上传的会话附件，最多 5 个。
- `clientRequestId`、`locale`、`timezone`、`clientNow`：幂等和本地化信息。
- `activityQueryPlanId`、`activityCandidates`：仅用于 Activity 第二阶段。
- `virtualCategories` 和语气设置：当前客户端状态的受限快照。

约束：

- `clientMessageId` 必填且为 UUID，是最终消息交换的幂等键。
- `deviceId` 必填且必须属于当前认证主体。
- 请求不得包含 URI、绝对路径、SAF Tree URI 或文件正文。
- 附件只通过 ID 引用，不在聊天请求中重复传输正文。

## 3. 普通聊天、文件查找和文件操作

    Android /messages/chat
            ↓
    RouteAgent 判断意图
            ├─ CHAT：结合会话和附件直接回答
            ├─ FIND：服务端按主体 + deviceId 查询云端索引
            └─ 文件操作：服务端解析意图并查询可信候选
                             ↓
                  ANSWER / FILE_LIST / CONFIRMATION_REQUIRED

文件相关请求必须遵循以下安全边界：

1. 模型只能生成结构化筛选意图，不能生成 SQL、路径、URI 或可信文件身份。
2. 服务端通过 `FileSearchService` 查询当前主体和设备的云端索引。
3. 用户明确选择时，服务端通过 `OperationTargetResolver` 重新解析
   `selectedFileUids`，不能信任客户端展示缓存。
4. 模型计划只能引用服务端本轮可信候选；越界文件 ID 必须拒绝。
5. 所有文件变更都返回 `CONFIRMATION_REQUIRED`，真实操作由 Android 执行。

## 4. Activity 两阶段流程

Activity 时间线只存在于 Android Room。

### 4.1 第一阶段

Android 首次调用 `/messages/chat`，只提交原始问题和通用请求字段。路由为
`ACTIVITY` 时，后端返回 `responseType=LOCAL_ACTIVITY_QUERY_PLAN` 和
`activityQueryPlan`。

- 计划按认证主体隔离，默认有效期 5 分钟。
- 中间计划响应不创建最终用户消息和助手消息。
- 查询计划只包含枚举、关键词、时间范围、排序和数量，不包含 SQL 或文件路径。

### 4.2 第二阶段

Android 在 Room `file_activities` 执行计划后，再次调用同一个 `/messages/chat`，
复用原 `clientMessageId` 和原始问题，并提交 `activityQueryPlanId` 与最多 30 条
`activityCandidates`。

- 计划 ID 必须存在、未过期、属于当前主体，并与原始问题一致。
- 活动候选只用于本次回答，不持久化手机路径。
- 第二阶段直接进入 `ActivityAgent`，不再次调用路由模型。

## 5. 统一响应类型

| responseType | 用途 | 是否持久化最终消息 |
|---|---|---:|
| `ANSWER` | 普通问答、附件问答或无候选说明 | 是 |
| `FILE_LIST` | 展示服务端云端索引候选，等待用户勾选 | 是 |
| `CONFIRMATION_REQUIRED` | 返回等待用户确认的文件操作计划 | 是 |
| `LOCAL_ACTIVITY_QUERY_PLAN` | Activity 第一阶段受限查询计划 | 否 |

## 6. 幂等与消息持久化

- `clientMessageId` 与规范化请求指纹一起保存。
- 相同 ID、相同请求重试时复用已完成的消息、文件卡片和计划，不再次调用模型。
- 相同 ID、不同请求体必须返回冲突。
- Activity 两阶段复用同一 ID，第二阶段完成最终消息持久化。
- `fm_message_file_ref` 保存服务端文件引用快照，历史会话不依赖 Android 重新上传候选。

## 7. 代码职责

- `AgentController`：聊天、计划决定、执行认领和结果回传入口。
- `AgentServiceImpl`：统一聊天编排、请求幂等和 Activity 第二阶段短路。
- `RouteAgent`：确定 CHAT、FIND、ACTIVITY 或具体文件操作路由。
- `FileSearchService`：服务端云端索引查询。
- `OperationTargetResolver`：按稳定 UID 解析用户明确选择。
- `AgentPlanOutputValidator`：计划动作、参数和候选白名单校验。
- `ActivityQueryPlanCache`：Activity 查询计划的主体隔离和短期缓存。
- `OperationPlanPersistenceService`：最终消息、文件引用和操作计划持久化。

## 8. 验收标准

- 普通聊天、文件查找和文件操作只调用 `/messages/chat`。
- 文件查询不依赖 Android 解析自然语言或上传文件候选元数据。
- `selectedFileUids` 跨主体、跨设备、重复或失效时被拒绝。
- Activity 两次请求使用同一聊天入口，计划不能跨主体或过期复用。
- 相同 `clientMessageId` 重试不产生重复消息、重复计划或重复 AI 调用。
- 文件变更未经用户确认不能进入执行状态。
- 请求、日志和数据库中不出现 Android URI、绝对路径或用户 API Key。
