# FileMate 后端开发文档

> 文档基线日期：2026-08-09
> 适用产品：当前 FileMate Android 客户端及配套 Spring Boot 后端
> 目标读者：后端开发、Android 开发、测试与部署人员

本目录是后端实现的正式交接规范。开发人员应先阅读架构文档，再以接口文档和数据库脚本为实现依据。

## 文档导航

1. [总体架构、技术选型与开发计划](./01-architecture-and-plan.md)
2. [REST 接口规范](./02-api-specification.md)
3. [Android 前端技术选型与对接说明](./03-android-integration.md)
4. [部署、配置、安全与验收](./04-deployment-and-acceptance.md)
5. [OpenAPI 3.1 契约](./openapi.yaml)
6. [MySQL 8 完整建表脚本](./sql/V1__filemate_backend.sql)
7. [统一 Agent 聊天链说明](./docs/two-stage-agent-backend-tasks.md)

## 当前代码实现状态

- `openapi.yaml` 中 19 个 `operationId` 均已有对应 Controller 映射。
- 已实现固定账号登录、访客会话、JWT 刷新与注销、当前身份查询。
- 已实现对话创建、分页、详情、修改、归档与软删除，以及消息历史查询。
- 已实现附件上传、Apache Tika 正文提取、POI Excel/PPT 结构化标记、
  正文分段持久化、受限线程池异步解析、60 秒超时、解析状态查询、
  软删除、异步物理文件清理，以及每日按主键游标分页执行的到期附件清理。
- 已实现统一 `POST /conversations/{conversationId}/messages/chat` JSON 聊天入口。
  访客 Key 只通过 `X-DeepSeek-Api-Key` 临时传递，登录账号复用服务端
  `ChatClient` 和 `DEEPSEEK_API_KEY`。
- 消息发送支持 `clientMessageId` 幂等重试：相同请求复用已保存的消息和计划，
  不再次调用模型；不同请求体复用同一幂等键时返回冲突。
- 文件查找和文件操作由服务端根据 `deviceId` 查询云端元数据索引；Android
  只在用户明确选择候选时回传最多 30 个 `selectedFileUids`。
- Activity 查询保留受限本地两阶段流程：首次聊天返回
  `LOCAL_ACTIVITY_QUERY_PLAN`，Android 查询 Room 时间线后携带
  `activityQueryPlanId` 和 `activityCandidates` 再次调用同一聊天接口。
- 已实现 Agent 结构化计划保存、服务端候选白名单校验、确认/拒绝、执行认领、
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

- Android 通过基线和增量同步上传不含路径、URI 和正文的文件元数据；后端保存
  云端索引用于 Agent 查询，真实文件和文件系统写操作仍只存在于 Android。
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
| DeepSeek JSON 问答 | P0 |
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
## 当前 Agent 能力补充

统一 `/messages/chat` 已支持 `CHAT`、`FIND`、`ACTIVITY`、`CLEANUP`、`RENAME`、`MOVE`、`DELETE_FILE`、`FAVORITE` 和 `CATEGORY`。

`CLEANUP` 只提供清理建议：服务端基于可信文件索引识别临时文件、空文件、重复内容和大型安装包/压缩包，返回文件卡片供用户选择；选择后才转入 `DELETE_FILE` 生成安全回收站计划。服务端和模型均不直接删除文件。


## CLEANUP 文档同步说明

以上内容已与当前 CLEANUP 实现同步。
