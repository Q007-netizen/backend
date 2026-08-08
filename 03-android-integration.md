# Android 前端技术选型与对接说明

## 1. 当前前端基线

当前工程位于 `app/`，已经具备：

- Kotlin 2.0.21、Java 17 字节码。
- Jetpack Compose + Material 3 + Navigation Compose。
- Room 2.7.2 本地文件索引。
- WorkManager 2.10.2 定期扫描。
- SAF、完整文件访问权限和可选 Shizuku QQ 文件访问。
- Android Keystore + AES/GCM 保存用户自己的 DeepSeek API Key。
- `AuthRepository` 和 `AgentRepository` 接口，但尚未接入真实网络层。
- 本地 `AgentViewModel` 当前只是关键词搜索，需要替换为远程 Agent + 本地执行协作模式。

后端开发不得要求删除 Room 或将文件索引迁移到服务器。Room 是手机文件状态的唯一事实来源。

## 2. 推荐新增依赖

| 能力 | 选型 | 用途 |
|---|---|---|
| REST/Multipart | Retrofit | 登录、对话、附件、计划回执 |
| HTTP/SSE | OkHttp | SSE 流读取、上传进度、连接池 |
| JSON | kotlinx.serialization | DTO 序列化；枚举未知值需兼容 |
| 图片 | Coil Compose | 后续对话附件缩略图，可选 |
| Token 安全存储 | Android Keystore | 沿用现有加密实现 |
| 后台重试 | WorkManager | 仅用于可幂等的上传/回执，不用于实时聊天 |

依赖版本在真正接入时以 Maven Central 稳定版为准，并锁定到 Gradle 文件；不要使用动态版本 `+`。

## 3. 推荐目录结构

```text
data/
├─ network/
│  ├─ api/AuthApi.kt
│  ├─ api/ConversationApi.kt
│  ├─ api/AttachmentApi.kt
│  ├─ api/AgentApi.kt
│  ├─ dto/
│  ├─ interceptor/AuthInterceptor.kt
│  ├─ interceptor/RequestIdInterceptor.kt
│  ├─ auth/TokenAuthenticator.kt
│  └─ sse/AgentSseClient.kt
├─ repository/
│  ├─ RemoteAuthRepository.kt
│  ├─ RemoteConversationRepository.kt
│  └─ RemoteAgentRepository.kt
└─ security/
   ├─ SecureApiKeyStore.kt
   └─ SecureTokenStore.kt
domain/
├─ model/AgentMessage.kt
├─ model/AgentOperationPlan.kt
└─ usecase/ExecuteAgentPlanUseCase.kt
```

网络 DTO 和现有 `IndexedFile` 不应直接复用。使用 Mapper 明确控制哪些字段可以离开设备。

## 4. Retrofit 接口草案

```kotlin
interface AuthApi {
    @POST("api/v1/auth/login")
    suspend fun login(@Body request: LoginRequest): ApiEnvelope<AuthTokensDto>

    @POST("api/v1/auth/guest-session")
    suspend fun guestSession(@Body request: GuestSessionRequest): ApiEnvelope<AuthTokensDto>

    @POST("api/v1/auth/refresh")
    suspend fun refresh(@Body request: RefreshRequest): ApiEnvelope<AuthTokensDto>
}

interface AttachmentApi {
    @Multipart
    @POST("api/v1/conversations/{conversationId}/attachments")
    suspend fun upload(
        @Path("conversationId") conversationId: String,
        @Part file: MultipartBody.Part,
        @Part("clientAttachmentId") clientAttachmentId: RequestBody,
    ): ApiEnvelope<AttachmentDto>

    @GET("api/v1/attachments/{attachmentId}")
    suspend fun get(@Path("attachmentId") attachmentId: String): ApiEnvelope<AttachmentDto>
}

interface AgentChatApi {
    @POST("api/v1/conversations/{conversationId}/messages/chat")
    suspend fun chat(
        @Path("conversationId") conversationId: String,
        @Body request: AgentChatRequestDto,
    ): ApiEnvelope<AgentChatResponseDto>
}

@Serializable
data class AgentChatRequestDto(
    val clientMessageId: String,
    val question: String,
    val deviceId: String,
    val selectedFileUids: List<String> = emptyList(),
    val attachmentIds: List<String> = emptyList(),
    val assistantTone: AgentTone? = null,
    val customToneInstruction: String? = null,
    val clientRequestId: String = clientMessageId,
    val locale: String? = null,
    val timezone: String? = null,
    val clientNow: String? = null,
    val virtualCategories: List<VirtualCategorySummaryDto> = emptyList(),
)

@Serializable
data class VirtualCategorySummaryDto(
    val categoryId: String,
    val categoryName: String,
    val fileCount: Int,
)
```

