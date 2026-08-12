# 总体架构、技术选型与开发计划

## 1. 项目目标

FileMate 后端不是云端文件管理器。它负责账号鉴权、访客身份、对话记录、附件正文提取、DeepSeek 调用、Agent 计划生成和用量审计；真实文件扫描、展示、预览及文件系统写操作仍由 Android 执行。

首个测试版本需要让后端开发人员能够独立完成以下闭环：

1. 固定账号或访客身份进入应用。
2. 创建对话并发送文本。
3. 上传一个或多个附件，等待后端解析。
4. 使用服务器 Key 或用户自己的 Key 调用 DeepSeek。
5. 通过统一 JSON 聊天接口返回回答，并保存完整对话。
6. 当指令涉及手机文件时，返回可校验的结构化操作计划。
7. 用户确认后由 Android 本地执行，再把结果回传后端。

## 2. 系统边界

```mermaid
flowchart LR
    A["Android App\nRoom 文件索引"] -->|"基线 / Outbox 增量元数据"| H["云端文件索引"]
    A -->|"指令 + deviceId + selectedFileUids"| B["Spring Boot API"]
    A -->|"用户主动选择的附件"| C["附件解析服务"]
    C -->|"分段正文"| D["MySQL + 文件存储"]
    H --> D
    B --> E["Agent 编排服务"]
    D --> E
    E -->|"文本上下文 + 工具定义"| F["DeepSeek API"]
    F -->|"回答或工具调用"| E
    E -->|"JSON 回答 / 文件列表 / 操作计划"| A
    A -->|"用户确认后本地执行"| G["Android SAF / Shizuku / 本地仓库"]
    G -->|"执行结果"| B
```

### 2.1 后端保存的数据

- 固定账号、密码哈希和登录状态。
- 访客匿名身份，不保存真实设备标识，只保存安装 ID 的不可逆哈希。
- 对话、用户消息、Agent 回复和操作计划。
- 客户端设备、同步检查点，以及不含路径、URI 和正文的云端文件元数据索引。
- 用户主动上传的附件、附件元数据、解析正文分段和摘要。
- Token 用量、耗时、错误码和计划执行结果。

### 2.2 后端禁止默认保存的数据

- 手机文件的真实 URI、绝对路径、QQ 私有目录路径和未经授权的文件正文。
- 用户本地 DeepSeek API Key。
- JWT 明文、Refresh Token 明文、固定账号明文密码。
- 未经用户主动上传的文件正文。

### 2.3 前端负责的能力

- SAF、完整文件访问权限、Shizuku 和 QQ 文件同步。
- Room 文件索引、虚拟分类、收藏、收件箱、时间线和回收站。
- 文件预览、打开、移动、重命名、删除及恢复。
- 语音转文字；后端接收转写后的普通文本。
- 对危险计划进行确认，并执行后端返回的结构化计划。

## 3. 技术选型

### 3.1 后端基线

| 层次 | 选型 | 说明 |
|---|---|---|
| 语言 | Java 17 LTS | 长期支持版本；Spring Boot 4.1 至少需要 Java 17 |
| Web 框架 | Spring Boot 4.1.x | 当前稳定主线；使用嵌入式 Tomcat |
| AI 框架 | Spring AI 2.0.x | 使用 `spring-ai-starter-model-deepseek` |
| 数据访问 | MyBatis-Plus 3.5.17 | 使用 Boot 4 Starter；复杂查询可写 XML |
| 数据库 | MySQL 8.0.36+ | `utf8mb4`、事务、JSON 和检查约束 |
| 迁移工具 | Flyway | 生产环境禁止 Hibernate/MyBatis 自动建表 |
| 鉴权 | Spring Security + Nimbus JWT | ES256 (ECDSA P-256)；私钥签名，公钥验证；Token 不落库 |
| 接口 | Spring MVC REST + JSON | 聊天、同步、附件和计划接口统一使用明确的 JSON 契约 |
| 文件解析 | Apache Tika 3.3.1 | 当前 3.x 稳定版；统一提取 PDF、Office、文本和代码正文 |
| Office 精细解析 | Apache POI 5.5.1 | Excel/PPT 需要结构化 sheet/slide 标记时使用 |
| JSON | Jackson | Spring Boot 默认；Agent 结构化输出必须二次校验 |
| 构建 | Maven Wrapper | 所有人使用仓库内 `mvnw`，避免本机 Maven 差异 |
| API 契约 | springdoc-openapi + OpenAPI 3.1 | 与 `openapi.yaml` 同步维护 |
| 测试 | JUnit 5、Mockito、Testcontainers | MySQL 集成测试不能只使用 H2 替代 |
| 监控 | Actuator + Micrometer | 健康检查、请求耗时、AI 错误率 |

