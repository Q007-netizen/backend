# FileMate 后端 — 执行步骤

> 本文档定义开发执行的阶段划分、每日任务拆解和检查点。
> 每完成一项任务，在开发日志中记录完成状态。
> 最后更新：2026-07-28
>
> 状态口径：只有当前源码完整覆盖任务语义的项目才勾选；仅有接口框架、简化实现或尚未验证的项目保持未勾选。

---

## 总体步骤

```mermaid
flowchart LR
    S0[阶段0: 工程初始化] --> S1[阶段1: 鉴权]
    S1 --> S2[阶段2: 对话+附件]
    S2 --> S3[阶段3: DeepSeek+Agent]
    S3 --> S4[阶段4: 安全+测试]
```

---

## 阶段 0：工程初始化

**目标**：Maven 工程可编译，Flyway 可执行建表，本地 MySQL 可连接。

### Day 1（0.5 天）

- [x] 1.1 创建 Maven pom.xml，锁定全部依赖版本（Spring Boot 4.1、Spring AI 2.0、MyBatis-Plus 3.5.17、Tika 3.3.1、POI 5.5.1）
- [x] 1.2 配置 Maven Wrapper
- [x] 1.3 创建标准目录结构（com.filemate.server 包）
- [x] 1.4 创建 FileMateApplication.java 主类
- [x] 1.5 配置 application.yml 和 application-local.yml
- [x] 1.6 复制 Flyway SQL 脚本到 src/main/resources/db/migration/
- [x] 1.7 本地 MySQL 8 创建数据库和用户
- [x] 1.8 验证：mvnw compile + Flyway 建表成功

**检查点**：
- [x] `mvnw compile` 无错误
- [x] Flyway 成功执行 V1 脚本
- [x] `fm_user` 表中有 gyqnb 和 admin 两个固定账号
- [x] Spring Boot 启动无报错

### Day 2（1 天）

- [x] 2.1 common 层：ApiEnvelope、ApiErrorCode 枚举、统一异常处理
- [x] 2.2 common 层：RequestId 过滤器、分页游标工具
- [x] 2.3 日志脱敏过滤器（拦截 Authorization 和 X-DeepSeek-Api-Key）
- [x] 2.4 生成 JWT ES256 密钥对（openssl）
- [x] 2.5 实现 JwtService（签发、验证、解析）
- [x] 2.6 实现 Spring Security 配置（JWT 过滤器、路径白名单）

### Day 3（1 天）

- [x] 3.1 创建 MyBatis-Plus 实体：FmUser、FmGuestIdentity、FmRefreshToken
- [x] 3.2 创建 Mapper 接口
- [x] 3.3 实现 AuthService：固定账号登录（BCrypt、锁定检测）
- [x] 3.4 实现 AuthService：访客会话创建/恢复（SHA-256 + Pepper）
- [x] 3.5 实现 AuthService：Refresh Token 签发/验证/轮换/重放检测
- [x] 3.6 实现 AuthService：退出（撤销 Refresh Token）
- [x] 3.7 实现 Access Token 过期后的 Android 串行自动续期与原请求单次重试

### Day 4（1 天）

- [x] 4.1 实现 AuthController（login、guest-session、refresh、logout）
- [x] 4.2 实现 UserController（GET /users/me）
- [x] 4.3 编写登录/访客/刷新/退出集成测试
- [x] 4.4 验证：账号锁定机制、Refresh Token 轮换和重放检测
- [x] 4.5 Swagger UI 配置

**检查点**：
- [x] 登录成功获得 JWT，解码后 claims 正确
- [x] 访客会话创建成功，`usesServerAiKey=false`
- [x] Refresh Token 轮换后旧 Token 失效
- [x] Access Token 过期返回标准 401，Android 自动刷新并重试原请求一次
- [x] 连续 5 次错误密码后账号锁定
- [x] 错误响应不区分"账号不存在"和"密码错误"
- [x] 日志中无密码、Token 明文

### Day 5（1 天）

- [x] 5.1 创建实体：FmConversation、FmMessage
- [x] 5.2 创建 Mapper 接口（含游标分页查询）
- [x] 5.3 实现 ConversationService：创建、列表（游标）、详情、修改（标题+归档）
- [x] 5.4 实现 ConversationService：删除（软删除对话 + 级联标记消息 deleted_at）
- [x] 5.5 实现 MessageService：消息列表（游标分页、归属校验）
- [x] 5.6 实现 ConversationController 和 MessageController