SSE 不建议套用只支持 GET 的浏览器 EventSource。Android 使用 OkHttp 发起 POST，并逐行解析 `event:`、`data:` 和空行边界。

## 5. 登录和访客流程

```mermaid
sequenceDiagram
    participant App as Android
    participant API as Spring Boot
    participant DB as MySQL
    App->>App: 生成或读取 installationId
    alt 用户登录
        App->>API: POST /auth/login
        API->>DB: 校验 BCrypt 密码
    else 不登录
        App->>API: POST /auth/guest-session
        API->>DB: 按 installation hash 查找/创建访客
    end
    API-->>App: Access Token + Refresh Token
    App->>App: Keystore 加密保存 Token
```

- Access Token 过期时由 `Authenticator` 串行刷新，避免多个并发请求同时刷新。
- 后端对缺失、无效或过期的 Access Token 统一返回 `401 AUTH_REQUIRED`；
  `Authenticator` 使用独立的无鉴权客户端调用 `/auth/refresh`，原请求最多自动重试一次。
- 刷新接口会同时轮换 Access Token 和 Refresh Token，客户端必须将新 Token 对原子保存；
  等待刷新锁的并发请求直接复用最新 Access Token，不能再次提交旧 Refresh Token。
- 刷新失败统一清除会话；访客可重新获取 Guest Token，固定账号回到登录页。
- 用户 DeepSeek Key 与登录 Token 分开保存，禁止写入普通 SharedPreferences。

## 6. 发送附件流程

1. 用户点击附件按钮，通过系统文件选择器取得 `content://` URI。
2. 使用 `ContentResolver` 查询显示名、MIME 和大小。
3. 不要一次性读取到 ByteArray；实现流式 `RequestBody`，并上报进度。
4. 上传得到 `attachmentId`。
5. 每 1 秒查询解析状态，最长等待 60 秒；也可以离开页面后由 WorkManager 继续查询。
6. READY/TRUNCATED 后才允许将附件加入消息。
7. 发送消息时只传 `attachmentId`，不重复上传正文。

前端应展示状态：上传中、解析中、可使用、部分解析、不支持、失败。失败状态必须允许删除和重试。

## 7. Agent 请求中的本地文件候选集

后端不能直接查询 Room。Android 先调用第一阶段接口获得受限查询计划，再在本地
Room 索引中执行计划，最后把最多 30 个真实候选文件发送到第二阶段。

```kotlin
@Serializable
data class FileQueryPlanRequest(
    val clientRequestId: String,
    val content: String,
    val locale: String,
    val timezone: String,
    val clientNow: String,
)

@Serializable
data class FileQueryPlan(
    val queryPlanId: String,
    val intent: String,
    val keywords: List<String>,
    val categories: List<String>,
    val source: String?,
    val modifiedAfterMillis: Long?,
    val modifiedBeforeMillis: Long?,
    val minimumSizeBytes: Long?,
    val maximumSizeBytes: Long?,
    val favoriteOnly: Boolean,
    val sortField: String,
    val sortDirection: String,
    val limit: Int,
    val confidence: Double,
)
```