Spring AI 2.0.x 官方支持 Spring Boot 4.0.x/4.1.x。DeepSeek 使用 Spring AI 原生模型 Starter，不需要伪装成 OpenAI 模型。模型名称和默认模型必须通过环境变量配置，不能硬编码；截至本文基线，建议默认 `deepseek-v4-flash`，复杂规划可切换 `deepseek-v4-pro`。

### 3.2 Maven 依赖基线

后端初始化时至少加入以下依赖。所有版本必须固定，禁止使用 `LATEST` 或 `+`：

```xml
<parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>4.1.0</version>
    <relativePath/>
</parent>

<properties>
    <java.version>17</java.version>
    <spring-ai.version>2.0.0</spring-ai.version>
    <mybatis-plus.version>3.5.17</mybatis-plus.version>
    <tika.version>3.3.1</tika.version>
    <poi.version>5.5.1</poi.version>
</properties>

<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.springframework.ai</groupId>
            <artifactId>spring-ai-bom</artifactId>
            <version>${spring-ai.version}</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-web</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-security</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.security</groupId>
        <artifactId>spring-security-oauth2-jose</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-validation</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-actuator</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.ai</groupId>
        <artifactId>spring-ai-starter-model-deepseek</artifactId>
    </dependency>
    <dependency>
        <groupId>com.baomidou</groupId>
        <artifactId>mybatis-plus-spring-boot4-starter</artifactId>
        <version>${mybatis-plus.version}</version>
    </dependency>
    <dependency>
        <groupId>com.mysql</groupId>
        <artifactId>mysql-connector-j</artifactId>
        <scope>runtime</scope>
    </dependency>
    <dependency>
        <groupId>org.flywaydb</groupId>
        <artifactId>flyway-core</artifactId>
    </dependency>
    <dependency>
        <groupId>org.flywaydb</groupId>
        <artifactId>flyway-mysql</artifactId>
    </dependency>
    <dependency>
        <groupId>org.apache.tika</groupId>
        <artifactId>tika-core</artifactId>
        <version>${tika.version}</version>
    </dependency>
    <dependency>
        <groupId>org.apache.tika</groupId>
        <artifactId>tika-parsers-standard-package</artifactId>
        <version>${tika.version}</version>
    </dependency>
    <dependency>
        <groupId>org.apache.poi</groupId>
        <artifactId>poi-ooxml</artifactId>
        <version>${poi.version}</version>
    </dependency>
</dependencies>
```

测试依赖增加 `spring-boot-starter-test`、`spring-security-test`、`testcontainers-junit-jupiter` 和 `testcontainers-mysql`。Tika 会间接引入部分 POI 依赖，提交代码前必须执行 Maven dependency tree，确保最终只保留一套 POI 版本。

### 3.3 首版不引入的组件

- **Redis**：少量测试用户暂不需要。限流先采用单实例内存令牌桶；扩容到多实例时再迁移 Redis。
- **消息队列**：P0 附件解析使用受控线程池。出现大量文件或 OCR 后再引入队列。
- **向量数据库**：P0 使用正文分段、摘要和会话内上下文；P2 再增加 Embedding 与向量检索。
- **后台管理系统**：固定账号使用迁移脚本或启动初始化器创建。

## 4. 模块划分

建议包名：`com.filemate.server`。

```text
filemate-server/
├─ pom.xml
├─ src/main/java/com/filemate/server/
│  ├─ common/          # 统一响应、异常、分页、RequestId
│  ├─ config/          # Security、AI、线程池、Jackson、CORS
│  ├─ auth/            # 登录、访客、JWT、Refresh Token
│  ├─ user/            # 固定账号与当前身份
│  ├─ conversation/    # 对话和消息
│  ├─ attachment/      # 上传、存储、解析、分段、清理
│  ├─ agent/           # Prompt、工具定义、结构化计划、执行回执
│  ├─ usage/           # Token 与错误审计
│  └─ infrastructure/  # MyBatis、存储适配器、DeepSeek 适配器
└─ src/main/resources/
   ├─ application.yml
   ├─ application-local.yml
   └─ db/migration/V1__filemate_backend.sql
```

依赖方向必须保持为：`controller -> application/service -> domain -> infrastructure`。Controller 不得直接调用 Mapper 或 DeepSeek Client。

## 5. 身份与 API Key 策略

### 5.1 固定账号

- 账号由开发/运维通过环境变量驱动的初始化器创建，不开放注册接口。
- 密码使用 BCrypt，强度不低于 12。
- 登录成功签发短期 Access Token 和一次性轮换 Refresh Token。
- 登录账号调用 AI 时使用服务器环境变量 `DEEPSEEK_API_KEY`。