### Day 6（1 天）

- [x] 6.1 创建 AttachmentStorage 接口（本地文件系统实现）
- [x] 6.2 创建实体：FmAttachment、FmAttachmentChunk
- [x] 6.3 创建 Mapper 接口
- [x] 6.4 实现附件上传：Multipart 校验 → SHA-256 → 存储 → clientAttachmentId 幂等去重

### Day 7（1 天）

- [x] 7.1 实现 AttachmentParser：Tika 格式探测 + 正文提取
- [x] 7.2 实现 POI 精细解析（Excel sheet 标记、PPT slide 标记）
- [x] 7.3 实现解析线程池（独立受限线程池、单文件超时 60s）
- [x] 7.4 实现解析状态查询接口
- [x] 7.5 实现附件删除（软删除 + 异步清理文件）
- [x] 7.6 实现附件清理定时任务（每日检查、分页执行）

**检查点**：
- [x] 对话创建、列表、修改标题、归档、删除全流程正确
- [x] 删除对话后对话不可查、消息标记 deleted_at
- [ ] PDF/Word/Excel/PPT/TXT 均能正确上传和解析
- [x] 同一 clientAttachmentId 重试返回原结果
- [x] 非法文件名被正确拒绝

---

## 阶段 1：基础框架 + 鉴权

**目标**：登录/访客/刷新/退出接口可调通，JWT ES256 签发和验证正确。

### Day 2（1 天）

- [x] 2.1 common 层：ApiEnvelope、ApiErrorCode 枚举、统一异常处理
- [x] 2.2 common 层：RequestId 过滤器、分页游标工具
- [x] 2.3 日志脱敏过滤器（拦截 Authorization 和 X-DeepSeek-Api-Key）
- [x] 2.4 生成 JWT ES256 密钥对（openssl）
- [x] 2.5 实现 JwtService（签发、验证、解析）
- [x] 2.6 实现 Spring Security 配置（JWT 过滤器、路径白名单）

### Day 3（1 天）

- [x] 3.1 创建 MyBatis-Plus 实体：FmUser、FmGuestIdentity、FmRefreshToken、FmAuthAudit
- [x] 3.2 创建 Mapper 接口
- [x] 3.3 实现 AuthService：固定账号登录（BCrypt、锁定检测）
- [x] 3.4 实现 AuthService：访客会话创建/恢复（SHA-256 + Pepper）
- [x] 3.5 实现 AuthService：Refresh Token 签发/验证/轮换/重放检测
- [x] 3.6 实现 AuthService：退出（撤销 Refresh Token）
- [x] 3.7 实现 Access Token 过期后的 Android 串行自动续期与原请求单次重试

### Day 4（1 天）

- [x] 4.1 实现 AuthController（login、guest-session、refresh、logout）
- [x] 4.2 实现 UserController（GET /users/me）
- [x] 4.3 编写登录/访客/刷新/退出集成测试
- [x] 4.4 验证：账号锁定机制、Refresh Token 轮换和重放检测

**检查点**：
- [x] 登录成功获得 JWT，解码后 claims 正确
- [x] 访客会话创建成功，`usesServerAiKey=false`
- [x] Refresh Token 轮换后旧 Token 失效
- [x] Access Token 过期返回标准 401，Android 自动刷新并重试原请求一次
- [x] 连续 5 次错误密码后账号锁定
- [x] 错误响应不区分"账号不存在"和"密码错误"
- [x] 日志中无密码、Token 明文

---

## 阶段 2：对话 + 附件

**目标**：对话 CRUD、消息分页、附件上传与 Tika/POI 解析全部可调通。

### Day 5（1 天）

- [x] 5.1 创建实体：FmConversation、FmMessage
- [x] 5.2 创建 Mapper 接口（含游标分页查询）
- [x] 5.3 实现 ConversationService：创建、列表（游标）、详情、修改（标题+归档）
- [x] 5.4 实现 ConversationService：删除（软删除对话 + 级联标记消息 deleted_at）
- [x] 5.5 实现 MessageService：消息列表（游标分页、归属校验）
- [x] 5.6 实现 ConversationController 和 MessageController

