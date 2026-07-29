# 两阶段 Agent 后端实施任务

> 状态：后端 P0 核心链路已实现；真实 DeepSeek、数据库集成和端到端验收待执行。  
> 前端状态：Android 客户端协议模型、本地结构化查询、降级解析和第二阶段调用已写入代码，但尚未编译验证。  
> 边界：手机文件索引和真实文件操作仍由 Android 负责；后端不得保存完整手机文件索引，也不得生成 SQL。

## 时间线查询扩展（2026-07-29）

时间线查询使用与普通文件查询并列的两阶段协议，不能把手机 Room
中的 `file_activities` 整表同步到后端。

### 第一阶段

```http
POST /api/v1/agent/activity-query-plans
Authorization: Bearer <access-token>
X-DeepSeek-Api-Key: <guest-key，可选>
Content-Type: application/json
```

请求体沿用 `FileQueryPlanRequest` 的
`clientRequestId/content/locale/timezone/clientNow`。返回值包含：

- `activityQueryPlanId`
- `keywords`
- `actions`
- `sources`
- `categories`
- `occurredAfterMillis`、`occurredBeforeMillis`
- `sortDirection`
- `limit`（最大 30）
- `confidence`

后端只负责解释“昨天打开过的 PDF”“最近从 QQ 新增的文件”等自然语言。
Android 再校验计划，并在本地 Room 时间线执行。

### 第二阶段

`SendMessageRequest` 新增：

```json
{
  "activityQueryPlanId": "79b455f8-2604-4afd-b1fd-bc4dfa0f04b8",
  "activityCandidates": [
    {
      "activityId": 901,
      "action": "打开",
      "fileName": "简历.pdf",
      "detail": "手动操作",
      "occurredAtMillis": 1785250123000,
      "localFileId": 1201,
      "source": "MANUAL"
    }
  ],
  "candidateFiles": [
    {
      "localId": 1201,
      "displayName": "简历.pdf",
      "sizeBytes": 680410,
      "modifiedAtMillis": 1785200000000,
      "favorite": false,
      "note": ""
    }
  ]
}
```

约束：

1. `activityQueryPlanId` 必须存在、未过期且属于当前账号或游客主体。
2. `activityCandidates` 最多 30 条；只在当前模型请求中使用，不落库保存手机路径。
3. 仍存在并且具备 `localFileId` 的活动，可同时加入 `candidateFiles`，用于展示文件卡片。
4. 后续“把第一个重命名/收藏/删除”复用现有文件操作计划和用户确认流程。
5. 已被永久删除、无法解析到当前 `localFileId` 的历史活动只能回答历史事实，不能生成文件操作计划。
6. 历史会话继续通过 Android 的 `agent_message_files` 恢复关联文件卡片；后端只保存回答文本。

## 1. 目标流程

1. Android 将用户原始命令发送到第一阶段查询计划接口。
2. 后端使用 DeepSeek 将命令转换为受限的 `FileQueryPlan`。
3. Android 校验计划，并在本地 Room 文件索引中执行查询。
4. Android 将最多 30 个候选文件和 `queryPlanId` 发送到现有消息接口。
5. 后端生成最终回答或需要用户确认的文件操作计划。
6. Android 展示文件卡片，并在用户确认后执行真实文件操作。

第一阶段不得写入 `fm_message`，否则同一次用户输入会在会话历史中出现两次。

## 2. P0：新增查询计划接口

### 2.1 接口

```http
POST /api/v1/agent/file-query-plans
Authorization: Bearer <access-token>
X-DeepSeek-Api-Key: <guest-key，可选>
Content-Type: application/json
```

请求体：

```json
{
  "clientRequestId": "6cf28f75-5a3c-4dd8-8e75-d847a8756d4d",
  "content": "帮我找一下最近的五张图片",
  "locale": "zh-CN",
  "timezone": "Asia/Shanghai",
  "clientNow": "2026-07-28T16:10:00+08:00"
}
```

成功响应的 `data`：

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

### 2.2 DTO 与 VO

新增：

- `FileQueryPlanRequestDTO`
- `FileQueryPlanVO`
- `FileQueryIntent`
- `FileQueryCategory`
- `FileQuerySource`
- `FileQuerySortField`
- `FileQuerySortDirection`

枚举必须与 Android 当前协议完全一致：

- `intent`：`SEARCH`、`OPEN`、`RENAME`、`MOVE_TO_TRASH`、`TOGGLE_FAVORITE`、`ADD_TO_VIRTUAL_CATEGORY`、`REMOVE_FROM_VIRTUAL_CATEGORY`
- `categories`：`DOCUMENT`、`PDF`、`WORD`、`EXCEL`、`PPT`、`TEXT`、`IMAGE`、`VIDEO`、`AUDIO`、`ARCHIVE`、`APK`、`CODE`、`OTHER`
- `source`：`QQ`、`DOWNLOADS`、`DOCUMENTS`
- `sortField`：`MODIFIED_AT`、`DISCOVERED_AT`、`SIZE`、`NAME`
- `sortDirection`：`ASC`、`DESC`

### 2.3 Controller 和 Service

新增：

- `AgentFileQueryController`
- `IAgentFileQueryPlannerService`
- `AgentFileQueryPlannerServiceImpl`
- `FileQueryPlanValidator`
- `FileQueryPlanPromptBuilder`

服务职责：

1. 解析登录用户或游客身份。
2. 复用现有 DeepSeek API Key 选择策略。
3. 使用结构化输出生成查询计划。
4. 严格反序列化、白名单校验和范围归一化。
5. 返回 `queryPlanId`，但不创建对话消息。

