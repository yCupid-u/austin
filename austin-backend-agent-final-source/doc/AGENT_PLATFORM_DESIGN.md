# Austin Agent 智能诊断平台设计方案

> 文档性质：中长期平台架构方案。  
> 当前版本只实现只读单消息诊断、规则分析、可选模型增强和基础治理。  
> Agent Studio、多 Agent、ClickHouse TraceEvent 及受控写操作属于演进目标。
> 当前使用方式参见 [Agent 使用与开发文档](./AGENT.md)。

## 1. 建设目标

在 Austin 消息推送中台中增加独立的 `austin-agent` 智能模块，让运营、研发和客服可以直接用自然语言操作平台：

> 为什么消息 `msg-20260727-001` 没发送成功？

> 这条消息现在到 Kafka、消费者还是短信供应商了？

> 帮我检查模板 1001 最近一小时失败率升高的原因。

> 使用模板 1001 给测试用户发送一条消息。

同时提供可视化 **Agent Studio**，允许有权限的用户手动配置：

- Agent 名称、用途和适用环境。
- System Prompt 与版本。
- 可调用工具。
- 模型、温度、最大 Tool 轮次和超时。
- RAG 知识库。
- 诊断工作流。
- 写操作审批策略。
- 输出格式和数据脱敏策略。

设计原则：

1. LLM 负责理解和表达，确定性程序负责查询、诊断和执行。
2. Agent 不直接执行 SQL、Redis 命令或任意 HTTP 请求。
3. 所有平台能力封装为强类型 Tool 或 MCP Tool。
4. 默认只读；发送、重试、撤回必须确认、鉴权、幂等和审计。
5. 每个结论必须能回溯到 TraceEvent、指标、配置或渠道回执。

## 2. 推荐技术栈

### 2.1 Agent 服务

Agent 与当前 Java 8 / Spring Boot 2.5 后端解耦，作为独立服务演进：

| 层次 | 推荐技术 | 用途 |
| --- | --- | --- |
| 运行时 | Java 21、Spring Boot 3.x | 独立部署、现代 Java 能力 |
| AI 框架 | Spring AI | ChatClient、Tool Calling、RAG、Chat Memory、MCP |
| 图工作流 | LangGraph4j 或自研状态机 | 诊断、多步查询、人工确认、失败恢复 |
| 模型网关 | LiteLLM 或企业内部 Model Gateway | 多模型路由、限流、成本与降级 |
| 模型 | OpenAI-compatible / 私有模型 / 云模型 | 可插拔，不绑定单一供应商 |
| API | REST + SSE，内部 gRPC 可选 | 对话流式输出、内部高效调用 |
| 工作流 | Temporal | 长任务、等待审批、重试、可恢复执行 |
| 规则 | Drools 或轻量规则 DSL | 确定性故障诊断 |
| MCP | Spring AI MCP Server | 将 Austin 能力标准化为可复用工具 |

Spring AI 原生提供模型抽象、Tool Calling、RAG、Vector Store、Advisors 和 MCP，适合以 Spring 为主的现有技术团队。Tool Calling 使用 JSON Schema 约束参数，应用程序仍掌握实际执行权。

### 2.2 数据与检索

| 技术 | 用途 |
| --- | --- |
| PostgreSQL 16 | Agent 配置、会话、审批、审计、Prompt 版本 |
| pgvector | Runbook、错误码、故障案例向量检索 |
| Redis Cluster | 会话热数据、分布式锁、幂等、短期 Trace |
| Kafka | TraceEvent、Agent 审计事件、异步诊断任务 |
| OpenSearch | 跨日志、错误码、TraceEvent 全文检索 |
| ClickHouse | 大规模历史消息链路与失败聚合分析 |
| MinIO | 文档、Runbook、脱敏故障附件 |

MVP 可以只使用 MySQL、Redis、Kafka 和 pgvector；OpenSearch、ClickHouse、MinIO 在数据量或检索复杂度达到阈值后引入。

### 2.3 可观测性

| 技术 | 用途 |
| --- | --- |
| OpenTelemetry | Agent、Tool、Austin、MQ、渠道调用统一 Trace |
| Micrometer | Spring 指标 |
| Prometheus + Grafana | 监控和看板 |
| Tempo | 分布式 Trace |
| Loki | 日志 |
| Alertmanager | 告警 |
| Langfuse 或 OpenLLMetry | Prompt、模型调用、Token、Agent 轨迹评测 |

