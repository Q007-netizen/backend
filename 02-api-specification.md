# REST 与 SSE 接口规范

## 1. 通用约定

### 1.1 基础地址

- 本地真机：`http://<电脑局域网IP>:8080/api/v1`
- Android 模拟器：`http://10.0.2.2:8080/api/v1`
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

首次响应为 `responseType=LOCAL_ACTIVITY_QUERY_PLAN`、`route=ACTIVITY`，计划位于 `activityQueryPlan`。Android 在本地 `file_activities` 执行，再使用现有 `POST /messages` 提交 `activityQueryPlanId` 和最多 30 条 `activityCandidates`。该中间计划不写入消息表。

`CATEGORY` 请求可附带最多 100 条 `virtualCategories` 最小快照，每项只包含 `categoryId`、`categoryName`、`fileCount`。后端据此校验分类存在性及 ID/名称一致性；真实分类创建与成员更新仍由 Android 本地原子执行。

### 3.4 统一聊天幂等、附件与最终消息

新 Android 调用 `/messages/chat` 时同时发送：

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

## 5. 两阶段 Agent 接口

### 5.1 第一阶段：生成本地文件查询计划

`POST /agent/file-query-plans`

第一阶段只把自然语言转换为 Android Room 可执行的受限查询条件，不创建对话，
也不得写入 `fm_message`。

```json
{
  "clientRequestId": "6cf28f75-5a3c-4dd8-8e75-d847a8756d4d",
  "content": "帮我找一下最近的五张图片",
  "locale": "zh-CN",
  "timezone": "Asia/Shanghai",
  "clientNow": "2026-07-28T16:10:00+08:00"
}
```

响应 `data`：

```json
{
  "queryPlanId": "67c9117f-e796-4a27-89fa-34729f06630a",
  "intent": "SEARCH",
  "keywords": [],
  "categories": ["IMAGE"],
  "source": null,
  "modifiedAfterMillis": null,
  "modifiedBeforeMillis": null,
  "minimumSizeBytes": null,
  "maximumSizeBytes": null,
  "favoriteOnly": false,
  "sortField": "MODIFIED_AT",
  "sortDirection": "DESC",
  "limit": 5,
  "confidence": 0.98
}
```

约束：

- `clientRequestId` 使用 UUID；同一主体在 5 分钟 TTL 内重试复用原结果。
- `content` 最大 2,000 字符；`timezone` 必须是合法 `ZoneId`，
  `clientNow` 必须是 ISO-8601 时间。
- `limit` 输入只接受 1～50，返回给 Android 时最大归一化为 30。
- 未知枚举、反向时间/大小范围以及 SQL、URI、路径直接拒绝。
- 缓存按主体隔离，不保存 DeepSeek API Key。

### 5.1.1 第一阶段：生成本地时间线查询计划

`POST /agent/activity-query-plans`

用于“最近打开的三个 PDF”“昨天从 QQ 新增的文件”“本周移动过哪些文件”等
活动历史问题。请求体与文件查询计划一致，返回示例：

```json
{
  "activityQueryPlanId": "79b455f8-2604-4afd-b1fd-bc4dfa0f04b8",
  "keywords": [],
  "actions": ["OPENED"],
  "sources": [],
  "categories": ["PDF"],
  "occurredAfterMillis": null,
  "occurredBeforeMillis": null,
  "sortDirection": "DESC",
  "limit": 3,
  "confidence": 0.96
}
```

Android 必须在本地 `file_activities` 执行该计划。第二阶段通过
`activityQueryPlanId` 和最多 30 条 `activityCandidates` 把命中摘要交给
Agent；有关联且仍存在的文件同时放入 `candidateFiles`。后端不得保存完整时间线，
也不得根据文件名猜测不存在的活动。

### 5.2 第二阶段：非流式发送

`POST /conversations/{conversationId}/messages`

```json
{
  "clientMessageId": "Android 生成的 UUID",
  "content": "总结附件，并找到手机里相关的 PDF",
  "queryPlanId": "67c9117f-e796-4a27-89fa-34729f06630a",
  "attachmentIds": ["1578c37e-7a13-42b2-b1cb-ce982f30aa90"],
  "candidateFiles": [
    {
      "localId": 1201,
      "displayName": "档案转递说明.pdf",
      "mimeType": "application/pdf",
      "sizeBytes": 1048576,
      "modifiedAtMillis": 1784100000000,
      "category": "PDF",
      "favorite": false,
      "note": "毕业材料",
      "parentDisplayName": "Download"
    }
  ],
  "assistantTone": "HUMOROUS",
  "customToneInstruction": null,
  "responseMode": "ANSWER_AND_PLAN"
}
```