## 3. P0：查询计划安全校验

必须执行：

- `content` 非空，最大长度 2,000 字符。
- `clientRequestId` 必须是合法 UUID，并支持短期幂等。
- `timezone` 必须是合法 `ZoneId`。
- `clientNow` 必须是合法 ISO-8601 时间。
- `keywords` 最多 8 个，单个最大 100 字符。
- `limit` 必须在 1～50，后端推荐最大返回 30。
- `confidence` 必须在 0～1。
- 时间范围和大小范围的下限不得大于上限。
- 禁止模型返回 SQL、URI、文件系统路径或 Android `content://` 地址。
- 所有枚举必须使用白名单，未知值直接拒绝。
- 变更类意图不能直接执行文件操作，只能用于第二阶段生成确认计划。

建议错误码：

- `FILE_QUERY_PLAN_INVALID`
- `FILE_QUERY_PLAN_UNSUPPORTED`
- `FILE_QUERY_PLAN_EXPIRED`
- `FILE_QUERY_PLAN_NOT_OWNED`
- `AI_QUERY_PLANNER_TIMEOUT`
- `AI_QUERY_PLANNER_OUTPUT_INVALID`

## 4. P0：查询计划短期缓存

第一阶段不写入会话表，但第二阶段需要通过 `queryPlanId` 取回并核验原始计划。

最低实现可以使用带过期时间的内存缓存，生产环境建议 Redis：

- Key：`principalType + principalId + queryPlanId`
- Value：已校验的 `FileQueryPlan`
- TTL：5 分钟
- 同一 `clientRequestId` 在 TTL 内返回相同结果
- 只能由创建该计划的主体使用
- 后端不得在缓存中保存 DeepSeek API Key

## 5. P0：扩展第二阶段消息接口

在现有 `SendMessageDTO` 中增加可选字段：

```java
private String queryPlanId;
```

要求：

1. 字段保持可选，兼容旧版 Android。
2. 提供后必须验证计划存在、未过期且属于当前主体。
3. `candidateFiles` 最大 30 个。
4. 第二阶段 Prompt 必须同时包含：
   - 用户原始命令
   - 已校验的第一阶段查询计划
   - Android 实际查询得到的候选文件
5. 最终 `affectedFileIds` 必须是本轮 `candidateFiles.localId` 的子集。
6. 搜索请求可以只返回回答；删除、重命名、收藏、移动和虚拟分类操作必须返回结构化操作计划。
7. 所有变更操作必须设置 `requiresConfirmation=true`。

## 6. P0：Prompt 约束

第一阶段 Prompt 只允许生成 JSON 查询条件，不注入：

- 会话历史
- 候选文件
- 附件正文
- 手机完整目录
- 用户 API Key

建议参数：

- `temperature`：0～0.2
- 最大输出 Token：300
- 超时后返回 `AI_QUERY_PLANNER_TIMEOUT`

模型必须遵守：

- “最近五张图片” → `IMAGE + MODIFIED_AT DESC + limit=5`
- “昨天从 QQ 下载的三个 PDF” → `PDF + QQ + 时间范围 + limit=3`
- “超过 100MB 的视频” → `VIDEO + minimumSizeBytes`
- “收藏的 Word 文档” → `WORD + favoriteOnly=true`
- 模糊文件名只能放入 `keywords`，不能自行伪造候选文件 ID。

## 7. P0：测试任务

### 单元测试

- [ ] 中文数量词：一、两、五、十、二十
- [ ] 今天、昨天、最近一周、最近一个月的时区换算
- [ ] KB、MB、GB 大小范围
- [x] 所有分类、来源、排序枚举
- [x] 非法 JSON、未知枚举、越界 limit 和反向范围
- [x] 模型返回 SQL、URI、路径时拒绝
- [x] 第一阶段不写入 `fm_message`

### 集成测试

- [ ] 登录账号使用服务端 DeepSeek Key
- [ ] 游客未传 Key 返回 `AI_KEY_REQUIRED`
- [ ] 游客 Key 只在当前请求使用，不入库、不入日志
- [ ] `clientRequestId` 重试不重复调用模型
- [ ] `queryPlanId` 不能跨账号、跨游客会话使用
- [ ] 过期计划返回 `FILE_QUERY_PLAN_EXPIRED`
- [ ] 第二阶段候选文件超过 30 个时拒绝
- [ ] `affectedFileIds` 不属于候选文件时拒绝
- [ ] 普通聊天不调用查询计划接口

### 端到端验收

- [ ] “帮我找一下最近的五张图片”返回五张真实文件卡片
- [ ] “删除最近五张图片”先展示五个文件，再要求确认
- [ ] 没有匹配文件时 Android 不调用第二阶段消息接口
- [ ] 第一阶段服务不可用时 Android 本地规则降级仍可搜索常见条件

## 8. 文档同步任务

- [x] 更新 `openapi.yaml`
- [x] 更新 `02-api-specification.md`
- [x] 更新 `03-android-integration.md`
- [x] 更新 `docs/design.md`
- [x] 更新 `docs/execution-steps.md`
- [ ] 如新增 Redis，更新 `04-deployment-and-acceptance.md` 和环境变量示例

## 9. 完成定义

只有同时满足以下条件才可以将后端任务标记完成：

1. 第一阶段接口通过结构化输出和白名单校验。
2. 查询计划不会写入会话消息。
3. 第二阶段能通过 `queryPlanId` 读取并核验计划。
4. 候选文件限制为 30 个。
5. 变更操作仍由 Android 确认和执行。
6. OpenAPI、Markdown 和实现保持一致。
7. 单元测试、集成测试和核心端到端用例通过。
