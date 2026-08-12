# FileMate 冗余代码审计（2026-08-08）

## 1. 审计范围与结论

> 实施状态（2026-08-08）：A1～A7、B1、B3、B4 及 Android 对应旧链已完成清理。Activity 第二阶段已迁入统一 `/messages/chat`，旧 REST/SSE 聊天与旧文件查询计划入口不再保留。下文 B/C 分级保留为执行前的审计依据。

- 后端和 `C:/Users/D/Documents/Codex/2026-07-13/zhe/app` Android 工程均已完成引用扫描与编译验证。
- 后端只保留 `GET /messages` 历史读取和 `POST /messages/chat` 统一聊天入口。
- Activity 首阶段和第二阶段复用统一聊天接口；Android 本地 Room 查询能力继续保留。
- Android 已删除旧 Repository/API DTO、SSE 解析、`searchLegacy()`、旧自然语言文件查询兜底与对应测试。

## 2. 当前两套调用链

```mermaid
flowchart TD
    A[Android / API 调用方] --> B[POST /messages/chat]
    B --> C[IAgentChatService]
    C --> D[AgentServiceImpl]
    D --> E[ROUTE Agent]
    E --> F[CHAT / FIND / ACTIVITY / 文件变更 Agent]
    F --> G[AbstractAgent 与新持久化链]

    F -->|ACTIVITY 首阶段| L[ActivityQueryPlan]
    L -->|Android Room 查询| M[activityCandidates]
    M -->|同一 POST /messages/chat| F
```

旧 `IAgentMessageService`、`AgentMessageServiceImpl`、SSE 和旧文件查询计划链已删除；当前只有统一智能体链。

## 3. A 级：可直接清理，不改变现有 API

### A1. 完全零引用的 `AgentChatClaimResult`

- 文件：`src/main/java/com/filemate/server/domain/model/AgentChatClaimResult.java`
- 证据：除自身声明、工厂方法和注释外，全仓库没有引用。
- 判断：这是未落地的“聊天幂等占领”方案遗留物；当前实现使用 `AgentChatReplayService`、数据库唯一键和 `AgentServiceImpl.chatLocks`。
- 建议：删除整个文件。

### A2. 未接入 ChatClient 的旧 ChatMemory/Advisor 链

- 文件：`src/main/java/com/filemate/server/config/DeepSeekAiConfiguration.java:63`
- 文件：`src/main/java/com/filemate/server/memory/JdbcChatMemoryRepository.java`
- 证据：`ChatClient.builder(chatModel)` 后的 `.defaultAdvisors(messageChatMemoryAdvisor)` 已被注释；`ChatMemoryRepository`、`ChatMemory`、`MessageChatMemoryAdvisor` 三个 Bean 形成一个封闭链，没有任何 ChatClient 或业务服务消费它们。
- 当前新链已经由 `AgentConversationContextService` 和 `AbstractAgent.buildUserPrompt(...)` 手工注入历史消息；旧 `AgentPromptBuilder` 也直接查询消息表。
- 建议：删除三个 Bean、`maxMessages` 字段、相关 import 和 `JdbcChatMemoryRepository`。不要删除 `AgentConversationContextService`。

### A3. `Agent` 接口中的未使用扩展点

- 文件：`src/main/java/com/filemate/server/agent/Agent.java:15`
- 可删内容：`EMPTY_OBJECTS`、已注释的 `processStream`、`tools()`、`toolContext(...)`、`advisors()`、`advisorParams(...)`、`systemMessageParams()`，以及随之失效的 `Advisor`、`List`、`Map` import。
- 证据：这些方法在主源码和测试中都没有调用，也没有任何 Agent 覆盖；真正使用的接口只有 `process(...)`、`getAgentType()` 和 `systemMessage()`。

### A4. `AbstractAgent` 中没有调用方的旧消息持久化重载

- 文件：`src/main/java/com/filemate/server/agent/AbstractAgent.java:338`
- 可删内容：两个接收 `String userContent` 且返回 `void` 的 `persistFinalExchange(...)` 重载（约 33 行）。
- 证据：生产 Agent 和测试都调用接收 `AgentChatRequestDTO` 的新重载；旧重载之间只互相调用，没有外部调用方。
- 注意：`persistFinalPlanExchange(String userContent, ...)` 仍被 `clientMessageId` 缺失的兼容分支和部分测试使用，暂时不能一起删。

### A5. 注释掉的旧实现代码

