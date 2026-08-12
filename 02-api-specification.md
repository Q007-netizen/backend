# REST 接口规范

## 1. 通用约定

### 1.1 基础地址

- 本地真机：`http://<电脑局域网IP>:8080/api/v1`
- Android 模拟器：`http://10.0.2.2:8080/api/v1`
- Cloudflare Tunnel：`https://balloon-circulation-surrey-reaction.trycloudflare.com/api/v1`
- 云测试：`https://api-test.example.com/api/v1`

正式和云测试环境必须使用 HTTPS。时间统一使用 UTC ISO-8601，例如 `2026-07-15T10:20:30.123Z`。

### 1.2 通用请求头

| Header | 必填 | 说明 |
|---|---:|---|
| `Authorization: Bearer <token>` | 是 | 固定账号或访客 JWT |
| `X-Request-Id` | 否 | 客户端生成 UUID；未传时服务端生成 |
| `X-Client-Version` | 是 | 例如 `android/0.1.0(1)` |
| `X-Device-Name` | 否 | 仅用于登录设备展示，不传硬件唯一标识 |
| `X-DeepSeek-Api-Key` | 访客 AI 请求必填 | 后端只在当前请求内使用，禁止记录 |

### 1.3 普通响应

成功：

```json
{
  "code": "OK",
  "message": "success",
  "data": {},
  "requestId": "08b5e87f-9265-4e54-a362-ff1d3a52ae91",
  "timestamp": "2026-07-15T10:20:30.123Z"
}
```

失败：

```json
{
  "code": "ATTACHMENT_TOO_LARGE",
  "message": "单个附件不能超过 20 MB",
  "details": {"maxBytes": 20971520},
  "requestId": "08b5e87f-9265-4e54-a362-ff1d3a52ae91",
  "timestamp": "2026-07-15T10:20:30.123Z"
}
```

### 1.4 分页

对话和消息使用游标分页，避免新增数据导致页码漂移：

```json
{
  "items": [],
  "nextCursor": "eyJpZCI6MTIzLCJ0aW1lIjoiLi4uIn0",
  "hasMore": false
}
```

`limit` 默认 20，最大 100。游标是服务端不透明值，客户端不得解析。

### 1.5 认证类型

JWT 中至少包含：

```json
{
  "sub": "42",
  "principalType": "ACCOUNT",
  "scope": ["conversation:read", "conversation:write", "agent:use"],
  "jti": "uuid",
  "iat": 1784110000,
  "exp": 1784117200
}
```

`principalType` 为 `ACCOUNT` 或 `GUEST`。任何数据查询都必须同时校验主体类型和主体 ID。

## 2. 鉴权接口

### 2.1 固定账号登录

`POST /auth/login`

```json
{
  "username": "tester01",
  "password": "用户输入的密码",
  "installationId": "Android 首次安装生成的 UUID",
  "deviceName": "HONOR Android 15"
}
```

响应：

```json
{
  "code": "OK",
  "data": {
    "tokenType": "Bearer",
    "accessToken": "eyJ...",
    "accessTokenExpiresIn": 7200,
    "refreshToken": "一次性随机字符串",
    "refreshTokenExpiresIn": 2592000,
    "principalType": "ACCOUNT",
    "displayName": "测试用户 01",
    "usesServerAiKey": true
  }
}
```

规则：连续 5 次失败后账号锁定 15 分钟；响应不得区分“账号不存在”和“密码错误”。

### 2.2 创建/恢复访客身份

`POST /auth/guest-session`

```json
{
  "installationId": "本机随机 UUID",
  "deviceName": "Android Device"
}
```

响应结构与登录相同，但 `principalType=GUEST`、`usesServerAiKey=false`。访客 Token 仅代表对话数据归属，不代表可以使用服务器 DeepSeek Key。

### 2.3 刷新 Token

`POST /auth/refresh`

```json
{"refreshToken":"当前 refresh token"}
```

每次刷新必须轮换 Refresh Token：旧 Token 立即撤销，新 Token 只在本次响应出现一次。

### 2.4 退出

`POST /auth/logout`

```json
{"refreshToken":"当前 refresh token"}
```

服务端撤销对应 Refresh Token。Access Token 保持短时有效，客户端必须立即清除。

### 2.5 当前身份

`GET /users/me`

返回主体类型、显示名、是否使用服务器 AI Key，不返回密码或 Key。

## 3. 对话接口

### 3.1 创建对话

`POST /conversations`

```json
{
  "title": "毕业档案分析",
  "model": "deepseek-v4-flash"
}
```

`title` 可不传，后端在第一轮回答后生成。客户端传入的模型只能从服务端白名单中选择。