限制：候选文件最多 30 个；只发送 Android 按第一阶段计划实际查询得到的候选项。
后端不得要求 Android 上传完整索引。

第二阶段新增字段：

| 字段 | 必填 | 限制 | 说明 |
|---|---:|---|---|
| `queryPlanId` | 否 | UUID、5 分钟有效 | 第一阶段返回的计划 ID；提供后必须存在、未过期且属于当前主体 |
| `assistantTone` | 否 | `FRIENDLY/HUMOROUS/PLAYFUL/PROFESSIONAL/CONCISE/CUSTOM` | 本次回复语气；旧客户端缺省为 `HUMOROUS` |
| `customToneInstruction` | 否 | 最多 300 字符 | `assistantTone=CUSTOM` 时使用，仅控制表达方式 |

`queryPlanId` 保持可选以兼容旧版 Android。提供后，第二阶段 Prompt 同时包含
原始命令、已校验查询计划和实际候选文件。`contextFileIds`、`virtualCategories`
仍属于后续扩展，当前接口尚未开放。

自定义语气不能覆盖候选文件边界、危险操作确认、工具范围和结构化 JSON 输出规则。

`AgentPlan.action` 的完整枚举必须固定为：

- `SEARCH`
- `RENAME`
- `MOVE`
- `MOVE_TO_TRASH`
- `TOGGLE_FAVORITE`
- `CREATE_VIRTUAL_CATEGORY`
- `ADD_TO_VIRTUAL_CATEGORY`
- `REMOVE_FROM_VIRTUAL_CATEGORY`
- `CLEANUP_SUGGESTION`
- `ANSWER_ONLY`

现有 Android `AgentOperationPlan.Action` 只有部分枚举，对接后端前必须扩充，并为未来服务端新增值提供 `UNKNOWN` 兼容分支。

#### 通用文件操作计划约束

- `affectedFileIds` 必须去重、最多 30 个，并且全部属于本轮可信候选文件；只有 `CREATE_VIRTUAL_CATEGORY` 允许为空。
- `RENAME`、`MOVE`、`MOVE_TO_TRASH`、`TOGGLE_FAVORITE`、`CREATE_VIRTUAL_CATEGORY`、`ADD_TO_VIRTUAL_CATEGORY`、`REMOVE_FROM_VIRTUAL_CATEGORY` 必须由后端强制设置 `requiresConfirmation=true`。
- 只读查询不得伪装成变更动作；变更动作也不得以 `SEARCH` 绕过确认。
- 后端必须按 Action 使用独立参数校验器，不能只接受任意 `Map<String,Object>` 后原样下发。
- 参数校验失败统一返回 `AGENT_OUTPUT_INVALID`，不得让 Android 尝试执行不完整计划。

#### `TOGGLE_FAVORITE` 参数约定

Action 名称保留兼容性，但语义是“设置目标收藏状态”，不是无条件反转：

```json
{
  "action": "TOGGLE_FAVORITE",
  "summary": "收藏 2 个简历文件",
  "affectedFileIds": [1201, 1202],
  "parameters": {
    "favorite": true
  },
  "requiresConfirmation": true
}
```

- `favorite` 必填，类型为 boolean。
- `true` 表示收藏，`false` 表示取消收藏。
- Android 当前状态已经等于目标状态时返回成功，保证重试幂等。

#### `RENAME` 参数约定

P1 每个重命名计划只允许一个文件：

```json
{
  "action": "RENAME",
  "summary": "将简历重命名为“张三-简历-2026.pdf”",
  "affectedFileIds": [1201],
  "parameters": {
    "newName": "张三-简历-2026.pdf"
  },
  "requiresConfirmation": true
}
```

- `affectedFileIds` 必须恰好包含一个 ID。
- `newName` 必填，去除首尾空格后长度为 1～255。
- `newName` 不得包含 `/`、`\`、NUL、控制字符，不得为 `.` 或 `..`。
- 多文件重命名需要后续独立批量命名协议；P1 遇到该请求时应追问命名规则，不得把同一名称应用到多个文件。

#### `MOVE_TO_TRASH` 参数约定

```json
{
  "action": "MOVE_TO_TRASH",
  "summary": "将 2 个简历文件移入回收站",
  "affectedFileIds": [1201, 1202],
  "parameters": {},
  "requiresConfirmation": true
}
```

- 参数必须为空对象。
- 该动作仅表示移入 FileMate 本地回收站，不表示永久删除。
- 后端不得提供永久删除 Action；永久删除只能在 Android 回收站页面进行。

#### `MOVE` 参数约定

```json
{
  "action": "MOVE",
  "summary": "将 2 个文件移动到用户选择的目录",
  "affectedFileIds": [1201, 1202],
  "parameters": {
    "targetMode": "USER_PICKER"
  },
  "requiresConfirmation": true
}
```

- `targetMode` 固定为 `USER_PICKER`。
- 请求和计划中禁止出现 `targetTreeUri`、`content://` URI 或真实私有目录路径。
- Android 在确认后通过系统目录选择器获得目标位置；后端只接收成功/失败回执。

