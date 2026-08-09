# FileMate 云端文件索引与双数据库实施计划

> 制定日期：2026-07-29  
> 适用版本：当前 Android Room 7 云端索引同步版本
> 后端：Java 17、Spring Boot、Spring AI、MyBatis-Plus、MySQL 8、Flyway  
> 数据边界：Room 是真实文件状态的数据源；MySQL 是供 Agent 查询的元数据副本。
>
> 当前优先级：2026-07-29 起按“系统可用优先”的 MVP 路线执行。安全增强、
> 运维自动化和复杂冲突处理延期，但数据隔离、文件操作确认、同步幂等及密钥保护不得删除。

## 0. 当前 MVP 决策

### 0.1 首版必须完成

以下功能直接决定系统是否能使用：

- [ ] 固定账号登录后能够注册当前 Android 设备。
- [ ] Android 能把现有文件索引作为基线分批上传到 MySQL。
- [ ] 首次基线不会进入收件箱，也不会生成“新增文件”活动。
- [x] 新增、修改、收藏、重命名、移动、删除和虚拟分类变化能够离线入队。
- [ ] 手机恢复联网后能够把 Outbox 变化增量同步到后端。
- [ ] 后端能直接查询云端文件、时间线和虚拟分类。
- [ ] Agent 能根据云端索引返回文件卡片。
- [ ] Agent 能生成收藏、重命名、移动、删除和加入分类计划。
- [ ] Android 在用户确认后执行真实操作，并同步最新结果。
- [x] 云端文件索引未同步或数据过旧时不生成文件计划；Activity 本地查询保持独立。
- [ ] 重新打开历史会话后仍能恢复相关文件卡片。
- [ ] 离线状态下原有文件管理功能完全可用。

### 0.2 首版保留的最低安全边界

这些不是增强功能，不能延期：

1. 每次云端查询都校验当前账号对设备的所有权，防止不同账号串数据。
2. 删除、移动、重命名和分类变更必须由用户确认，后端不能直接执行。
3. 同步请求必须使用 `clientChangeId + clientSequence` 幂等，防止重复写入。
4. 文件操作必须使用 `deviceId + fileUid`，不能用文件名匹配替代。
5. API Key、密码和 Token 不进入数据库及普通日志。
6. 不上传 URI、绝对路径、Shizuku 路径和文件正文。
7. 同一批同步业务写入和同步日志必须使用数据库事务。

### 0.3 延期到后续版本

以下内容暂不阻塞首版可用：

- [ ] Activity 查询计划的分布式缓存（多实例部署时再由内存缓存迁移到 Redis）。
- [ ] 完整的接口限流策略和动态配额。
- [ ] Prometheus/Grafana 指标及告警面板。
- [ ] 墓碑和同步日志自动清理任务；首版可人工维护。
- [ ] 复杂的双向冲突自动合并；首版发现冲突后由 Android 重新提交当前状态。
- [ ] 多设备之间合并同一物理文件。
- [ ] 跨设备传输或下载真实文件。
- [ ] 文件正文、摘要、Embedding 和向量检索。
- [ ] Web 后台文件索引管理。
- [ ] 游客云端索引同步；未开放前，游客只使用普通问答、附件问答和 Activity 本地时间线查询。
- [ ] 设备撤销管理界面的完整交互。
- [ ] 大规模压力测试和故障注入测试。

### 0.4 MVP 工期

后端和 Android 并行开发时，首版目标约为 8～10 个工作日：

| MVP 阶段 | 后端工作 | Android 工作 | 预计时间 |
|---|---|---|---:|
| M0 | 固定 DTO、枚举、错误码 | 固定本地模型和 UUID 规则 | 0.5 天 |
| M1 | V4 PO/Mapper、设备注册 | Room 增加稳定 UUID 与同步表 | 1.5～2 天 |
| M2 | 基线分批上传接口 | 基线上传和进度状态 | 2 天 |
| M3 | 增量同步接口 | Outbox、WorkManager | 2 天 |
| M4 | 云端查询和 Agent 接入 | `fileUid` 映射与操作回传 | 2 天 |
| M5 | 联调、修复和固定账号灰度 | 核心流程回归 | 1～1.5 天 |

