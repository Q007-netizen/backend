# Android 前端技术选型与对接说明

## 1. 当前前端基线

当前工程位于 `app/`，已经具备：

- Kotlin 2.0.21、Java 17 字节码。
- Jetpack Compose + Material 3 + Navigation Compose。
- Room 2.7.2 本地文件索引。
- WorkManager 2.10.2 定期扫描。
- SAF、完整文件访问权限和可选 Shizuku QQ 文件访问。
- Android Keystore + AES/GCM 保存用户自己的 DeepSeek API Key。
- 已接入 `FileMateApiService`、`NetworkModule`、`AuthRepository`、
  `AgentRepository` 和云端索引同步 Repository。
- `AgentViewModel` 已使用统一远程 Agent 聊天，并在本地完成计划确认、文件操作和结果回传。

Room 仍是手机文件状态和真实 URI 的唯一事实来源；Android 只把经过白名单裁剪、
不含路径和 URI 的元数据同步到服务端云端索引。

## 2. 当前网络依赖

| 能力 | 选型 | 用途 |
|---|---|---|
| REST/Multipart | Retrofit | 登录、同步、对话、附件、统一聊天、计划回执 |
| HTTP | OkHttp | 鉴权拦截、自动刷新、上传进度和连接池 |
| JSON | Gson | Retrofit DTO 序列化；枚举按当前契约维护 |
| 图片 | Coil Compose | 后续对话附件缩略图，可选 |
| Token 安全存储 | Android Keystore | 沿用现有加密实现 |
| 后台重试 | WorkManager | 仅用于可幂等的上传/回执，不用于实时聊天 |

依赖版本锁定在 Gradle 文件中，不使用动态版本 `+`。

## 3. 当前目录结构

```text
data/
├─ remote/
│  ├─ ApiModels.kt
│  ├─ FileMateApiService.kt
│  └─ NetworkModule.kt
├─ repository/
│  ├─ AuthRepository.kt
│  ├─ ConversationRepository.kt
│  ├─ AttachmentRepository.kt
│  ├─ AgentRepository.kt
│  ├─ CloudIndexSyncRepository.kt
│  └─ AgentPlanExecutionRepository.kt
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
    val activityQueryPlanId: String? = null,
    val activityCandidates: List<ActivityCandidateDto> = emptyList(),
    val virtualCategories: List<VirtualCategorySummaryDto> = emptyList(),
)

@Serializable
data class VirtualCategorySummaryDto(
    val categoryId: String,
    val categoryName: String,
    val fileCount: Int,
)
```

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

## 7. 统一聊天与 Activity 本地查询

文件查找和文件操作直接调用 `/messages/chat`。Android 不再解析自然语言文件条件，
也不再上传 `candidateFiles`；服务端通过当前主体、设备和云端文件索引解析候选。
用户从 `FILE_LIST` 中明确选择后，只回传稳定的 `selectedFileUids`。

Activity 时间线仍保留本地两阶段查询：

1. 首次调用 `/messages/chat`，读取 `LOCAL_ACTIVITY_QUERY_PLAN` 响应。
2. 使用该计划查询 Room `file_activities`，最多取得 30 条候选。
3. 再次调用同一个 `/messages/chat`，复用原 `clientMessageId`、`question` 和
   `deviceId`，并携带 `activityQueryPlanId`、`activityCandidates`。
4. 本地没有匹配记录时发送空数组，让服务端生成最终“没有匹配记录”的回答。

```kotlin
@Serializable
data class ActivityCandidateDto(
    val activityId: Long,
    val action: String,
    val fileName: String,
    val detail: String,
    val occurredAtMillis: Long,
    val localFileId: Long? = null,
    val source: String,
)
```

禁止发送完整 `uri`、`rootTreeUri`、`parentUri`、QQ/Android/data 路径或未由用户
明确作为附件上传的文件正文。

### 7.1 历史消息中的文件卡片

Android 调用 `GET /api/v1/conversations/{conversationId}/messages` 时，
Assistant 消息可包含 `files`。客户端按 `fileUid` 映射当前 Room 文件；
`localFileId == null` 或当前文件不存在时保留名称并显示“文件已被删除”。

跨轮操作使用服务端消息文件引用和当前 `selectedFileUids`，不再通过客户端自然语言
兜底解析器重建旧候选。

## 8. 非流式请求状态管理

统一聊天接口返回完整响应，UI 只需维护以下状态：

```kotlin
sealed interface AgentRequestState {
    data object Idle : AgentRequestState
    data object Sending : AgentRequestState
    data class WaitingForLocalActivityQuery(val planId: String) : AgentRequestState
    data class WaitingForConfirmation(val plan: AgentOperationPlan) : AgentRequestState
    data class Completed(val messageId: String) : AgentRequestState
    data class Failed(val code: String, val message: String, val retryable: Boolean) : AgentRequestState
}
```

网络重试必须复用同一 `clientMessageId`。Activity 第一、二阶段也复用该 ID；
第一阶段不持久化消息，第二阶段成功后才生成最终用户消息和助手消息。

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
- `AgentRepository` 负责统一聊天、计划决定、执行认领和结果回传。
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
- 聊天请求超时或断网后使用相同 `clientMessageId` 重试，不产生重复消息或重复 AI 调用。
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
### CLEANUP 清理建议交互

Android 将 CLEANUP 作为统一聊天接口的 `FILE_LIST` 响应处理：

1. 用户发送“查看最近两天的文件，有没有应该删除的”等建议型请求。
2. 后端返回 `route=CLEANUP` 和建议文件卡片，Android 按服务端 `files` 数组顺序展示。
3. 用户直接在文件卡片中选择 0～30 个文件，选择状态按稳定 `fileUid` 保存。
4. 点击“删除所选”后，Android 携带 `selectedFileUids` 重新发送明确的删除请求。
5. 后端重新校验主体、设备、存在状态、重复 UID 和 `localFileId`，然后路由到 DELETE_FILE。
6. 用户确认 `MOVE_TO_TRASH` 计划后，Android 执行安全回收站操作并回传逐项结果。

CLEANUP 候选态禁止本地排序或按文件类型重新分组。Room 只负责按 `fileUid` 映射本地文件，不能用本地查询顺序覆盖后端顺序。