### Day 6（1 天）

- [x] 6.1 创建 AttachmentStorage 接口（本地文件系统实现）
- [x] 6.2 创建实体：FmAttachment、FmAttachmentChunk
- [x] 6.3 创建 Mapper 接口
- [x] 6.4 实现附件上传：Multipart 校验 → SHA-256 → 存储 → clientAttachmentId 幂等去重

### Day 7（1 天）

- [x] 7.1 实现 AttachmentParser：Tika 格式探测 + 正文提取
- [x] 7.2 实现 POI 精细解析（Excel sheet 标记、PPT slide 标记）
- [x] 7.3 实现解析线程池（独立受限线程池、单文件超时 60s）
- [x] 7.4 实现解析状态查询接口
- [x] 7.5 实现附件删除（软删除 + 异步清理文件）
- [x] 7.6 实现附件清理定时任务（每日检查、分页执行）

**检查点**：
- [x] 对话创建、列表、修改标题、归档、删除全流程正确
- [ ] 删除对话后对话不可查、消息标记 deleted_at、附件标记 deleted_at
- [ ] PDF/Word/Excel/PPT/TXT 均能正确上传和解析
- [x] 同一 clientAttachmentId 重试返回原结果
- [x] 非法文件名、MIME 伪装、超大文件被正确拒绝

---

## 阶段 3：DeepSeek + Agent

**目标**：统一 JSON 聊天、附件问答、云端索引查询、Agent 结构化计划、确认与执行回执闭环。

### Day 8（1 天）

- [x] 8.1 配置 Spring AI DeepSeek Starter（ChatClient Bean）
- [x] 8.2 实现 API Key 动态选择策略（ACCOUNT → 服务器 Key，GUEST → 请求头 Key）
- [x] 8.3 实现多轮对话上下文构建器
- [x] 8.4 实现统一消息发送接口（POST /messages/chat）

### Day 9（1 天）

- [x] 9.1 统一聊天入口为 `POST /messages/chat`，返回完整 JSON
- [x] 9.2 实现 `ANSWER`、`FILE_LIST`、`CONFIRMATION_REQUIRED` 和
  `LOCAL_ACTIVITY_QUERY_PLAN` 响应类型
- [x] 9.3 实现路由 Agent、文件 Agent 和 Activity Agent 编排
- [x] 9.4 文件查询改为按主体和 `deviceId` 读取服务端云端索引
- [x] 9.5 实现 `clientMessageId` 请求指纹和幂等重试

### Day 10（1 天）

- [x] 10.1 实现各 Agent 的 Prompt 构建（附件文本 + 服务端可信候选 + 工具 Schema）
- [x] 10.2 实现结构化计划输出解析（Jackson 反序列化 + 枚举白名单 + 参数校验）
- [x] 10.3 实现计划状态机（PROPOSED → CONFIRMED → EXECUTING → SUCCEEDED/FAILED 等）
  - Android 使用 `clientExecutionId` 在修改真实文件前认领执行权；同一 ID 可幂等重试，
    不同 ID 不能重复执行已经进入 `EXECUTING` 的计划。
- [x] 10.4 实现计划过期（15 分钟）
- [x] 10.5 扩展消息契约：`deviceId`、`selectedFileUids`、`virtualCategories`
- [x] 10.6 校验用户选择的 `fileUid` 和模型计划只引用服务端可信候选
- [x] 10.7 校验虚拟分类 ID/名称，并支持 `createIfMissing` 计划参数
- [x] 10.8 为 `TOGGLE_FAVORITE`、`RENAME`、`MOVE_TO_TRASH`、`MOVE` 实现独立参数校验器
- [x] 10.9 禁止模型在 `MOVE` 计划中返回真实 URI，目标目录固定使用 `USER_PICKER`
- [x] 10.10 对全部变更动作强制 `requiresConfirmation=true`
- [x] 10.11 删除独立文件查询计划入口，文件 Agent 直接查询云端索引
- [x] 10.12 实现文件查询意图的枚举、范围与 SQL/URI/路径安全校验
- [x] 10.13 Activity 查询计划使用 5 分钟主体隔离缓存和 `clientRequestId` 幂等
- [x] 10.14 Activity 第二阶段通过同一 `/messages/chat` 提交计划 ID 和最多 30 条活动候选
- [x] 10.15 同步统一 Agent OpenAPI、接口、Android 对接和设计文档
- [x] 10.16 提取 Activity 计划严格输出解析器并验证未知枚举和危险字段