#### `CREATE_VIRTUAL_CATEGORY` 参数约定

创建空分类不需要文件目标：

```json
{
  "action": "CREATE_VIRTUAL_CATEGORY",
  "summary": "创建虚拟分类“简历”",
  "affectedFileIds": [],
  "parameters": {"categoryName": "简历"},
  "requiresConfirmation": true
}
```

- 分类名称去除首尾空格后为 1～20 个字符，同名比较忽略大小写。
- Android 执行结果的 `items` 必须为空，状态只允许 `SUCCEEDED` 或 `FAILED`。
- 失败时计划级 `errorCode` 必填，可选 `message`；该动作没有逐文件错误项。

#### `ADD_TO_VIRTUAL_CATEGORY` 参数约定

向已有或待创建的虚拟分类添加文件时，计划必须使用：

```json
{
  "action": "ADD_TO_VIRTUAL_CATEGORY",
  "summary": "新建“简历”分类并加入 2 个文件",
  "reason": "用户要求集中管理已找到的简历文件",
  "affectedFileIds": [1201, 1202],
  "parameters": {
    "categoryId": null,
    "categoryName": "简历",
    "createIfMissing": true
  },
  "requiresConfirmation": true
}
```

规则：

- `categoryName` 必填，去除首尾空格后长度为 1～20。
- `categoryId` 可选；有值时必须存在于本轮 `virtualCategories`，且名称必须一致。
- `createIfMissing=true` 表示 Android 可以在用户确认后创建分类；后端自身不得创建本地分类。
- `createIfMissing=false` 且没有匹配分类时，Agent 应询问用户或返回不可执行说明，不得生成虚假分类 ID。
- `affectedFileIds` 必须非空，且全部来自本轮 `candidateFiles`。
- `selectedFileUids` 非空时，服务端只使用这些可信目标，不得把其他候选文件加入计划。
- 后端无条件将本动作的 `requiresConfirmation` 规范化为 `true`。

响应：

```json
{
  "code": "OK",
  "data": {
    "userMessageId": "...",
    "assistantMessage": {
      "id": "...",
      "content": "附件主要回答了档案寄送方式……",
      "contentType": "MARKDOWN"
    },
    "plan": {
      "planId": "...",
      "action": "SEARCH",
      "summary": "展示 1 个相关 PDF",
      "reason": "文件名和备注与附件主题一致",
      "affectedFileIds": [1201],
      "parameters": {},
      "requiresConfirmation": false,
      "expiresAt": "2026-07-15T10:45:00Z"
    },
    "usage": {
      "promptTokens": 3000,
      "completionTokens": 420,
      "totalTokens": 3420
    }
  }
}
```

### 5.3 第二阶段：SSE 流式发送

`POST /conversations/{conversationId}/messages/stream`

请求体与非流式接口相同，响应 Content-Type 为 `text/event-stream`。

事件顺序：

```text
event: message.created
data: {"userMessageId":"...","assistantMessageId":"..."}

event: content.delta
data: {"delta":"附件主要说明"}

event: content.delta
data: {"delta":"档案转递流程……"}

event: plan.created
data: {"planId":"...","action":"SEARCH",...}

event: usage
data: {"promptTokens":3000,"completionTokens":420,"totalTokens":3420}

event: done
data: {"assistantMessageId":"..."}
```

`content.delta` 来自模型实时分块，但只包含从结构化 JSON 中解码出的 `answer`
文本；计划 JSON 不会作为正文片段发送。完整响应会在模型流结束后再次进行严格
反序列化和白名单校验，然后才发送 `plan.created`。

错误事件：

```text
event: error
data: {"code":"AI_PROVIDER_TIMEOUT","message":"模型响应超时","requestId":"..."}
```

SSE 断开规则：

- 后端已经保存用户消息后，即使客户端断开，也必须将 Assistant 消息更新为 `CANCELLED` 或继续生成完成。
- 当前实现选择继续生成完成：SSE 写入失败后停止发送事件，但后台模型流、计划校验和消息持久化继续执行。
- Android 使用同一 `clientMessageId` 重试时返回已存在的消息状态，不能重复扣费调用模型。
- 后端保存请求字段的 SHA-256 指纹；幂等键和指纹都相同时重放原结果，
  同一幂等键对应不同指纹时返回 `DUPLICATE_CLIENT_MESSAGE`。
- 每 15 秒发送注释心跳 `: ping`，代理层关闭响应缓冲。

### 5.4 API Key 选择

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
