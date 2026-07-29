# FileMate 后端开发文档

> 文档基线日期：2026-07-27  
> 适用产品：FileMate Android 0.1.x 及配套 Spring Boot 后端  
> 目标读者：后端开发、Android 开发、测试与部署人员

本目录是后端实现的正式交接规范。开发人员应先阅读架构文档，再以接口文档和数据库脚本为实现依据。

## 文档导航

1. [总体架构、技术选型与开发计划](./01-architecture-and-plan.md)
2. [REST 与 SSE 接口规范](./02-api-specification.md)
3. [Android 前端技术选型与对接说明](./03-android-integration.md)
4. [部署、配置、安全与验收](./04-deployment-and-acceptance.md)
5. [OpenAPI 3.1 契约](./openapi.yaml)
6. [MySQL 8 完整建表脚本](./sql/V1__filemate_backend.sql)
7. [两阶段 Agent 后端实施任务](./docs/two-stage-agent-backend-tasks.md)

## 当前代码实现状态

- `openapi.yaml` 中 19 个 `operationId` 均已有对应 Controller 映射。
- 已实现固定账号登录、访客会话、JWT 刷新与注销、当前身份查询。
- 已实现对话创建、分页、详情、修改、归档与软删除，以及消息历史查询。
- 已实现附件上传、Apache Tika 正文提取、POI Excel/PPT 结构化标记、
  正文分段持久化、受限线程池异步解析、60 秒超时、解析状态查询、
  软删除、异步物理文件清理，以及每日按主键游标分页执行的到期附件清理。
- 已实现 DeepSeek 普通响应和模型 Token SSE 流；结构化响应只增量发送
  `answer` 文本，流结束后再严格校验计划 JSON 并持久化。访客 Key 只通过
  `X-DeepSeek-Api-Key` 临时传递，登录账号复用懒加载的服务端 `ChatClient` Bean
  和 `DEEPSEEK_API_KEY`；活跃 SSE 每15秒发送一次注释心跳。
- 消息发送支持 `clientMessageId` 幂等重试：相同请求复用已保存的消息和计划，
  不再次调用模型；不同请求体复用同一幂等键时返回冲突。
- 普通响应和 SSE 共用 `AgentPromptBuilder`：统一注入最近 20 条已完成消息、
  附件解析正文、候选文件 JSON 和操作工具 Schema。
- 已实现两阶段 Agent：第一阶段生成 5 分钟有效的受限查询计划，Android 在
  Room 本地查询后，将 `queryPlanId` 和最多 30 个候选文件发送到第二阶段。
- 已实现 Agent 结构化计划保存、操作枚举与候选文件白名单校验、确认/拒绝、
  过期控制和 Android 逐文件执行结果回传。
- 第二阶段使用独立严格解析器和通用计划校验器：未知字段、未知动作、尾随 JSON、
  重复/越界文件 ID 会被拒绝，所有变更动作由后端强制确认。
- 已实现 AI 调用审计，但不保存 API Key、完整 Prompt 或附件正文。

后端使用 Java 17。启动前至少需要正确配置 MySQL、JWT 密钥和
`DEEPSEEK_API_KEY`；完整环境变量见
[部署、配置、安全与验收](./04-deployment-and-acceptance.md)。

本地首次启动前生成 JWT ES256 密钥：

```powershell
.\scripts\generate-jwt-keys.ps1
```

密钥默认保存在不会提交到版本库的 `secrets/` 目录。私钥采用 PKCS#8
格式，`local` Profile 会自动从该目录加载。

## 已确认的产品决策

- 文件索引和文件管理操作以 Android 本地为准，后端不保存手机的完整文件目录。
- Agent 可以接收用户主动上传的附件，并解析附件正文。
- 保存登录用户和访客的对话记录。
- 固定账号保存在 MySQL，不开放注册，不建设后台管理系统。
- 登录用户使用服务器配置的 DeepSeek API Key。
- 未登录用户使用自己填写的 DeepSeek API Key；Key 由 Android Keystore 加密保存在手机端，每次 AI 请求临时传入，后端不得持久化或记录。
- 删除、移动、重命名、移入回收站等文件操作必须先返回结构化计划，由用户在手机端确认后执行。

## 实现优先级

`P0` 表示首个可测试版本必须实现，`P1` 表示首轮测试后补齐，`P2` 表示后续版本。

| 能力 | 优先级 |
|---|---:|
| 固定账号登录、访客会话、JWT 刷新 | P0 |
| 对话列表、消息保存、删除对话 | P0 |
| DeepSeek 流式问答 | P0 |
| PDF/Office/文本/代码附件解析 | P0 |
| Agent 结构化文件操作计划 | P0 |
| Android 执行结果回传 | P0 |
| 图片与扫描 PDF OCR | P1 |
| ZIP 内文件选择后解析 | P1 |
| 大文档向量检索与跨文件知识库 | P2 |

## 权威参考

- [Spring Boot 官方文档](https://docs.spring.io/spring-boot/)
- [Spring AI 2.0 Getting Started](https://docs.spring.io/spring-ai/reference/getting-started.html)
- [Spring AI DeepSeek Chat](https://docs.spring.io/spring-ai/reference/api/chat/deepseek-chat.html)
- [DeepSeek API Quick Start](https://api-docs.deepseek.com/)
- [DeepSeek 多轮对话说明](https://api-docs.deepseek.com/guides/multi_round_chat/)
- [MyBatis-Plus Spring Boot 4 安装说明](https://baomidou.com/getting-started/install/)
- [Apache Tika 下载与稳定版本](https://tika.apache.org/download.html)
- [Apache POI 下载与稳定版本](https://poi.apache.org/download.html)

## 变更规则

- 接口字段、枚举或数据库结构发生变更时，必须同时更新 Markdown、`openapi.yaml` 和 Flyway SQL。
- 已发布接口只允许增加可选字段，不允许直接修改字段含义。
- Android 与后端通过 `/api/v1` 版本前缀隔离不兼容变更。
- 文档中的 API Key、密码、JWT Secret 均为环境变量，不得提交真实值。