### 5.2 访客

- Android 首次启动生成随机 `installationId`，调用访客会话接口换取 Guest JWT。
- 数据库只保存 `SHA-256(installationId + serverPepper)`，不保存 Android ID、IMEI、手机号等硬件标识。
- 每个 AI 请求通过 `X-DeepSeek-Api-Key` 临时传入用户自己的 Key。
- 该 Header 必须在网关、Access Log、异常日志和链路追踪中脱敏或完全排除。
- 访客也可以保存对话，但只允许持有同一 Guest JWT 的客户端访问。

## 6. 附件解析设计

### 6.1 能否直接把文件发给 Agent

可以。对 Android 用户而言是“选择文件并发送”，技术上采用两阶段协议：

1. `multipart/form-data` 上传附件，得到 `attachmentId`。
2. 轮询或订阅解析状态；状态为 `READY` 后，在消息请求中携带 `attachmentIds`。

DeepSeek Chat API 的核心输入是文本消息，不能假设模型能直接读取任意二进制文件。因此 Spring Boot 必须先完成格式识别、正文提取、清洗、分段和长度控制，再把文本上下文交给模型。

### 6.2 P0 支持范围

| 类型 | 扩展名 | 处理方式 |
|---|---|---|
| 文本与代码 | txt、md、json、xml、yaml、yml、log、java、kt、sql、properties | UTF-8 优先，检测 BOM，限制字符数 |
| PDF | pdf | Tika/PDFBox 提取可复制文本 |
| Word | doc、docx | Tika/POI 提取段落和表格文本 |
| Excel | xls、xlsx | 按工作表和单元格提取，保留 sheet 标记 |
| PowerPoint | ppt、pptx | 按幻灯片提取，保留 slide 标记 |
| CSV | csv | 识别分隔符并按行提取 |

### 6.3 P0 限制

- 单附件默认最大 20 MB；单消息最多 5 个附件，总计不超过 50 MB。
- 单附件最多保存 200,000 个提取字符；超过后保存分段摘要并标记 `TRUNCATED`。
- 不执行附件内宏、脚本或外部链接。
- 图片、扫描 PDF 需要 OCR，列为 P1。
- ZIP/RAR/7Z 不在 P0 自动解压。P1 先安全列目录，再由用户选择内部文件解析。
- APK 只分析包元数据，不反编译代码。

### 6.4 存储策略

- 开发环境：`${FILEMATE_STORAGE_ROOT}/attachments/yyyy/MM/dd/`。
- 云测试环境：服务器持久化磁盘；代码通过 `AttachmentStorage` 接口隔离，后续可换 MinIO/S3。
- 存储名使用随机 UUID，不使用原始文件名作为物理路径。
- 数据库保存原始文件名、MIME、大小、SHA-256、解析状态和 storage key。
- 对话删除时软删除消息；附件进入延迟清理队列，默认 7 天后删除原文件和正文分段。
- 用户主动删除附件时立即撤销后续访问，并异步清理物理文件。

## 7. Agent 设计

### 7.1 Agent 输入

- 用户自然语言指令。
- 最近的会话消息。
- 已解析的附件正文或摘要。
- 服务端按当前主体和 `deviceId` 从云端索引解析的候选文件。
- Android 明确选择的稳定 `selectedFileUids`（可选，最多 30 个）。
- 可用工具的 JSON Schema。

云端候选只包含稳定 `fileUid`、设备归属和允许同步的最小元数据；Android
`content://` URI、绝对路径和文件正文不得进入聊天请求或云端索引。

### 7.2 Agent 输出

普通问答返回自然语言；涉及文件操作时返回 `AgentPlan`：

```json
{
  "planId": "d3e7b6c2-5f7d-4c4e-bf5e-a0d2afde21f4",
  "summary": "将 3 个 PDF 移动到学习资料目录",
  "reason": "文件名和备注都与课程资料相关",
  "action": "MOVE",
  "affectedFileIds": [1201, 1202, 1210],
  "parameters": {"destinationHint": "学习资料"},
  "requiresConfirmation": true,
  "expiresAt": "2026-07-15T12:30:00Z"
}
```

支持的 P0 行为：

- `SEARCH`
- `RENAME`
- `MOVE`
- `MOVE_TO_TRASH`
- `TOGGLE_FAVORITE`
- `ADD_TO_VIRTUAL_CATEGORY`
- `REMOVE_FROM_VIRTUAL_CATEGORY`
- `CLEANUP_SUGGESTION`
- `ANSWER_ONLY`