OpenTelemetry 统一产生和导出 trace、metric、log，`traceId` 应贯穿：

```text
用户会话 → Agent → Tool → Austin API → MQ Producer
→ MQ Consumer → Handler → 第三方渠道 → 回执
```

### 2.4 安全与治理

| 技术 | 用途 |
| --- | --- |
| Keycloak / 企业 IAM | OIDC、SSO、用户身份 |
| OPA | Tool 级策略决策 |
| HashiCorp Vault / KMS | 模型与渠道密钥 |
| Spring Security | API、方法和租户权限 |
| Resilience4j | 限流、隔离、超时、熔断 |
| JSON Schema | Tool 参数和模型输出校验 |
| Testcontainers | MQ、Redis、数据库集成测试 |

## 3. 引入 Agent 后的最终架构

```mermaid
flowchart TB
    subgraph Users["用户与入口"]
        Admin["Austin Admin"]
        AgentUI["Agent Studio / Chat Console"]
        Biz["业务系统 / SDK"]
        IM["企微 / 钉钉 / 飞书机器人"]
        Ops["研发 / 运营 / 客服"]
    end

    subgraph Gateway["统一接入层"]
        APIGW["API Gateway"]
        IAM["Keycloak / 企业 IAM"]
        BFF["Agent BFF<br/>REST + SSE"]
    end

    subgraph AgentPlatform["austin-agent 智能平台 · Java 21 / Spring Boot 3"]
        Router["Intent Router<br/>意图与实体识别"]
        Orchestrator["Agent Orchestrator<br/>Spring AI"]
        Graph["Diagnosis Graph<br/>LangGraph4j / 状态机"]
        Memory["Conversation Memory"]
        RAG["RAG Service"]
        Policy["Policy Engine<br/>RBAC / OPA / 脱敏"]
        HITL["Human-in-the-loop<br/>确认 / 审批"]
        Evaluator["Answer Validator<br/>事实引用 / Schema 校验"]
        Audit["Agent Audit"]
        ModelGW["Model Gateway<br/>多模型路由与降级"]
    end

    subgraph AgentStudio["Agent Studio 可配置层"]
        Definition["Agent Definition"]
        Prompt["Prompt Registry / 版本管理"]
        Workflow["Workflow Designer"]
        Binding["Tool Binding"]
        KBConfig["Knowledge Base Config"]
        Approval["Approval Policy"]
        Evaluation["Dataset / Evaluation"]
    end

    subgraph ToolPlane["Tool / MCP 能力平面"]
        Registry["Tool Registry"]
        AustinMCP["Austin MCP Server"]
        TraceTool["trace_message"]
        SearchTool["search_messages"]
        TemplateTool["get_template"]
        MQTool["inspect_mq"]
        ChannelTool["inspect_channel"]
        MetricsTool["query_metrics"]
        LogTool["search_logs"]
        SendTool["send_message"]
        RetryTool["retry_message"]
        RecallTool["recall_message"]
    end

    subgraph AustinCore["Austin 消息中台"]
        Web["austin-web<br/>模板 / 账号 / 发送 API"]
        Diagnostic["austin-diagnostic-api"]
        Service["austin-service-api / impl<br/>发送流水线"]
        MQFacade["austin-support<br/>MQ 抽象"]
        Handler["austin-handler<br/>消费 / 规则 / 渠道发送"]
        Cron["austin-cron<br/>批量 / 延迟 / Token"]
        Stream["austin-stream<br/>实时 Trace"]
        House["austin-data-house"]
    end

    subgraph Messaging["消息基础设施"]
        Kafka["Kafka"]
        Rabbit["RabbitMQ"]
        Rocket["RocketMQ"]
        DLQ["Retry Topic / DLQ"]
    end

    subgraph Channels["外部发送渠道"]
        SMS["短信供应商"]
        Mail["邮件"]
        Push["App Push"]
        WeChat["微信 / 企业微信"]
        Ding["钉钉 / 飞书"]
        Ali["支付宝小程序"]
    end

    subgraph DataPlane["数据与知识平面"]
        MySQL[("MySQL<br/>模板 / 账号 / 消息")]
        Postgres[("PostgreSQL<br/>Agent 配置 / 会话 / 审计")]
        PGVector[("pgvector<br/>Runbook / 错误码 / 案例")]
        Redis[("Redis Cluster<br/>短期 Trace / Memory / 幂等")]
        OpenSearch[("OpenSearch<br/>日志与事件检索")]
        ClickHouse[("ClickHouse<br/>历史链路分析")]
        MinIO[("MinIO<br/>知识文档")]
    end

    subgraph Observability["统一可观测平台"]
        OTel["OpenTelemetry Collector"]
        Prom["Prometheus"]
        Grafana["Grafana"]
        Tempo["Tempo"]
        Loki["Loki"]
        LangObs["Langfuse / AI Observability"]
    end

    Admin --> APIGW
    AgentUI --> BFF
    Biz --> APIGW
    IM --> APIGW
    Ops --> AgentUI
    APIGW --> IAM
    BFF --> IAM

    BFF --> Router --> Orchestrator
    Orchestrator --> Graph
    Orchestrator <--> Memory
    Orchestrator --> RAG
    Orchestrator --> Policy
    Policy --> HITL
    Graph --> Registry
    Registry --> AustinMCP
    Orchestrator --> Evaluator
    Orchestrator --> Audit
    Orchestrator --> ModelGW

    Definition --> Orchestrator
    Prompt --> Orchestrator
    Workflow --> Graph
    Binding --> Registry
    KBConfig --> RAG
    Approval --> Policy
    Evaluation --> Evaluator

    AustinMCP --> TraceTool
    AustinMCP --> SearchTool
    AustinMCP --> TemplateTool
    AustinMCP --> MQTool
    AustinMCP --> ChannelTool
    AustinMCP --> MetricsTool
    AustinMCP --> LogTool
    AustinMCP --> SendTool
    AustinMCP --> RetryTool
    AustinMCP --> RecallTool

    TraceTool --> Diagnostic
    SearchTool --> Diagnostic
    TemplateTool --> Web
    SendTool --> Service
    RetryTool --> Service
    RecallTool --> Service
    MQTool --> Messaging
    ChannelTool --> Handler
    MetricsTool --> Prom
    LogTool --> OpenSearch

    Web --> MySQL
    Service --> MQFacade
    MQFacade --> Kafka
    MQFacade --> Rabbit
    MQFacade --> Rocket
    Kafka --> Handler
    Rabbit --> Handler
    Rocket --> Handler
    DLQ --> Handler
    Handler --> Channels
    Cron --> Service
    Kafka --> Stream
    Stream --> Redis
    Stream --> ClickHouse
    Kafka --> House

    RAG --> PGVector
    RAG --> MinIO
    Memory --> Redis
    Audit --> Postgres
    AgentStudio --> Postgres
    Diagnostic --> Redis
    Diagnostic --> ClickHouse
    Diagnostic --> OpenSearch

    AgentPlatform --> OTel
    AustinCore --> OTel
    Messaging --> OTel
    OTel --> Prom
    OTel --> Tempo
    OTel --> Loki
    Prom --> Grafana
    Tempo --> Grafana
    Loki --> Grafana
    Orchestrator --> LangObs
```