### Day 11（1 天）

- [x] 11.1 实现计划决定接口（POST /agent/plans/{id}/decision）
- [x] 11.2 实现执行结果回传接口（POST /agent/plans/{id}/result）
- [ ] 11.3 实现 UsageService：AI 调用审计记录（key_source 只记来源类型）
- [x] 11.4 实现登录审计记录（脱敏账号、IP 哈希）
- [x] 11.5 Android 保留上一轮 `affectedFileIds`，支持“这些文件”跨轮指代
- [x] 11.6 Android 实现原子 `createOrAssignCustomCategory`
- [x] 11.7 Agent 归类确认界面展示分类动作、文件数量与文件名
- [x] 11.8 Android 新增幂等 `setFavorite`，替代 Agent 直接调用反转收藏
- [ ] 11.9 Android 实现重命名名称校验、扩展名提醒和同名冲突处理
- [x] 11.10 Android 将 Agent 删除限制为 `moveToTrash`，禁止永久删除
- [x] 11.11 Android `MOVE` 计划接入 SAF 目录选择器，不接收后端 URI
- [x] 11.12 实现统一 Agent 操作确认卡片和逐项错误映射
  - Android 已将文件提供方、SAF、Shizuku 和本地文件系统异常统一映射为稳定业务错误码。
  - 批量执行完成后按文件展示可读失败原因，不向会话和后端透传底层异常类名或本机路径。

**检查点**：
- [x] 纯文本 `/messages/chat` JSON 返回正常
- [x] 带附件 `/messages/chat` 返回正常（附件正文被正确注入上下文）
- [x] Agent 生成文件操作计划，结构符合 AgentPlan schema
- [x] 计划过期后提交决定返回 PLAN_EXPIRED
- [x] 计划状态机不允许非法的状态跳转
- [x] 同一 clientMessageId 重试不产生重复 AI 请求
- [x] 访客未提供 Key 返回 AI_KEY_REQUIRED
- [x] 用量日志中 key_source 仅为 SERVER 或 USER_PROVIDED
- [x] “查找简历 → 把这些文件放入新建的简历分类”源码闭环完成
- [x] 同名分类被复用，不产生重复分类
- [x] 虚拟归类不改变真实文件 URI、名称和父目录
- [x] 收藏计划重复执行不反转目标状态
- [ ] 重命名计划只操作一个明确文件且不覆盖同名文件
- [x] 删除计划只能移入回收站，安全副本失败时源文件保持不变
- [x] 移动计划的目标目录完全由 Android 用户选择

---

## 阶段 4：安全加固 + 测试

**目标**：安全措施到位，核心流程 Testcontainers 集成测试通过。

### Day 12（1 天）

- [ ] 12.1 实现限流（内存令牌桶，按接口和主体类型区分）
- [ ] 12.2 实现 CORS 配置
- [ ] 12.3 逐条检查日志脱敏（Authorization、X-DeepSeek-Api-Key、密码、正文）
- [x] 12.4 实现 Actuator 健康检查（liveness/readiness，不暴露 DeepSeek 探测）
- [x] 12.5 实现附件清理定时任务

### Day 13（1 天）

- [ ] 13.1 Testcontainers MySQL 集成测试：Flyway 从空库执行
  - 当前进度：已使用本机隔离 MySQL 空库验证 Spring Boot 自动执行 V1；待 Docker 可用后补 Testcontainers