- `src/main/java/com/filemate/server/controller/MessageController.java:40`：旧手写构造器。
- `src/main/java/com/filemate/server/service/impl/MessageServiceImpl.java:39`：旧手写构造器。
- `src/main/java/com/filemate/server/support/agent/FileSearchService.java:32`：已被 `KNOWN_EXTENSIONS` 与 `CATEGORY_ALIASES` 逻辑替代的旧映射表。
- `src/main/java/com/filemate/server/config/DeepSeekAiConfiguration.java:64`：失效的 `.defaultAdvisors(...)` 注释。
- `src/main/java/com/filemate/server/agent/Agent.java:17`：已放弃的 Flux 流式接口注释及配套 Javadoc。
- 建议：直接删除，不保留注释版源码；历史由 Git 保存。

### A6. `AgentPromptBuilder` 中无调用方的方法

- 文件：`src/main/java/com/filemate/server/service/AgentPromptBuilder.java:95`
- 可删内容：`getSystemPromptTemplate()` 和无参 `build()`。
- 证据：全仓库无调用；实际调用均为带会话、请求和候选文件参数的 `build(...)`。

### A7. 仅为一个 Bean 查找而引入的 `hutool-all`

- 文件：`src/main/java/com/filemate/server/service/impl/AgentServiceImpl.java:3`
- 文件：`pom.xml:139`
- 证据：整个生产源码只有一处 Hutool 使用：`SpringUtil.getBeansOfType(Agent.class)`。
- 建议：改为构造器注入 `List<Agent>` 或 `Map<String, Agent>`，在服务内按 `AgentTypeEnum` 建索引，然后删除 `hutool-all`。这不是零引用依赖，但属于明显过度依赖。
- 验证要求：补一个 Spring ApplicationContext 启动测试，确认不会形成 Bean 循环依赖。

## 4. B 级：强冗余候选，但涉及接口契约或数据兼容

### B1. `/messages/chat` 响应中的 `queryPlan`

- 文件：`src/main/java/com/filemate/server/domain/vo/AgentChatResponseVO.java:34`
- 证据：所有新链构建点都显式写入 `queryPlan(null)` 或完全不设置；没有任何地方返回非空 `FileQueryPlanVO`。
- 影响：字段仍出现在 OpenAPI 中，直接删除属于 API 契约变更。
- 建议：先确认 Android 1.0 没有读取该字段，再从 VO、OpenAPI、接口文档和客户端 DTO 同步删除。

### B2. 新响应中的重复兼容字段

- 文件：`src/main/java/com/filemate/server/domain/vo/AgentChatResponseVO.java`
- 重复关系：`answer` 与 `assistantMessage.content`、`files` 与 `assistantMessage.files`、`plan` 与 `assistantMessage.plan` 重复。
- 证据：`02-api-specification.md` 已明确写明这些是“兼容字段继续保留”。
- 建议：客户端全部切到 `assistantMessage` 后，分版本废弃并删除重复字段；`LOCAL_ACTIVITY_QUERY_PLAN` 没有最终消息，仍需单独保留其中间计划字段。

### B3. 旧 Activity Controller

- 文件：`src/main/java/com/filemate/server/controller/AgentActivityQueryController.java`
- 证据：文档明确说明新客户端通过 `/messages/chat` 获取 `LOCAL_ACTIVITY_QUERY_PLAN`，旧客户端才调用 `/agent/activity-query-plans`。
- 建议：不再支持旧客户端后，只删除 Controller 和对应 OpenAPI path；`IAgentActivityQueryPlannerService`、实现、解析器、校验器和缓存仍被新 `ActivityAgent` 使用，必须保留。

### B4. 旧 `/messages` 与 `/messages/stream` 消息编排链

可迁移后删除的主体包括：

- `MessageController.send(...)`、`MessageController.stream(...)`
- `IAgentMessageService`
- `AgentMessageServiceImpl`
- `SendMessageDTO`
- `AgentStreamListener`
- `SseAgentStreamWriter`
- `StreamingJsonAnswerExtractor`
- `AgentModelOutputParser`
- `AgentPromptBuilder`
- `agentHeartbeatScheduler` Bean 和对应 SSE 测试

当前不能直接删除的原因：`02-api-specification.md:284` 规定 Activity 首阶段由 `/messages/chat` 返回计划，但 Android 执行本地查询后，仍通过现有 `POST /messages` 提交 `activityQueryPlanId` 和 `activityCandidates`。

建议的退出条件：

1. 给 `AgentChatRequestDTO` 增加 Activity 第二阶段结果字段，或提供独立的统一结果提交接口。
2. 新链完成候选校验、最终消息落库、幂等和计划生成。
3. Android 只调用新接口，并经过至少一个发布周期。
4. 再删除旧非流式/SSE 编排链及其测试和 OpenAPI 定义。