### 3.2 对话列表

`GET /conversations?cursor=&limit=20`

条目字段：`id`、`title`、`model`、`lastMessagePreview`、`lastMessageAt`、`messageCount`、`attachmentCount`。

### 3.3 对话详情

`GET /conversations/{conversationId}`

### 3.4 修改对话

`PATCH /conversations/{conversationId}`

修改标题：

```json
{"title":"新的标题"}
```

归档或取消归档：

```json
{"status":"ARCHIVED"}
```

两个字段可以同时传，也可以只传一个。至少需要传一个字段，否则返回 `VALIDATION_ERROR`。

### 3.5 删除对话

`DELETE /conversations/{conversationId}`

执行软删除；立即禁止查询，附件在默认 7 天宽限期后物理清理。

### 3.6 消息列表

`GET /conversations/{conversationId}/messages?cursor=&limit=50`

消息对象：

```json
{
  "id": "7f5d3b82-8e4d-4ca3-b4be-4d915d724ad2",
  "role": "ASSISTANT",
  "content": "这份文件主要说明……",
  "contentType": "MARKDOWN",
  "status": "COMPLETED",
  "attachments": [],
  "plan": null,
  "files": [
    {
      "fileUid": "7c2f2b3d-6b7b-4b08-8f1c-24fc68e8f8a2",
      "deviceId": "8b2f4e5a-7d25-4de1-a9a3-9e8d3d1b0b51",
      "localFileId": 1201,
      "displayName": "档案转递说明.pdf",
      "extension": "pdf",
      "category": "PDF",
      "sizeBytes": 128430,
      "modifiedAtMillis": 1752575400000,
      "parentDisplayName": "Documents"
    }
  ],
  "createdAt": "2026-07-15T10:30:00Z"
}
```

`files` 在 FIND 搜索结果、DELETE_FILE 候选结果和删除计划目标中包含文件卡片；普通聊天消息返回空数组。
`localFileId` 可能为 `null`，表示云端索引中已没有对应的本地索引记录，客户端应将该卡片显示为“文件已被删除”。

### 3.7 统一智能体聊天入口与本地操作计划

`POST /conversations/{conversationId}/messages/chat`

自然语言首次请求：

```json
{
  "question": "删除上周的周报",
  "deviceId": "8b2f4e5a-7d25-4de1-a9a3-9e8d3d1b0b51"
}
```

多个文件存在歧义时返回 `responseType=FILE_LIST`、`route=DELETE_FILE` 和候选文件，且不创建计划。用户选择候选后再次请求：

```json
{
  "question": "删除选中的文件",
  "deviceId": "8b2f4e5a-7d25-4de1-a9a3-9e8d3d1b0b51",
  "selectedFileUids": [
    "7c2f2b3d-6b7b-4b08-8f1c-24fc68e8f8a2"
  ]
}
```

- `selectedFileUids` 最多 30 个、不可重复，只能用于明确的 `DELETE_FILE`、`RENAME`、`MOVE`、`FAVORITE` 或 `CATEGORY` 请求。
- 后端按当前主体和当前设备重新解析全部 UID；任一文件不存在、已删除、不可执行或不属于当前设备时，整体返回 `VALIDATION_ERROR`。
- 安全目标返回 `responseType=CONFIRMATION_REQUIRED`，同时携带 `files` 和 `plan`。
- DELETE_FILE 计划固定为 `MOVE_TO_TRASH`、`parameters={}`、`requiresConfirmation=true`，有效期 15 分钟。
- 后端只生成计划，不访问设备文件系统；真实文件由 Android 确认后移入安全回收站。

同一入口已启用 `FIND`、`ACTIVITY`、`RENAME`、`MOVE`、`DELETE_FILE`、`FAVORITE`、`CATEGORY` 和 `CHAT`。`COPY`、`MKDIR`、`DELETE_DIR` 仍保留服务端枚举以兼容历史数据，但不在路由可用列表中；若内部路由意外返回未注册智能体，接口返回 `AGENT_NOT_SUPPORTED`，不返回 500。

`ACTIVITY` 请求可附带以下上下文字段：

```json
{
  "question": "查询昨天查看过的文件",
  "deviceId": "8b2f4e5a-7d25-4de1-a9a3-9e8d3d1b0b51",
  "clientRequestId": "bb3752c8-d89a-46cc-aee4-f85e0fdcc9bd",
  "locale": "zh-CN",
  "timezone": "Asia/Shanghai",
  "clientNow": "2026-08-05T10:00:00+08:00"
}
```