首版只要求固定账号启用云端文件索引；游客仍可使用普通问答、附件问答和
Activity 本地时间线查询，但依赖云端文件索引的查找与文件操作需要登录账号。

## 1. 最终目标

实现“本地优先、联网增量同步、Agent 查询云端索引、Android 执行真实操作”的闭环：

```text
Android 扫描/文件操作
        ↓
Room 本地事务
        ├─ 更新文件、活动、分类
        └─ 写入 sync_outbox
                ↓ 联网批量上传
Spring Boot 同步服务
        ↓
MySQL 云端文件索引
        ↓
Spring AI / DeepSeek 查询和规划
        ↓
返回 deviceId + fileUid 操作计划
        ↓
Android 校验、用户确认、执行并回传结果
```

必须遵守：

1. 离线时文件管理、搜索、预览、收藏、分类和回收站继续使用 Room。
2. 云端不保存 `content://` URI、绝对路径、Shizuku 路径或文件正文。
3. Agent 不直接修改云端文件状态，真实操作始终由 Android 执行。
4. 云端候选失效时，Android 返回 `FILE_NOT_FOUND` 或 `STALE_FILE_VERSION`，不得改为操作同名文件。
5. 首次基线同步不能进入下载收件箱，也不能生成“新增文件”活动。

## 2. 后端执行顺序

下述 B0～B8 是完整版本路线。当前 MVP 先完成 B0～B6 的最小闭环，
B7 大部分增强延期，B8 只执行核心功能回归。完整版本仍预计 13～16 个工作日。

| 阶段 | 交付内容 | 预计时间 | 前置依赖 |
|---|---|---:|---|
| B0 | 协议与冲突规则冻结 | 0.5 天 | 无 |
| B1 | Flyway、PO、Mapper | 1 天 | B0 |
| B2 | 设备注册和同步状态 | 1 天 | B1 |
| B3 | 首次基线分批上传 | 2 天 | B2 |
| B4 | Outbox 增量同步后端 | 3 天 | B3 |
| B5 | 云端文件/时间线查询服务 | 2 天 | B4 |
| B6 | Agent 云端查询与本地降级 | 2～3 天 | B5 |
| B7 | 清理、安全、指标 | 1.5 天 | B4 |
| B8 | 集成测试与灰度 | 2 天 | B6、B7 |

### 阶段 B0：冻结同步协议（0.5 天）

目标：在编写 Service 前固定 Android 与后端共同使用的身份和版本规则。

- [x] 确认 `deviceId`、`generationId`、`fileUid`、`activityUid`、`clientChangeId` 均使用 UUID。
- [ ] 确认 `clientSequence` 在同一 `deviceId + generationId` 内从 1 严格递增。
- [x] 确认单批最多 100 个变更，请求体建议不超过 1 MB。
- [x] 确认客户端时间使用 Unix 毫秒，数据库审计时间使用 UTC `DATETIME(3)`。
- [x] 固定冲突规则：高 `clientVersion` 覆盖低版本；相同版本不同哈希返回冲突。
- [ ] 固定墓碑保留期，建议文件和关系墓碑 90 天、同步日志 30 天。

交付物：

- OpenAPI DTO 定义。
- 同步错误码。
- Android/Java 共享枚举表。

### 阶段 B1：数据库与持久层（1 天）

使用已创建的 Flyway 迁移：

- `V4__cloud_file_index_sync.sql`

新增 MyBatis-Plus PO/Mapper：

- [x] `FmClientDevice`
- [x] `FmCloudFileIndex`
- [ ] `FmMessageFileRef`
- [ ] `FmCloudFileActivity`
- [ ] `FmCloudVirtualCategory`
- [ ] `FmCloudVirtualCategoryFile`
- [ ] `FmSyncChangeLog`