第一阶段调用 `POST /api/v1/agent/file-query-plans`。它不创建会话消息；
Android 收到计划后必须再次校验枚举和范围，再执行 Room 查询。

涉及“时间线、最近打开、昨天新增、修改过、移动过、删除过”等历史活动时，新客户端统一调用 `/messages/chat`，并读取 `LOCAL_ACTIVITY_QUERY_PLAN` 响应中的 `activityQueryPlan`；旧客户端仍可调用 `POST /api/v1/agent/activity-query-plans`。Android 在
`file_activities` 中本地筛选，并把最多 30 条 `activityCandidates`
随第二阶段请求发送。能够解析到当前 `IndexedFile` 的活动还应同步放入
`candidateFiles`，以便聊天消息展示文件卡片并支持后续文件操作。

第二阶段请求模型：

```kotlin
@Serializable
data class CandidateFileDto(
    val localId: Long,
    val displayName: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val modifiedAtMillis: Long,
    val category: String?,
    val favorite: Boolean,
    val note: String,
    val parentDisplayName: String?,
)

@Serializable
enum class AgentTone {
    FRIENDLY,
    HUMOROUS,
    PLAYFUL,
    PROFESSIONAL,
    CONCISE,
    CUSTOM,
}

@Serializable
data class SendMessageRequest(
    val clientMessageId: String,
    val content: String,
    val queryPlanId: String? = null,
    val attachmentIds: List<String> = emptyList(),
    val candidateFiles: List<CandidateFileDto> = emptyList(),
    val assistantTone: AgentTone = AgentTone.HUMOROUS,
    val customToneInstruction: String? = null,
    val responseMode: AgentResponseMode = AgentResponseMode.ANSWER_AND_PLAN,
)
```

禁止默认发送：

- `uri`
- `rootTreeUri`
- `parentUri`
- QQ/Android/data 完整路径
- 文件正文；除非用户明确将该文件作为附件发送

如果本地匹配超过 30 个，按查询计划的排序字段和方向截取；没有匹配文件时，
仍可调用第二阶段消息接口，让 Agent 根据用户原始问题给出说明或处理误判后的通用问答。

### 5.3 历史消息中的文件卡片

Android 调用 `GET /api/v1/conversations/{conversationId}/messages` 时，
Assistant 消息可能包含 `files` 字段。普通聊天消息的 `files` 为空数组。

```kotlin
@Serializable
data class MessageFile(
    val fileUid: String,
    val deviceId: String,
    val localFileId: Long? = null,
    val displayName: String,
    val extension: String? = null,
    val category: String? = null,
    val sizeBytes: Long? = null,
    val modifiedAtMillis: Long? = null,
    val parentDisplayName: String? = null,
)
```

当 `localFileId == null` 或本地 Room 中找不到对应 `fileUid` 时，
文件卡片应保留文件名并显示“文件已被删除”，不应尝试打开或执行文件操作。

`assistantTone` 和 `customToneInstruction` 从本地偏好读取，每条消息携带一次；
后端只将其用于本次回复风格，不允许它们改变文件操作及安全规则。

跨轮文件指代规则：

- 保存上一轮 Agent 计划最终选中的 `affectedFileIds`，而不是保存整批候选文件。
- 用户输入包含“这些文件”“刚才的文件”“上述文件”时，将仍然存在的上一轮文件加入本轮候选集。
- 执行新本地搜索时，应先移除“查找、删除、归类、创建、放入”等动作词，再提取文件主题；不能把整句命令直接作为 Room 的 `LIKE` 参数。
- `contextFileIds` 和 `virtualCategories` 是后续协议扩展，当前两阶段接口暂不发送。

## 8. SSE 状态管理

建议 UI 状态：