## 4. Agent Studio：让用户可以手动修改 Agent

### 4.1 配置对象

```java
public class AgentDefinition {
    private Long id;
    private String tenantId;
    private String code;
    private String name;
    private AgentType type;
    private String description;
    private String modelProfile;
    private Long promptVersionId;
    private Long workflowVersionId;
    private Set<String> toolCodes;
    private Set<Long> knowledgeBaseIds;
    private Long approvalPolicyId;
    private Integer maxToolRounds;
    private Integer timeoutSeconds;
    private Boolean enabled;
    private Long version;
}
```

### 4.2 可视化页面

Agent Studio 包含：

1. **基本信息**：名称、用途、角色、租户、环境。
2. **Prompt 编辑器**：系统提示词、变量、版本 Diff、灰度发布和回滚。
3. **模型配置**：主模型、备用模型、温度、Token 上限、超时、成本上限。
4. **工具中心**：勾选允许调用的 Tool；写工具单独标记风险级别。
5. **工作流画布**：拖拽意图识别、查询、判断、人工确认、回答节点。
6. **知识库**：选择错误码、Runbook、故障案例和业务说明。
7. **权限策略**：哪些角色可查询、发送、重试、撤回。
8. **调试台**：显示 Tool 调用、耗时、脱敏参数和结构化返回。
9. **评测中心**：上传问题集，比较正确率、Tool 选择、耗时和成本。
10. **版本发布**：草稿、测试、灰度、生产、回滚。

### 4.3 版本与发布

每次修改形成不可变版本：