首次响应为 `responseType=LOCAL_ACTIVITY_QUERY_PLAN`、`route=ACTIVITY`，计划位于 `activityQueryPlan`。Android 在本地 `file_activities` 执行，再调用同一个 `POST /messages/chat`，复用原始问题和 `clientMessageId`，提交 `activityQueryPlanId` 与最多 30 条 `activityCandidates`。该中间计划不写入消息表。

`CATEGORY` 请求可附带最多 100 条 `virtualCategories` 最小快照，每项只包含 `categoryId`、`categoryName`、`fileCount`。后端据此校验分类存在性及 ID/名称一致性；真实分类创建与成员更新仍由 Android 本地原子执行。

### 3.4 统一聊天幂等、附件与最终消息

当前 Android 调用 `/messages/chat` 时同时发送：

- `clientMessageId`：每个逻辑消息固定 UUID，网络重试必须复用；同 ID 同指纹重放原响应，同 ID 不同指纹返回 `DUPLICATE_CLIENT_MESSAGE`。
- `attachmentIds`：最多 5 个，仅允许当前会话中 `READY` 或 `TRUNCATED` 且尚未关联其他消息的附件。
- `assistantTone`、`customToneInstruction`：只影响最终可见文本，不参与 ROUTE 与结构化意图 JSON。

最终响应同时返回 `userMessageId` 和完整 `assistantMessage`；`answer/files/plan/activityQueryPlan` 为兼容字段继续保留。`LOCAL_ACTIVITY_QUERY_PLAN` 是中间结果，不写消息，因此两个消息字段为空；Android 提交活动候选（包括空数组）后才生成最终消息。

附件摘要是不可信只读上下文，不能提供文件 UID、本地 ID、路径、URI、操作类型或确认状态。真实操作目标只来自当前主体、当前设备的云端索引和 `selectedFileUids`。

### 3.5 账号与访客文件索引

设备注册、基线、增量、同步状态及设备查询同时支持 `ACCOUNT` 与 `GUEST`。账号所有权固定为 `userId=<principalId> AND guestId IS NULL`；访客固定为 `guestId=<principalId> AND userId IS NULL`。其他主体类型直接拒绝，不得回退成访客条件。

## 4. 附件接口

### 4.1 上传附件

`POST /conversations/{conversationId}/attachments`

Content-Type：`multipart/form-data`

| Part | 类型 | 说明 |
|---|---|---|
| `file` | binary | 必填，单文件最大 20 MB |
| `clientAttachmentId` | string | 必填，Android UUID，用于重试去重 |

响应：

```json
{
  "code": "OK",
  "data": {
    "attachmentId": "1578c37e-7a13-42b2-b1cb-ce982f30aa90",
    "fileName": "毕业生档案转递11问.doc",
    "mimeType": "application/msword",
    "sizeBytes": 128430,
    "sha256": "...",
    "parseStatus": "QUEUED"
  }
}
```

同一主体、同一 `clientAttachmentId` 的重试必须返回原结果，不得重复保存。

附件在写入存储和进入异步解析队列前执行以下校验：

- 文件不能为空，文件名最长 255 个字符且不能包含路径、控制字符或非法字符。
- 单文件最大 20 MB；Spring Multipart 提前拒绝的超大请求同样返回统一错误码。
- 真实类型以 Tika 检测结果为准，不直接信任 Android 声明的 MIME。
- 支持 PDF、Word、Excel、PPT、TXT、Markdown、CSV、JSON、XML 和 YAML。
- 已知扩展名与真实内容家族不一致时拒绝，不把伪装文件送入解析线程池。

| code | HTTP | 说明 |
|---|---:|---|
| `ATTACHMENT_EMPTY` | 400 | 文件内容为空 |
| `ATTACHMENT_INVALID_FILENAME` | 400 | 文件名为空、过长或包含非法字符 |
| `ATTACHMENT_TOO_LARGE` | 413 | 文件超过大小限制 |
| `ATTACHMENT_TYPE_MISMATCH` | 415 | 文件内容与扩展名不一致 |
| `ATTACHMENT_TYPE_UNSUPPORTED` | 415 | 当前格式不支持正文解析 |

### 4.2 查询解析状态

`GET /attachments/{attachmentId}`

`parseStatus` 枚举：

- `QUEUED`
- `PARSING`
- `READY`
- `TRUNCATED`
- `UNSUPPORTED`
- `FAILED`
- `DELETED`

READY/TRUNCATED 时额外返回 `extractedChars`、`chunkCount`、`summaryPreview`。

### 4.3 删除附件

`DELETE /attachments/{attachmentId}`

附件属于已完成消息时仍可删除文件和解析正文，但历史消息中保留“附件已删除”的元数据占位。