- [ ] 13.2 测试：用户/访客数据隔离
- [x] 13.3 测试：Refresh Token 轮换和重放检测
- [x] 13.4 测试：消息 clientMessageId 幂等
- [ ] 13.5 测试：删除对话后附件清理状态
- [ ] 13.6 测试：计划状态机不允许跳转或重复执行
- [ ] 13.7 端到端测试：登录 → 同步索引 → 创建对话 → 上传附件 → `/messages/chat` → 查看历史
- [ ] 13.8 测试：`selectedFileUids` 不属于当前主体和设备时拒绝请求
- [ ] 13.9 测试：虚拟分类 ID 被伪造、名称冲突、计划过期时不写入
- [ ] 13.10 Android 测试：创建或复用分类与批量成员更新保持原子性和幂等性
- [ ] 13.11 测试：收藏/取消收藏的目标状态和重试幂等
- [ ] 13.12 测试：重命名非法字符、扩展名变化、同名冲突和文件失效
- [ ] 13.13 测试：批量移入回收站的成功、部分成功、空间不足和恢复
- [ ] 13.14 测试：MOVE 参数包含 URI 时后端拒绝，Android 取消目录选择时不写文件
- [ ] 13.15 端到端测试：搜索文件 → 收藏 → 重命名 → 移入回收站 → 查看执行历史

**检查点**：
- [ ] 所有集成测试通过
- [ ] Actuator health 返回 UP
- [ ] 限流达到阈值返回 429 和 Retry-After
- [ ] 日志中无敏感信息

---

## 阶段 5：本地数据库与云端数据库同步

**目标**：Room 保持真实文件状态，MySQL 保存可供 Agent 查询的脱敏元数据副本。

- [x] 5.1 新增 V4 云端文件索引表和 V5 基线会话/批次幂等表
- [x] 5.2 登录与刷新响应返回 `principalId`，Android 生成账号隔离的稳定设备 UUID
- [x] 5.3 实现设备注册和设备同步状态接口
- [x] 5.4 实现基线 `start/files/complete`，每批最多 100 条
- [x] 5.5 实现批次幂等、同版本哈希冲突、完成时数量与摘要校验
- [x] 5.6 Room Schema 引入稳定 `fileUid`、`activityUid`、`sync_state`、`sync_outbox`
- [x] 5.7 四种扫描器保留旧 `fileUid`，旧数据库迁移不清空收藏和备注
- [x] 5.8 Android WorkManager 联网后台上传，复用 JWT 自动刷新、指数退避并自动续轮排空 Outbox
- [x] 5.9 同步 DTO 排除 URI、绝对路径、文件正文、备注和文件内容哈希
- [x] 5.10 后端 Maven compile 与 Android `compileDebugKotlin` 通过
- [x] 5.11 将收藏、重命名、移动、删除、恢复和扫描变化原子写入 Outbox
- [x] 5.12 实现后端增量 `/sync/changes`、严格序号和服务端 revision
- [x] 5.13 把虚拟分类及关系迁移到 Room 并接入基线/增量同步
- [x] 5.14 增加“我的”页面云端索引状态和手动同步入口
- [x] 5.15 文件 Agent 查询切换为云端索引；只有 Activity 保留本地两阶段查询
- [ ] 5.16 使用实际 MySQL 和固定账号完成一次端到端基线联调

---

## 每日执行规范

1. 开始工作前，在 `dev-logs/` 创建当日日志文件（格式：`YYYY-MM-DD.md`）
2. 日志包含：今日任务清单、实际完成事项、遇到的问题、明日计划
3. 每完成一个检查点，在 dev-log 和本文件同时勾选
4. 任何偏离本计划的决策，必须记录原因并更新相关 docs/ 文件
## CLEANUP 实施状态补充

- [x] 增加 `CLEANUP` 路由、智能体 Bean、严格意图 DTO 和专用提示词。
- [x] 实现自然日时间范围解析、主体/设备可信候选查询，查询上限 100 条。
- [x] 实现临时文件、零字节、重复内容、大型安装包和大型压缩包规则，建议上限 30 条。
- [x] 排除收藏、失效、软删除、缺少稳定身份、活动计划中的文件及重复组保留文件。
- [x] CLEANUP 只持久化普通消息和 `SEARCH_RESULT` 文件引用，不创建删除计划。
- [x] Android 增加 CLEANUP 文件卡片选择状态，最多选择 30 个，并保持后端文件顺序。
- [x] 选择后通过 `selectedFileUids` 转入 DELETE_FILE，再执行既有确认和 Android 安全回收站流程。
- [x] 已完成 CLEANUP 定向后端测试和 Android `compileDebugKotlin` 编译验证；完整跨设备联调仍按部署环境执行。