```kotlin
sealed interface AgentStreamState {
    data object Idle : AgentStreamState
    data object Connecting : AgentStreamState
    data class Streaming(val messageId: String, val text: String) : AgentStreamState
    data class WaitingForConfirmation(val plan: AgentOperationPlan) : AgentStreamState
    data class Completed(val messageId: String) : AgentStreamState
    data class Failed(val code: String, val message: String, val retryable: Boolean) : AgentStreamState
}
```

- `content.delta` 追加到当前 Assistant 消息。
- `plan.created` 转换为现有 `AgentOperationPlan`。
- `usage` 只用于调试/展示，不参与业务判断。
- `done` 后重新从服务端读取消息详情，确保断线后的最终内容一致。
- 页面退出时可取消网络连接，但不得删除已保存的用户消息。

## 9. 计划执行映射

后端 `affectedFileIds` 对应 Room `IndexedFile.id`，仅在当前设备上有意义。

| 后端 Action | Android 执行位置 |
|---|---|
| `SEARCH` | 直接展示对应 `IndexedFile` |
| `RENAME` | `FileRepository.rename` |
| `MOVE` | 弹出目标目录确认后 `FileRepository.move` |
| `MOVE_TO_TRASH` | `FileRepository.moveToTrash` |
| `TOGGLE_FAVORITE` | 新增幂等 `FileRepository.setFavorite(fileId, favorite)` |
| `CREATE_VIRTUAL_CATEGORY` | 原子创建空虚拟分类，不操作真实文件 |
| `ADD_TO_VIRTUAL_CATEGORY` | `AppPreferencesStore.createOrAssignCustomCategory` |
| `REMOVE_FROM_VIRTUAL_CATEGORY` | 同上，`assigned=false`、禁止创建 |
| `CLEANUP_SUGGESTION` | 打开处理建议页，不直接删除 |

执行前必须重新查询 Room：文件不存在、已变更或无权限时，不得强行执行，并在 result 接口中逐项回传失败原因。

### 9.1 创建或复用虚拟分类

`CREATE_VIRTUAL_CATEGORY` 的 `affectedFileIds` 和结果 `items` 都为空。Android 必须以忽略大小写的方式检查重名，并在一次持久化操作中创建分类。成功回传 `status=SUCCEEDED`；失败回传 `status=FAILED`，同时提供计划级 `errorCode` 和可选 `message`，不得伪造文件项。

当 `ADD_TO_VIRTUAL_CATEGORY` 的参数包含 `categoryName` 和 `createIfMissing` 时，Android 按以下顺序执行：

1. 校验计划仍在等待执行状态，并重新读取当前 `AppPreferencesStore.state`。
2. 如果 `categoryId` 非空，确认本地存在该 ID 且名称与 `categoryName` 一致。
3. 如果没有有效 ID，按忽略大小写的名称查找现有分类。
4. 找到同名分类时复用；未找到且 `createIfMissing=true` 时创建。
5. 再次查询所有 `affectedFileIds`，过滤不存在的文件并形成逐项失败结果。
6. 通过一个新的原子方法一次性保存分类和成员关系，例如：

```kotlin
fun createOrAssignCustomCategory(
    categoryId: String?,
    categoryName: String,
    createIfMissing: Boolean,
    fileIds: Collection<Long>,
): Result<CustomFileCategory>
```

该方法只能写入一次 SharedPreferences，并一次性更新 `StateFlow`，不能先调用 `addCustomFileCategory` 再逐文件调用 `setFilesInCustomCategory`。

执行结果要求：

- 创建成功后返回最终本地 `categoryId` 和分类名称作为结果摘要。
- 文件全部有效时回传 `SUCCEEDED`。
- 部分文件失效时，对有效文件完成归类，并回传 `PARTIAL_SUCCESS`。
- 分类不存在且不允许创建、分类名称冲突、计划中的 ID/名称不一致时，整项失败且不得写入。
- 该动作只修改虚拟分类成员关系，不得调用 `FileRepository.move`、复制文件或修改真实文件 URI。