```text
Agent Draft
  → Schema 校验
  → 安全扫描
  → 离线 Evaluation
  → 测试环境
  → 小流量灰度
  → 生产发布
```

生产版本不能直接编辑，只能基于版本创建新草稿。Prompt、Workflow、Tool Binding 和 Policy 均独立版本化。

## 5. 单消息诊断工作流

```mermaid
flowchart TD
    Q["用户提问"] --> Intent{"能否识别 messageId / bizId？"}
    Intent -- 否 --> Search["按模板、接收人、时间范围检索候选消息"]
    Search --> Confirm["用户确认目标消息"]
    Intent -- 是 --> Auth["租户与数据权限校验"]
    Confirm --> Auth
    Auth --> Trace["查询 TraceEvent 时间线"]
    Trace --> Stage{"最后确认阶段"}

    Stage -->|无 API_RECEIVED| Gateway["检查调用方 / 网关"]
    Stage -->|无 MQ_PUBLISHED| BeforeMQ["检查模板、参数、发送流水线"]
    Stage -->|有发布无消费| Backlog["检查 Consumer Lag / 路由 / 实例"]
    Stage -->|规则拦截| Rule["解释屏蔽 / 去重 / 白名单 / 限流"]
    Stage -->|CHANNEL_REJECTED| ProviderError["查询供应商错误码"]
    Stage -->|ACCEPTED 无回执| Receipt["查询第三方回执"]
    Stage -->|DELIVERED| Success["确认送达"]
    Stage -->|证据缺失| Unknown["标记 UNKNOWN，不进行猜测"]

    Gateway --> Report["生成 DiagnosisReport"]
    BeforeMQ --> Report
    Backlog --> Report
    Rule --> Report
    ProviderError --> Report
    Receipt --> Report
    Success --> Report
    Unknown --> Report
    Report --> Answer["事实 + 证据 + 当前阶段 + 建议操作"]
```

### 5.1 诊断状态机

需要将当前粗粒度 `AnchorInfo` 升级为：

```text
API_RECEIVED
→ TEMPLATE_LOADED
→ PARAMETER_VALIDATED
→ TASK_ASSEMBLED
→ MQ_PUBLISHING
→ MQ_PUBLISHED
→ MQ_CONSUMED
→ RULE_CHECKED
→ CHANNEL_REQUEST
→ CHANNEL_ACCEPTED / CHANNEL_REJECTED
→ PROVIDER_DELIVERED / PROVIDER_UNDELIVERED
```

每个 TraceEvent 记录：

- `traceId`、`messageId`、`bizId`、`businessId`
- `tenantId`、接收人 Hash
- 阶段、状态、时间
- Topic、Partition、Offset、Consumer Group
- 消费实例、重试次数、DLQ
- 渠道、Provider Message ID、错误码
- 调用耗时、脱敏扩展字段

## 6. 核心 Agent Tools

| Tool | 作用 | 数据源 | 风险 |
| --- | --- | --- | --- |
| `trace_message` | 查询消息全过程 | Redis / ClickHouse | 只读 |
| `search_messages` | 查找目标消息 | MySQL / OpenSearch | 只读 |
| `diagnose_message` | 执行确定性诊断 | Diagnosis Engine | 只读 |
| `inspect_mq` | 查询 Offset、Lag、重试、DLQ | MQ Admin API | 只读 |
| `inspect_channel` | 查询账号、Token、错误率和回执 | Handler / Provider | 只读或探测 |
| `get_template` | 查询模板、屏蔽和去重策略 | MySQL | 只读 |
| `search_logs` | 按 traceId 检索日志 | OpenSearch | 只读 |
| `query_metrics` | 查询平台指标 | Prometheus | 只读 |
| `send_message` | 发送消息 | Service API | 高风险 |
| `retry_message` | 创建新重发任务 | Service API | 高风险 |
| `recall_message` | 撤回消息 | Service API | 高风险 |

Tool 输出必须是结构化 DTO，不把原始日志全文直接交给模型。

## 7. 多 Agent 设计

不建议一开始建设完全自治的多 Agent。推荐“一个主 Agent + 多个专用子图”：

```text
Supervisor Agent
├── Message Diagnosis Graph
├── MQ Diagnosis Graph
├── Channel Diagnosis Graph
├── Template Analysis Graph
├── Operations Graph
└── Knowledge Answer Graph
```