## 5. Activity 本地时间线两阶段

### 5.1 获取本地活动查询计划

统一调用 `POST /conversations/{conversationId}/messages/chat`：

```json
{
  "clientMessageId": "6cf28f75-5a3c-4dd8-8e75-d847a8756d4d",
  "question": "查询昨天查看过的文件",
  "deviceId": "8b2f4e5a-7d25-4de1-a9a3-9e8d3d1b0b51",
  "clientRequestId": "6cf28f75-5a3c-4dd8-8e75-d847a8756d4d",
  "locale": "zh-CN",
  "timezone": "Asia/Shanghai",
  "clientNow": "2026-08-08T10:00:00+08:00"
}
```

服务端返回 `responseType=LOCAL_ACTIVITY_QUERY_PLAN` 和 `activityQueryPlan`。
该中间结果不创建会话消息。Android 必须按计划在本地
`file_activities` 查询，最多保留 30 条记录。

### 5.2 提交本地查询结果

第二阶段仍调用同一个 `POST /conversations/{conversationId}/messages/chat`，
并复用第一阶段的 `clientMessageId`、问题和设备：

```json
{
  "clientMessageId": "6cf28f75-5a3c-4dd8-8e75-d847a8756d4d",
  "question": "查询昨天查看过的文件",
  "deviceId": "8b2f4e5a-7d25-4de1-a9a3-9e8d3d1b0b51",
  "activityQueryPlanId": "79b455f8-2604-4afd-b1fd-bc4dfa0f04b8",
  "activityCandidates": [
    {
      "activityId": 1201,
      "action": "打开",
      "fileName": "周报.pdf",
      "detail": "手动打开",
      "occurredAtMillis": 1786118400000,
      "localFileId": 42,
      "source": "MANUAL"
    }
  ]
}
```

- `activityCandidates` 允许为空，表示本地没有匹配记录。
- 计划 ID 必须属于当前主体、未过期，且第二阶段问题必须与第一阶段一致。
- 传入 `activityQueryPlanId` 后服务端直接进入 Activity 智能体，不再调用路由模型。
- 最终回答和可解析的文件卡片原子写入消息历史；完整手机路径和时间线数据不持久化。
- 旧 `POST /messages`、`POST /messages/stream`、`/agent/file-query-plans` 和
  `/agent/activity-query-plans` 已移除。

### 5.3 API Key 选择

- `ACCOUNT`：忽略客户端传入的 `X-DeepSeek-Api-Key`，只用服务器 Key。
- `GUEST`：必须提供 `X-DeepSeek-Api-Key`；缺失返回 `AI_KEY_REQUIRED`。
- Key 无效映射为 `AI_KEY_INVALID`，响应和日志中不得回显 Key。

## 6. 计划确认与结果回传

### 6.1 提交用户决定

`POST /agent/plans/{planId}/decision`

```json
{
  "decision": "CONFIRMED",
  "decidedAt": "2026-07-15T10:35:00Z"
}
```

`decision` 为 `CONFIRMED` 或 `REJECTED`。过期计划返回 `PLAN_EXPIRED`。

### 6.2 开始本地执行

`POST /agent/plans/{planId}/execution`

```json
{
  "clientExecutionId": "75f6a934-2f56-4cf0-8ddb-c964fd5138a0"
}
```

Android 必须在修改真实文件前调用该接口。后端使用条件更新将
`CONFIRMED`（无需确认的计划为 `PROPOSED`）切换到 `EXECUTING`：

- 同一个 `clientExecutionId` 重试返回成功，允许客户端继续本次执行。
- 不同 `clientExecutionId` 不能接管已进入 `EXECUTING` 的计划，返回
  `PLAN_EXECUTION_CLAIMED`。
- 已拒绝、过期或已经完成的计划不能重新开始执行。
- 未获得 `executionGranted=true` 时，Android 不得修改本地文件。

### 6.3 回传本地执行结果

`POST /agent/plans/{planId}/result`

```json
{
  "status": "PARTIAL_SUCCESS",
  "items": [
    {"localFileId":1201,"success":true},
    {"localFileId":1202,"success":false,"errorCode":"ANDROID_PERMISSION_DENIED","message":"没有目录写入权限"}
  ],
  "completedAt": "2026-07-15T10:36:00Z"
}
```

后端只记录结果，不重复执行文件操作。

`items[].errorCode` 是 Android 本地执行结果，不是接口本身的 HTTP 错误码。建议固定为：