确认界面必须明确显示：

- “新建‘简历’分类并加入 N 个文件”或“加入已有‘简历’分类”；
- 目标文件名称列表；
- “不会移动或删除真实文件”的说明；
- 确认和取消按钮。

### 9.2 收藏、重命名、删除与移动

#### 收藏/取消收藏

- 从 `parameters.favorite` 读取目标状态，不得直接调用当前的反转逻辑完成 Agent 计划。
- `FileRepository` 需要新增 `setFavorite(fileId: Long, favorite: Boolean)`。
- 当前状态和目标状态相同时直接成功，不新增重复活动记录。
- 批量操作逐项回传，单项失败不回滚其他文件。

#### 重命名

- 确认 `affectedFileIds` 只有一个，并读取 `parameters.newName`。
- 执行前重新读取文件，检查仍然存在且有写权限。
- 校验名称非法字符、扩展名变化和同目录冲突。
- 不允许静默覆盖同名文件。
- 当前名称已经等于目标名称时按成功处理。
- 记录时间线活动，并刷新 Room 中的名称、URI及修改时间。

#### 移入回收站

- Agent 的“删除”统一映射到 `MOVE_TO_TRASH`。
- 首次 `/messages/chat` 返回多个候选文件时，不得执行删除；用户勾选后将候选卡片中的 `fileUid` 放入 `selectedFileUids` 再次请求。
- 收到 `CONFIRMATION_REQUIRED` 后展示响应中的 `files` 和 `plan`，用户明确确认前不得调用本地文件 API。
- 后端只校验目标并生成计划；实际文件操作始终由 Android 执行。
- 调用现有 `FileRepository.moveToTrash`：先在 App 私有 `safe-trash` 创建副本，成功后再删除原文件。
- 确认界面展示文件名、数量和当前回收站保留时长。
- Android 不提供 Agent 永久删除入口。
- 文件已被移入回收站或已不存在时，不得再次删除其他同名文件；应按原 `localId` 返回明确结果。

#### 移动

- 忽略并拒绝后端返回的任何真实 URI；只接受 `targetMode=USER_PICKER`。
- 用户确认计划后打开 SAF 目录选择器，由用户选择目标目录并授予权限。
- 目标选择取消时保留待确认计划并提示用户，不提交确认，也不执行文件写操作。
- 执行前检查源文件和目标目录权限；移动失败时保持源文件可用。

#### 统一确认卡片

所有变更动作使用同一确认卡片结构：

```kotlin
data class AgentPlanConfirmationUi(
    val actionLabel: String,
    val fileNames: List<String>,
    val fileCount: Int,
    val parameterSummary: String?,
    val riskNotice: String,
    val confirmLabel: String,
)
```

- 收藏：提示目标状态是“收藏”还是“取消收藏”。
- 重命名：同时展示旧名称和新名称。
- 删除：确认按钮使用“移入回收站”，不能写成“永久删除”。
- 移动：先确认操作，再由用户选择目标目录。
- 虚拟归类：说明不会移动真实文件。

执行结果统一映射：

| Android 场景 | result errorCode |
|---|---|
| 文件已不存在 | `LOCAL_FILE_NOT_FOUND` |
| SAF/Shizuku 权限不足 | `ANDROID_PERMISSION_DENIED` |
| 新名称冲突 | `FILE_NAME_CONFLICT` |
| 名称不合法 | `INVALID_FILE_NAME` |
| 存储空间不足 | `INSUFFICIENT_STORAGE` |
| 用户取消目录选择 | `USER_CANCELLED` |
| 文件提供方拒绝操作 | `PROVIDER_REJECTED` |

## 10. 需要替换的现有实现

### 10.1 登录

将 `AppContainer` 中的：

```kotlin
val authRepository: AuthRepository = BackendPendingAuthRepository()
```

替换为 `RemoteAuthRepository`，并新增 `SecureTokenStore`。