扩展：

- [ ] `FmAgentPlanItem` 增加 `deviceId`、`fileUid`。
- [ ] 所有查询必须从当前认证主体拥有的 `fm_client_device` 开始限定范围。
- [x] 禁止 Controller 直接调用 Mapper。

验收：

- [ ] V1 → V4 能在全新 MySQL 数据库一次迁移成功。
- [ ] 已有 V1 → V3 数据库升级 V4 不丢失会话和计划数据。
- [ ] 账号 A、账号 B、访客之间不能读取对方设备或文件索引。

### 阶段 B2：设备注册与同步状态（1 天）

新增接口：

```http
POST /api/v1/devices
GET  /api/v1/devices
GET  /api/v1/devices/{deviceId}/sync-state
POST /api/v1/devices/{deviceId}/revoke
```

`POST /devices` 请求关键字段：

```json
{
  "deviceId": "Android 生成的 UUID",
  "generationId": "当前 Room 索引代次 UUID",
  "deviceName": "HONOR ...",
  "platform": "ANDROID",
  "appVersion": "0.1.0"
}
```

后端任务：

- [ ] 按当前账号或游客创建/恢复设备。
- [x] 同一 `deviceId` 不允许被另一个主体占用。
- [x] 发现新的 `generationId` 时进入 `NOT_STARTED`，但不能立即删除旧代次索引。
- [x] 设备撤销后拒绝同步；Agent 云端文件操作将在 B6 接入后复用该校验。
- [x] 返回服务端 `lastClientSequence`、`lastServerRevision` 和基线状态。

### 阶段 B3：首次基线同步（2 天）

新增接口：

```http
POST /api/v1/sync/baseline/start
POST /api/v1/sync/baseline/files
POST /api/v1/sync/baseline/categories
POST /api/v1/sync/baseline/complete
```

处理规则：

- [x] `start` 将设备状态切换为 `UPLOADING`。
- [x] 文件按 100 条分批 UPSERT，全部记录写入 `first_seen_kind=BASELINE`。
- [x] 基线阶段不创建 `NEW` 类型云端时间线。
- [x] 分类和分类文件关系在文件基线后上传。
- [x] 首次完成文件基线后补传最近 2,000 条既有时间线；后续活动实时进入 Outbox。
- [x] 每批使用 `batchId` 幂等；重复请求返回第一次结果。
- [x] `complete` 校验文件数量和摘要哈希后切换为 `COMPLETED`。
- [x] 只有 `complete` 成功后，才能把旧 generation 中未出现的索引标记为墓碑。
- [x] 上传中断时允许用稳定 `batchId` 重试，服务端跳过已确认批次。

验收：

- [ ] 13,000 个文件可分批完成基线同步。
- [ ] 网络中断重试不产生重复文件。
- [ ] 基线文件不会被 Agent描述为“今天新增”。
- [ ] 基线上传未完成时，Agent 明确提示索引仍在同步。

### 阶段 B4：增量同步与幂等事务（3 天）

新增接口：

```http
POST /api/v1/sync/changes
GET  /api/v1/devices/{deviceId}/sync-state
```

支持的变更：

- `FILE UPSERT/DELETE`
- `ACTIVITY UPSERT/DELETE`
- `CATEGORY UPSERT/DELETE`
- `CATEGORY_FILE UPSERT/DELETE`

单条变更字段：

```json
{
  "clientChangeId": "UUID",
  "clientSequence": 101,
  "entityType": "FILE",
  "entityUid": "fileUid",
  "operationType": "UPSERT",
  "clientVersion": 3,
  "payloadHash": "SHA-256",
  "payload": {}
}
```

服务事务顺序：

1. 校验设备归属和 `generationId`。
2. 按 `clientChangeId` 查询幂等结果。
3. `SELECT ... FOR UPDATE` 锁定设备同步状态。
4. 校验 `clientSequence` 是否连续。
5. 写 `fm_sync_change_log` 并取得 `serverRevision`。
6. 更新对应业务表。
7. 更新设备 `last_client_sequence`、`last_sync_at`。
8. 提交事务后返回逐项结果。