模型只能提出计划，不能调用服务器代码直接操作手机文件。所有模型输出都必须经过 Jackson 反序列化、枚举白名单、文件 ID 白名单、参数长度和数量校验。

### 7.3 确认和执行

1. 后端保存 `PROPOSED` 计划并返回 Android。
2. Android 展示文件数量、具体动作和风险。
3. 用户拒绝：回传 `REJECTED`。
4. 用户确认：Android 本地执行，并逐项记录成功或失败。
5. Android 回传执行结果，后端更新为 `SUCCEEDED`、`PARTIAL_SUCCESS` 或 `FAILED`。

计划默认 15 分钟过期；过期计划不可执行。

## 8. 开发计划

以下工期按 1 名后端开发 + 1 名 Android 开发并行估算。

### 阶段 0：契约冻结（1 个工作日）

- 确认本目录的 API 和 SQL。
- 创建后端仓库、Maven Wrapper、环境配置模板。
- Android 增加 network/domain DTO 目录但不改本地文件逻辑。
- 完成标准：OpenAPI 能导入 Apifox/Postman，无未定义枚举。

### 阶段 1：基础工程与鉴权（3 个工作日）

- 初始化 Spring Boot 4.1、Spring AI 2.0、MyBatis-Plus 和 Flyway。
- 执行 V1 数据库脚本。
- 实现固定账号初始化器、登录、访客会话、刷新和退出。
- 实现统一响应、异常、RequestId 和日志脱敏。
- 完成标准：登录/访客/刷新集成测试通过，数据库不出现明文 Token。

### 阶段 2：对话与附件（4 个工作日）

- 对话 CRUD、消息分页和归属校验。
- 附件 multipart 上传、SHA-256、存储抽象和解析状态。
- Tika/POI 解析、字符限制、正文分段和清理任务。
- 完成标准：P0 格式样例均能上传、解析、删除；恶意文件名不能越权写路径。

### 阶段 3：DeepSeek 与 Agent（5 个工作日）

- 接入 Spring AI DeepSeek Starter。
- 实现服务器 Key/访客 Key 动态选择。
- 实现统一 JSON 聊天、多轮上下文、Token 统计和错误映射。
- 实现结构化计划、校验、过期和执行回执。
- 完成标准：问答、附件问答、搜索计划、移动计划和删除计划通过契约测试。

### 阶段 4：Android 对接（4 个工作日）

- Retrofit/OkHttp、Token 刷新、聊天幂等和上传进度。
- 替换 `BackendPendingAuthRepository`。
- 使用现有 `AgentRepository`，并与 Room、`FileRepository` 和云端索引同步协作。
- Agent 页面增加消息流、附件、计划确认和执行结果。
- 完成标准：本地服务器与云测试服务器均能完成端到端闭环。

### 阶段 5：安全、部署和测试（3 个工作日）

- HTTPS、CORS、限流、日志脱敏、附件清理、备份。
- Testcontainers 集成测试与 5 个并发用户压测。
- 云服务器 Docker Compose 部署和故障恢复演练。
- 完成标准：满足第四份文档中的验收清单。

预计 P0 合计约 20 个工作日；如果只有 1 名开发串行完成前后端，建议预留 5～6 周。

## 9. 后续版本路线

### V1.1

- 图片和扫描 PDF OCR。
- ZIP 安全目录读取及内部单文件解析。
- 对话导出、附件保留时长设置。
- 更细的模型超时、重试和限流策略。

### V1.2

- 大文档向量检索与跨附件问答。
- 对话自动摘要，降低多轮 Token 消耗。
- 多文件对比、合同/论文结构化提取。
- 相似文件识别和智能重命名建议。

### V2.0

- 可插拔模型供应商。
- 用户自定义 Agent 工具和规则模板。
- 可选的跨设备设置同步；默认仍不上传完整手机文件索引。
- 仅在用户规模确实需要时增加 Redis、消息队列和对象存储集群。
### CLEANUP 智能体架构补充

`CleanupAgent` 是只读的清理建议智能体，处理链路如下：

```text
ROUTE → CleanupAgent → CleanupIntentDTO
                 → CleanupDateRangeResolver
                 → CleanupCandidateService（最多 100 条）
                 → CleanupSuggestionRuleEngine（最多 30 条）
                 → ANSWER / FILE_LIST（不生成计划）
```

模型不能提供文件身份、路径、URI 或删除动作。候选查询和清理理由完全由服务端代码确定，当前规则覆盖临时文件、零字节文件、重复内容、大型安装包和大型压缩包，并排除收藏、失效、软删除、活动计划文件及重复组保留文件。用户选择建议后，后续删除行为由 DELETE_FILE 智能体负责。