### 10.2 Agent

当前 `AgentViewModel` 只调用 `FileRepository.search(extractKeyword(query))`。改造后：

- `FileRepository` 仍负责本地候选搜索与实际文件操作。
- `RemoteAgentRepository` 负责对话、附件和 DeepSeek 请求。
- `ExecuteAgentPlanUseCase` 负责确认后的本地执行。
- ViewModel 不直接依赖 Retrofit API。

### 10.3 API Key

沿用 `SecureApiKeyStore`：

- 登录主体请求不添加 `X-DeepSeek-Api-Key`。
- 访客 AI 请求从 Keystore 临时读取并加 Header。
- 任何网络日志拦截器必须对该 Header 输出 `██REDACTED██`。

## 11. 网络环境

- Release：仅允许 HTTPS。
- Debug 模拟器：后端地址 `10.0.2.2`。
- Debug 真机：使用电脑局域网 IP，并确保防火墙开放 8080。
- Base URL 通过 BuildConfig 或资源配置按构建变体注入，不允许散落硬编码。
- 当前工程 `buildConfig=false`，如果采用 BuildConfig 注入，需要开启 `buildFeatures.buildConfig=true`。

## 12. 操作执行日志与恢复

Room 版本 7 新增 `agent_plan_executions` 与 `agent_plan_execution_items`。用户确认后必须先写入本地日志，再提交确认和执行认领。阶段依次为 `DECISION_PENDING`、`CLAIM_PENDING`、`EXECUTING`、`INTERRUPTED`、`RESULT_PENDING`，最后进入 `COMPLETED` 或 `TERMINAL`。

- 每个真实文件操作前将对应项标记为 `IN_PROGRESS`，完成后立即保存成功或稳定错误码。
- 进程重新启动时，未完成的认领/执行记录转为 `INTERRUPTED`，界面展示“继续执行”，不得自动再次修改文件。
- 人工继续时复用原 `clientExecutionId`，并先检查当前文件状态；已经完成或已达到目标状态的项不重复执行。
- 所有项完成后先持久化完整 `PlanResult`，再上报后端。`RESULT_PENDING` 只由 WorkManager 重试上报，不重新执行文件操作。
- MOVE 的 Tree URI 仅存本机执行日志，不进入后端请求。

访客与账号都执行设备注册、基线与增量同步。本地所有者键使用 `ACCOUNT:<principalId>` 或 `GUEST:<principalId>`；设备 UUID 由 `installationId + ownerKey` 确定生成，主体切换后使用独立同步状态和 outbox。

## 13. Android 验收用例

- 固定账号登录、退出、Token 过期自动刷新。
- 不登录进入，未配置 Key 时明确提示，配置后可以问答。
- 上传 PDF/Word/Excel/文本并显示解析状态。
- SSE 中断后重试不产生重复消息。
- 删除/移动计划必须弹确认，拒绝时不改变本地文件。
- 批量收藏和取消收藏达到目标状态，重复执行不发生反转。
- 单文件重命名展示旧名称和新名称；同名冲突、非法名称和权限失败均不覆盖原文件。
- “删除这些文件”只移入 FileMate 回收站，安全副本失败时不删除源文件。
- Agent 不提供永久删除入口。
- 移动操作必须由用户通过系统目录选择器确定目标，网络请求中不出现真实 Tree URI。
- “把这些简历放入新建的简历分类”能够沿用上一轮文件，创建或复用分类并批量加入。
- 重复执行相同计划不得产生同名分类或重复文件 ID。
- 虚拟归类完成后真实文件 URI 和父目录保持不变。
- 分类 ID 被篡改、分类在确认前被删除或文件已失效时，按约定回传失败而不崩溃。
- 文件已被其他应用删除时，执行计划返回单项失败且 App 不崩溃。
- 用户 Key、JWT 和完整私有路径不出现在 Logcat。