冲突响应：

- `APPLIED`：已应用。
- `IGNORED`：重复或较旧版本。
- `CONFLICT`：同版本但哈希不同，需要客户端重新读取本地状态后提交新版本。
- `REJECTED`：字段、归属或隐私规则不合法。

当前实现状态：

- [x] 实现 `POST /api/v1/sync/changes` 和 OpenAPI 契约。
- [x] 在同一事务中锁定设备、校验严格序号、写幂等日志、更新业务表和设备检查点。
- [x] 支持 FILE、ACTIVITY、CATEGORY、CATEGORY_FILE 的 UPSERT/DELETE。
- [x] 返回 APPLIED、IGNORED、CONFLICT、REJECTED 逐项结果。
- [x] Android 按队首顺序上传，失败退避，成功后清理已确认 Outbox。
- [x] 分类文件关系使用稳定 36 字符 UUID，匹配 V4 `relation_uid`。

### 阶段 B5：云端索引查询服务（2 天）

新增内部服务，不允许模型直接生成 SQL：

- [ ] `CloudFileQueryService`
- [ ] `CloudActivityQueryService`
- [ ] `CloudVirtualCategoryQueryService`
- [ ] `CloudCandidateAssembler`

查询边界：

- [ ] 查询对象必须包含当前 `principalType + principalId`。
- [ ] 默认只查询未撤销设备、`is_present=1`、`deleted_at IS NULL`。
- [ ] 支持设备、文件名、分类、来源、大小、修改时间、收藏和虚拟分类过滤。
- [ ] 时间线支持 action、source、发生时间和文件类型过滤。
- [ ] 返回 Agent 的候选最多 30 个，批量操作超过 30 个时先要求用户缩小范围或分批确认。
- [ ] 候选返回 `deviceId + fileUid + localFileIdSnapshot`，不返回 URI。

### 阶段 B6：Agent 切换为云端查询（2～3 天）

当前实现：

- [x] `AgentServiceImpl` 统一处理 `/messages/chat` 编排和幂等
- [x] `FileSearchService` 查询当前主体和设备的云端索引
- [x] `AgentPlanOutputValidator` 校验模型计划只能引用可信候选
- [x] `OperationPlanPersistenceService` 持久化消息、文件引用和计划

执行策略：

1. 普通聊天不查询文件库。
2. 文件查找和文件操作按 `deviceId` 查询服务端云端索引。
3. Activity 查询首次返回 `LOCAL_ACTIVITY_QUERY_PLAN`，由 Android 查询 Room 时间线后通过同一聊天接口提交候选。
4. 设备未完成文件基线或索引为空时不得伪造候选，应返回未找到或提示用户先完成同步。
5. Android 只通过 `selectedFileUids` 提交用户明确选择，服务端再次校验归属。
6. Agent 计划保存可信候选对应的设备和文件引用，`localFileId` 只作为执行快照。
7. Android 执行前用 `fileUid` 重新解析当前 Room 记录。
8. 文件变更仍要求 `requiresConfirmation=true`。
9. Assistant 返回文件结果时写入 `fm_message_file_ref`，历史会话从后端恢复卡片。

文件 Agent 不再提供旧本地文件查询降级开关。上线时必须先完成设备注册和索引同步，
再开放依赖云端文件索引的 Agent 文件能力。

### 阶段 B7：清理、安全和可观测性（1.5 天）

> MVP 状态：延期。首版只保留主体隔离、敏感信息不落库和必要事务校验。

- [ ] 同步接口按主体和设备限流。
- [ ] 文件名和备注不得写入普通应用日志。
- [ ] 同步请求日志只记录数量、耗时、设备哈希和结果统计。
- [ ] 定时清理已确认的旧同步日志。
- [ ] 定时清理超过保留期的墓碑，但保留仍被消息/计划引用的快照。
- [ ] 增加设备同步延迟、失败率、冲突率和基线进度指标。
- [ ] 访客 API Key 仍只使用请求头，不写入数据库。