主 Agent 只负责路由。每个子图拥有最小工具集合，降低错误 Tool 选择和越权风险。

后期可演进为：

- `DiagnosisAgent`：单消息诊断。
- `MQAgent`：积压、消费者和死信分析。
- `ChannelAgent`：第三方错误码和渠道健康。
- `AnalyticsAgent`：失败趋势和模板效果分析。
- `OpsAgent`：只读巡检与 Runbook。
- `ActionAgent`：发送、重试、撤回，必须经过审批节点。

## 8. 确定性诊断规则

| 证据 | 结论 |
| --- | --- |
| 没有 `API_RECEIVED` | 平台未收到请求或追踪已过期 |
| 有 API 事件，无 `MQ_PUBLISHED` | 发送前校验、模板或 Producer 失败 |
| 有 `MQ_PUBLISHED`，无 `MQ_CONSUMED` | 消费积压、消费者离线或路由错误 |
| 出现 `NIGHT_SHIELD` | 夜间屏蔽 |
| 出现 `DEDUPLICATED` | 内容或频次去重 |
| 出现 `RATE_LIMITED` | 平台或渠道限流 |
| 有 `CHANNEL_REQUEST`，无返回 | 渠道超时或进程中断 |
| `CHANNEL_REJECTED` | 第三方渠道明确拒绝 |
| `CHANNEL_ACCEPTED`，无最终回执 | 渠道已受理，最终状态未知 |
| `PROVIDER_UNDELIVERED` | 运营商或终端未送达 |

LLM 只能解释 `DiagnosisReport`，不得覆盖诊断引擎的确定性结论。

## 9. 安全边界

- 每个 Tool 独立权限，例如 `message:trace`、`message:send`。
- 所有查询强制注入服务端 `tenantId`。
- 手机、邮箱、OpenID 默认脱敏。
- 密钥、Token、密码永远不能进入模型上下文。
- Prompt 中的“忽略规则”“执行 SQL”等内容不能改变 Tool Policy。
- 写操作先生成预览，再签发短期确认令牌。
- `send/retry/recall` 必须包含幂等键。
- Agent Studio 发布必须经过安全扫描和评测。
- 对话、Tool 调用和写操作全部审计。

## 10. 数据表

建议新增：

- `agent_definition`
- `agent_version`
- `prompt_template`
- `prompt_version`
- `workflow_definition`
- `workflow_version`
- `agent_tool_binding`
- `knowledge_base`
- `approval_policy`
- `agent_conversation`
- `agent_message`
- `agent_tool_call`
- `agent_action_audit`
- `agent_evaluation_dataset`
- `agent_evaluation_result`

配置表存 PostgreSQL，业务消息仍由 Austin 原有存储管理。

## 11. 实施路线

### Phase 1：只读诊断 MVP

- `austin-agent`
- `austin-diagnostic-api`
- Agent Chat 页面
- `trace_message`、`search_messages`、`get_template`
- 确定性诊断规则
- Agent 调用审计

### Phase 2：全链路 TraceEvent

- MQ Producer / Consumer 埋点
- Consumer Lag、重试和 DLQ
- 渠道错误码、Provider Message ID 和最终回执
- OpenTelemetry 全链路
- `inspect_mq`、`inspect_channel`

### Phase 3：Agent Studio

- Prompt、模型、Tool、工作流和知识库配置
- 版本、灰度、回滚
- Evaluation Dataset
- 多 Agent 子图

### Phase 4：受控操作

- 发送、重试、撤回
- Human-in-the-loop
- Temporal 长工作流
- RBAC、OPA、幂等和审批

### Phase 5：智能运营

- 失败聚类和趋势归因
- 告警自动收集证据
- Runbook 推荐
- 容量预测和渠道质量评分

## 12. 推荐落地组合

兼顾“技术先进”和“实际可维护”，推荐最终组合：

```text
Java 21 + Spring Boot 3 + Spring AI
+ LangGraph4j 状态图
+ MCP Tool Server
+ PostgreSQL / pgvector
+ Redis Cluster
+ Kafka
+ OpenSearch
+ ClickHouse
+ Temporal
+ OpenTelemetry
+ Prometheus / Grafana / Tempo / Loki
+ Keycloak / OPA / Vault
+ Testcontainers
```

其中必须首先落地的是 Spring AI Tool Calling、确定性 Diagnosis Engine、TraceEvent、权限审计和 Agent Studio 版本管理。其他组件按数据规模和团队运维能力逐步开启。