| errorCode | 场景 |
|---|---|
| `FILE_NOT_FOUND` | 执行前发现文件已不存在 |
| `FILE_VERSION_CHANGED` | 计划生成后本地文件版本发生变化 |
| `PERMISSION_DENIED` | SAF、完整文件访问或 Shizuku 权限不足 |
| `NAME_CONFLICT` | 重命名目标目录已有同名文件 |
| `INVALID_FILE_NAME` | 新文件名不符合平台约束 |
| `STORAGE_FULL` | 回收站安全副本或移动所需空间不足 |
| `FILE_BUSY` | 文件正在被其他应用占用 |
| `USER_CANCELLED` | 用户取消系统目录选择 |
| `UNSUPPORTED_PROVIDER` | DocumentsProvider 或文件提供方不支持操作 |
| `CATEGORY_NOT_FOUND` | 目标虚拟分类已不存在 |
| `INVALID_PLAN` | 操作计划缺少必要参数 |
| `OPERATION_FAILED` | 未分类的本地执行失败 |

后端必须校验回传的文件 ID 与计划项一致，但不应把这些本地错误转换成整个 result 请求失败。

## 7. 健康检查

- `GET /actuator/health/liveness`：进程存活。
- `GET /actuator/health/readiness`：MySQL、存储目录可写；不强制实时探测 DeepSeek。
- Actuator 其他端点不对公网开放。

## 8. 错误码

| HTTP | code | 场景 |
|---:|---|---|
| 400 | `VALIDATION_ERROR` | 字段不合法 |
| 401 | `AUTH_REQUIRED` | 缺少或无效 Access Token |
| 401 | `LOGIN_FAILED` | 账号或密码错误 |
| 401 | `REFRESH_TOKEN_INVALID` | Refresh Token 失效 |
| 403 | `ACCESS_DENIED` | 访问其他主体的数据 |
| 404 | `CONVERSATION_NOT_FOUND` | 对话不存在或不属于当前主体 |
| 404 | `ATTACHMENT_NOT_FOUND` | 附件不存在 |
| 409 | `DUPLICATE_CLIENT_MESSAGE` | 幂等键冲突且请求内容不同 |
| 409 | `ATTACHMENT_NOT_READY` | 附件仍在解析 |
| 410 | `PLAN_EXPIRED` | 操作计划已过期 |
| 413 | `ATTACHMENT_TOO_LARGE` | 文件或总上传超限 |
| 415 | `ATTACHMENT_TYPE_UNSUPPORTED` | 格式不支持 |
| 422 | `ATTACHMENT_PARSE_FAILED` | 正文提取失败 |
| 429 | `RATE_LIMITED` | 请求过于频繁 |
| 400 | `AI_KEY_REQUIRED` | 访客未提供 Key |
| 401 | `AI_KEY_INVALID` | DeepSeek Key 无效 |
| 429 | `AI_PROVIDER_RATE_LIMITED` | DeepSeek 限流 |
| 502 | `AI_PROVIDER_ERROR` | DeepSeek 返回异常 |
| 504 | `AI_PROVIDER_TIMEOUT` | DeepSeek 超时 |
| 500 | `AGENT_OUTPUT_INVALID` | 模型结构化结果校验失败 |
| 500 | `INTERNAL_ERROR` | 未分类内部异常 |

## 9. 限流建议

| 主体 | 接口 | P0 限制 |
|---|---|---:|
| 登录账号 | AI 消息 | 30 次/分钟，300 次/天 |
| 访客 | AI 消息 | 15 次/分钟，使用自己的 Key |
| 任意主体 | 上传 | 10 个/分钟 |
| 任意 IP | 登录 | 10 次/分钟 |

限制值必须配置化。达到限制时返回 `Retry-After`。
### CLEANUP 接口语义补充

- 请求通过 `POST /conversations/{conversationId}/messages/chat` 进入，模型只能提取时间范围、时间基准、文件类型、目录、最小大小和数量。
- `MODIFIED_AT` 按修改时间筛选，`DISCOVERED_AT` 按索引发现时间筛选；自然日范围由服务端依据 `timezone` 和 `clientNow` 计算。
- 服务端最多查询 100 个可信候选，规则引擎最多返回 30 个建议。候选必须属于当前主体和当前设备，且仍存在、未软删除并具备有效 `fileUid` 与 `localFileId`。
- 建议结果返回 `responseType=FILE_LIST`、`route=CLEANUP`、`plan=null`；没有建议时返回 `responseType=ANSWER`、`plan=null`。
- CLEANUP 不创建 `FmAgentPlan`、不要求确认、不直接删除文件。Android 选择文件后以 `selectedFileUids` 重新请求 `DELETE_FILE`，由 DELETE_FILE 生成 `MOVE_TO_TRASH` 确认计划。