### 阶段 B8：测试与灰度切换（2 天）

> MVP 状态：缩减为核心功能回归和固定账号灰度；完整安全、压力与故障测试后置。

单元测试：

- [ ] 设备归属和 generation 切换。
- [ ] clientSequence 连续性。
- [ ] clientChangeId 幂等。
- [ ] 客户端版本冲突。
- [ ] 基线文件不生成新增活动。
- [ ] Agent 候选只来自当前主体。

集成测试：

- [ ] Testcontainers MySQL 执行 V1 → V4。
- [ ] 100 条批次重复提交结果一致。
- [ ] 基线中断后续传。
- [ ] 文件删除墓碑不会被旧离线变更复活。
- [ ] 历史消息文件卡片可恢复。
- [ ] 云端索引为空或同步过旧时返回明确提示，且不生成基于虚假候选的计划。

灰度顺序：

1. 只部署 V4 和设备注册，云端 Agent 开关关闭。
2. 开启少量测试设备的基线同步。
3. 开启增量同步并观察 3～7 天。
4. 对固定账号开启云端 Agent 查询。
5. 最后评估是否对游客开放云端索引。

## 3. Android 前端必须修改

前端必须修改，否则后端无法获得稳定、完整且可恢复的云端索引。

### A1：Room 稳定身份与同步表

必须修改：

- `FileManagerDatabase.kt`
- `FileEntity.kt`
- `FileActivityEntity.kt`
- `FileDao.kt`
- `FileActivityDao.kt`
- `EntityMappers.kt`
- `AppContainer.kt`

数据变化：

- [x] `files` 新增非空、唯一的 `fileUid`。
- [x] `file_activities` 新增非空、唯一的 `activityUid`，并保存可选 `fileUid`。
- [x] 新建 `sync_state`：设备 ID、generation ID、序号、基线状态、最近同步时间。
- [x] 新建 `sync_outbox`：待上传实体、操作、版本、重试次数和错误。
- [x] 虚拟分类已从 SharedPreferences 迁移到 Room：
  - `custom_categories`
  - `custom_category_files`
  - 旧 JSON 在首次升级时幂等导入，成员关系由本地 `fileId` 转换为稳定 `fileUid`
- [ ] `agent_message_files` 逐步从 `fileId` 改为 `fileUid`，兼容旧记录。

迁移要求：

- [x] 升级时为全部现有文件生成 UUID。
- [x] 同一条文件记录后续扫描更新时必须保留原 `fileUid`。
- [x] 数据库被清空或重建时生成新的 `generationId`。
- [x] 不使用破坏性迁移，保留用户收藏、备注、分类和历史卡片。

### A2：本地事务与 Outbox

必须修改：

- `LocalFileRepository.kt`
- 文件扫描器相关写入路径
- 收藏、重命名、移动、回收站、恢复和分类操作

要求：

- [x] 文件扫描、收藏、处理、备注、重命名、移动、回收站和恢复的本地状态与 Outbox 写入处于同一个 Room 事务。
- [x] 初次扫描只写基线状态，不写“新增文件” Outbox 活动。
- [x] 后续新增、修改、删除和用户操作写入增量 Outbox。
- [x] 重复扫描同一文件不得生成重复 Outbox。

当前 Android MVP 已覆盖文件、活动和虚拟分类 Outbox；文件操作、扫描、分类及分类成员变化
均与 Outbox 写入处于同一个 Room 数据库事务。

### A3：网络协议与后台同步

新增或修改：

- `FileMateApiService.kt`
- `ApiModels.kt`
- `SyncRepository.kt`
- `CloudIndexSyncWorker.kt`
- `NetworkModule.kt`
- `AppContainer.kt`

要求：