### B5. 无 `clientMessageId` 的旧客户端兼容路径

- `AgentChatRequestDTO.clientMessageId` 当前可空。
- `AgentServiceImpl.chat(...)` 只有非空时才加并发锁。
- `AbstractAgent.persistFinalPlanExchange(...)` 在 ID 为空时回退到旧重载。
- 建议：Android 1.0 已保证每条逻辑消息都有 UUID 后，将字段改为 `@NotBlank + UUID Pattern`，删除旧计划持久化重载和空 ID 分支，并更新测试。

### B6. V3 之前消息数据的回放兼容查询

- 文件：`src/main/java/com/filemate/server/service/AgentMessageReplayService.java:97`
- 内容：当 `reply_to_message_id` 缺失时，查找用户消息之后的第一条 Assistant 消息。
- 风险：可能把并发或异常历史中的错误 Assistant 消息配对给当前请求。
- 建议：确认生产库不存在 V3 前遗留行，或先执行一次数据回填，再删除该 fallback。

### B7. 只为历史值保留的 Agent 类型

- 文件：`src/main/java/com/filemate/server/enums/AgentTypeEnum.java:13`
- 候选：`COPY`、`MKDIR`、`DELETE_DIR`。
- 证据：除枚举自身外，生产代码没有引用；接口文档明确说明它们仅为历史数据兼容保留。
- 建议：先确认数据库、审计日志和旧消息中不再反序列化这些值，再删除；否则保持枚举但不要注册路由。

## 5. C 级：重复维护点，建议合并而不是直接删除

### C1. 两套幂等回放/消息重建逻辑

- `AgentChatReplayService`
- `AgentMessageReplayService`
- `AbstractAgent.findReplay(...)`
- `MessageServiceImpl.messageToVO(...)`

这些类分别重建消息、计划和文件卡片，字段映射已有重复。建议抽出一个统一的 `MessageViewAssembler` 与一个幂等请求仓储服务，避免新旧接口对附件、计划、文件删除状态的还原规则继续漂移。

### C2. 双份 SQL 文件

- `sql/V1～V3`
- `src/main/resources/db/migration/V1～V3`

目前三对文件逐字节相同。运行时只读取 `src/main/resources/db/migration`，顶层 `sql/` 是交付镜像。若没有外部交付流程依赖顶层目录，建议只保留 Flyway 目录；若必须保留，应增加自动一致性校验，避免未来只更新一份。

### C3. Starter 依赖分析噪声

`mvn dependency:analyze` 报告多个 Spring Boot Starter、MyBatis、Flyway、Tika parser 为“unused”，但这些依赖大量通过自动配置、SPI 和反射使用，不能据此删除。当前唯一可以从源码引用上直接确认的依赖瘦身项是 Hutool。

## 6. 前端侧待补充检查

当前仓库只有 Android 接入文档，没有实际前端源码。拿到前端工程后应重点核查：

1. Retrofit 是否仍调用 `/messages`、`/messages/stream`、`/agent/file-query-plans`、`/agent/activity-query-plans`。
2. Activity 第二阶段是否仍提交 `activityQueryPlanId/activityCandidates` 到旧 `/messages`。
3. DTO 是否仍读取 `AgentChatResponse.queryPlan` 和重复兼容字段。
4. 旧 SSE 解析器、旧 `SendMessageDTO` 映射、旧本地 QueryPlan 缓存和旧 Repository 是否仍有调用方。
5. Room migration、WorkManager 和导航入口中是否仍保留不可达的旧版本分支。

没有这些源码前，不建议删除 B 级项目。

## 7. 验证结果与建议顺序

- `mvnw.ps1 clean test`：BUILD SUCCESS，已删除 `target` 后从零重新编译 217 个主源码文件和 40 个测试源码文件。
- 测试：131 个通过，0 失败，0 错误，9 个外部集成环境测试跳过。
- 已完成 A1～A7：删除零引用类型、旧 ChatMemory/Advisor 链、无调用扩展点和失效注释代码，并以 Spring `List<Agent>` 注入替代 Hutool。

建议按以下顺序实施：

1. 先做 A1～A6；A7 单独提交并补 ApplicationContext 启动测试。
2. 接入真实 Android 仓库，建立旧接口调用清单。
3. 先迁移 Activity 第二阶段，再删除 B4 旧消息链。
4. 最后处理 API 兼容字段、V3 数据 fallback 和历史枚举。