- [x] 使用 WorkManager 在联网时批量同步。
- [x] App 每次从后台回到前台时只触发轻量同步 Worker，不执行全盘扫描、不阻塞主界面。
- [x] 指数退避重试，401 复用现有自动刷新 Token。
- [x] 同一时刻只允许一个同步 Worker。
- [x] 单轮达到批次上限且 Outbox 仍有积压时，自动追加下一轮直到队列清空。
- [x] 新增真实变更时替换处于长时间退避的旧即时任务，快照补录不递归替换当前 Worker。
- [x] 元数据同步默认允许任意已连接网络。
- [x] 不上传 URI、绝对路径或文件正文。

### A4：Agent 文件身份与操作校验

必须修改：

- `AgentViewModel.kt`
- `AgentRepository.kt`
- Agent 计划 DTO 和执行逻辑

要求：

- [x] 接收 `deviceId + fileUid` 候选和操作计划。
- [x] 用 `fileUid` 查询当前 Room 文件，再执行操作。
- [x] 云端文件不存在于本地时返回 `FILE_NOT_FOUND`。
- [x] 本地版本与计划快照不一致时拒绝执行并提示用户重新查询确认。
- [x] 删除文件查询的本地两阶段降级；Activity 继续使用受限本地两阶段流程。

### A5：设置与状态提示

最小必做：

- [x] “我的”页面增加“云端文件索引”状态与手动同步入口。
- [x] 页面说明只同步元数据，协议模型不包含文件内容、URI 或完整路径。
- [x] 显示“未同步/同步中/已同步/同步失败”和待上传数量。
- [x] 退出账号后 Worker 不再读取或上传该账号队列，也不删除本地 Room 文件索引。

现有首页、文件列表、时间线和底部导航不需要重构。

## 4. 可以后置的功能

- 上传文件正文或生成向量索引。
- 多设备之间下载或传输真实文件。
- Web 后台浏览用户文件索引。
- Activity 查询计划分布式缓存。
- 跨设备合并同一物理文件。
- 端侧离线大模型。

这些功能不应阻塞第一版云端元数据索引。

## 5. 前后端联调顺序

1. 后端完成 B0～B3，Android 完成 A1 和设备注册。
2. Android 完成基线上传，核对文件数量、分类和哈希。
3. 后端完成 B4，Android 完成 Outbox 与 Worker。
4. 连续运行增量同步，验证新增、修改和删除。
5. 后端完成 B5～B6，Android 完成 Agent `fileUid` 映射。
6. 开启固定账号灰度，最后决定游客是否开放。

## 6. 完成定义

### 6.1 MVP 可用完成标准

首版满足以下条件即可进入少量用户测试：

1. 固定账号能完成基线同步，App 重启后不会重复创建云端文件。
2. 手机离线期间产生的新增、修改和删除能在恢复联网后补传。
3. Agent 能查询文件、时间线和虚拟分类，并显示真实文件卡片。
4. Agent 的收藏、重命名、移动、删除和分类操作经过确认后能够执行。
5. 首次基线不污染收件箱和新增时间线。
6. 云端索引不可用时不生成文件计划，Android 的普通本地文件管理仍可独立使用。
7. 账号之间没有数据串读。
8. 核心流程无闪退、无重复同步、无误操作其他同名文件。

### 6.2 完整版本完成标准

完整双数据库方案继续使用以下标准：

1. 离线文件管理完全不依赖后端。
2. 首次同步不会污染收件箱或新增时间线。
3. 增量同步可断点续传且重复提交幂等。
4. 云端索引删除不会被旧离线数据复活。
5. Agent 不接触 URI、路径和文件正文。
6. Agent 返回的 `fileUid` 能在 Android 当前 Room 中可靠解析。
7. 所有真实文件变更仍由用户确认并由 Android 执行。
8. 云端文件索引不可用时不生成文件计划，Activity 本地查询和普通文件管理不受影响。
9. 账号和游客的数据隔离测试通过。
10. OpenAPI、Java DTO、Kotlin DTO、Flyway 和实现保持一致。
