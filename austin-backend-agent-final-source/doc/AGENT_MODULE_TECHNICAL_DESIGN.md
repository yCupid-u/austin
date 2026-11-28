# Austin Agent 模块技术方案

> 文档性质：技术设计与演进方案。  
> 当前已实现范围请以 [Agent 使用与开发文档](./AGENT.md) 为准。  
> 本文中的发送、重试、MQ 检查、渠道检查和长期存储属于后续规划，
> 不代表当前版本已经开放。

## 1. 背景与目标

Austin 当前已经拥有模板管理、消息发送、消息撤回以及基于 `messageId`、`businessId`、接收人的链路查询能力，但使用这些能力需要用户理解接口、状态码、Redis Key、MQ Topic 和各渠道实现。

新增 `austin-agent` 模块，为用户提供自然语言入口，例如：

- “给用户 138****0000 发送模板 1001。”
- “消息 `msg-xxx` 为什么没发出去？”
- “这条消息现在走到哪里了？”
- “昨天模板 1001 的失败主要集中在哪个环节？”
- “检查这个短信渠道账号是否配置正确。”
- “重新发送这条失败消息。”（需要确认和授权）

模块目标：

1. 把自然语言转化为受控、可审计的 Austin 工具调用。
2. 对单条消息形成确定性的端到端诊断报告。
3. 明确区分“事实”“规则判断”“推测”，避免模型臆断。
4. 默认只读；发送、重发、撤回等操作必须经过权限校验和用户确认。
5. 所有 Agent 行为可追踪、可回放、可审计。

非目标：

- 不让大模型直接连接 MySQL、Redis、Kafka 或执行任意 SQL。
- 不让大模型自行修改模板、账号或生产配置。
- 不用大模型替代确定性的链路状态机和告警系统。
- 第一阶段不自动修复生产故障。

## 2. 总体设计原则

### 2.1 模型负责理解与编排，代码负责事实与判断

- LLM：意图识别、参数补全、选择诊断工具、解释结果。
- Tool：执行受限查询或操作，返回结构化结果。
- Diagnosis Engine：根据状态机和证据生成确定性诊断结论。
- Policy Engine：鉴权、数据脱敏、操作确认、限流。

### 2.2 只读优先，写操作分级

| 级别 | 操作 | 默认策略 |
| --- | --- | --- |
| L0 | 查询模板、链路、MQ、渠道状态 | 有权限即可执行 |
| L1 | 渠道连通性测试、Dry Run | 明确提示后执行 |
| L2 | 发送测试消息、重新发送 | 二次确认、幂等键、审计 |
| L3 | 批量发送、撤回、修改配置 | 强权限、审批或关闭 Agent 能力 |

### 2.3 每个结论必须携带证据

诊断输出至少包含：

- `conclusion`：结论。
- `confidence`：`CONFIRMED`、`LIKELY`、`UNKNOWN`。
- `evidence`：事件、错误码、配置或指标。
- `currentStage`：最后确认到达的阶段。
- `nextActions`：下一步建议。
- `safeActions`：当前用户可执行的受控动作。

## 3. 总体架构

```mermaid
flowchart TB
    subgraph User["用户入口"]
        Admin["austin-admin Agent 对话页"]
        APIClient["业务系统 Agent API"]
        IMBot["可选：企微 / 钉钉 / 飞书机器人"]
    end

    subgraph Agent["austin-agent"]
        Gateway["AgentController / SSE"]
        Session["会话与上下文管理"]
        Orchestrator["AgentOrchestrator<br/>意图识别 / Tool Calling"]
        Policy["Policy Engine<br/>RBAC / 脱敏 / 确认 / 限流"]
        Diagnosis["Diagnosis Engine<br/>确定性链路状态机"]
        Tools["Austin Tool Registry"]
        Knowledge["Knowledge Service<br/>错误码 / Runbook / 配置说明"]
        Audit["Agent Audit Service"]
    end

    subgraph ToolsLayer["受控工具层"]
        MessageTool["MessageTraceTool"]
        TemplateTool["TemplateTool"]
        MQTool["MqTraceTool"]
        ChannelTool["ChannelDiagnosticTool"]
        MetricsTool["MetricsTool"]
        SendTool["SendMessageTool"]
        RetryTool["RetryMessageTool"]
    end

    subgraph Austin["Austin 现有模块"]
        Web["austin-web"]
        Service["austin-service-api / impl"]
        Support["austin-support"]
        Handler["austin-handler"]
        Cron["austin-cron"]
        Stream["austin-stream"]
    end

    subgraph Infra["基础设施与外部系统"]
        MySQL[("MySQL")]
        Redis[("Redis")]
        Kafka["Kafka / RabbitMQ / RocketMQ"]
        Prom["Prometheus"]
        Logs["Graylog / 日志平台"]
        Channels["短信 / 邮件 / 微信 / 钉钉 / 飞书等"]
        LLM["LLM Provider"]
    end

    Admin --> Gateway
    APIClient --> Gateway
    IMBot --> Gateway
    Gateway --> Session --> Orchestrator
    Orchestrator <--> LLM
    Orchestrator --> Policy
    Policy --> Tools
    Tools --> Diagnosis
    Tools --> Knowledge
    Tools --> Audit

    Tools --> MessageTool
    Tools --> TemplateTool
    Tools --> MQTool
    Tools --> ChannelTool
    Tools --> MetricsTool
    Tools --> SendTool
    Tools --> RetryTool

    MessageTool --> Service
    TemplateTool --> Web
    MQTool --> Support
    ChannelTool --> Handler
    MetricsTool --> Prom
    SendTool --> Service
    RetryTool --> Service

    Service --> MySQL
    Service --> Redis
    Support --> Kafka
    Handler --> Channels
    Stream --> Redis
    MQTool --> Kafka
    ChannelTool --> Logs
    Audit --> MySQL
```

## 4. 模块组织

建议在 Maven 根项目增加：

```text
austin-agent/
└── src/main/java/com/xingxing/austin/agent/
    ├── controller/          # Chat、会话、确认接口
    ├── application/         # Agent 用例编排
    ├── orchestrator/        # LLM 调用和 Tool Calling 循环
    ├── tool/                # 工具定义、注册和执行
    │   ├── trace/
    │   ├── template/
    │   ├── mq/
    │   ├── channel/
    │   └── action/
    ├── diagnosis/           # 确定性诊断状态机和规则
    ├── knowledge/           # 错误码、Runbook 检索
    ├── policy/              # RBAC、脱敏、审批、限流
    ├── session/             # 对话上下文
    ├── audit/               # 调用与操作审计
    ├── domain/              # AgentRequest、ToolResult、DiagnosisReport
    └── config/              # 模型、超时、工具开关配置
```

依赖方向：

```text
austin-agent
  ├── austin-service-api
  ├── austin-common
  └── 新增的 austin-diagnostic-api

austin-agent 不直接依赖具体 DAO、RedisTemplate 或 MQ Client。
```

建议新增轻量 `austin-diagnostic-api`，把诊断查询契约从 Web 展示 VO 中拆出，避免 Agent 依赖 AMIS 页面结构。

部署建议：

- 代码上作为 Maven 模块纳入仓库。
- 运行时优先作为独立 Spring Boot 服务部署。
- 通过内部 API 调用 Austin，避免 Agent 的模型依赖和长连接影响核心发送服务。

## 5. Agent 核心流程

```mermaid
sequenceDiagram
    participant U as 用户
    participant A as Agent
    participant P as Policy Engine
    participant T as Tool Registry
    participant D as Diagnosis Engine
    participant S as Austin / 基础设施

    U->>A: 为什么消息 msg-123 没发出去？
    A->>A: 识别意图 DIAGNOSE_MESSAGE
    A->>P: 校验租户、数据权限、查询权限
    P-->>A: 允许，只读
    A->>T: trace_message(messageId=msg-123)
    T->>S: 查询消息主记录和 TraceEvent
    S-->>T: 结构化事件时间线
    A->>T: get_template / inspect_mq / inspect_channel
    T->>S: 查询模板、MQ 和渠道证据
    S-->>T: 结构化证据
    T->>D: 汇总事实
    D->>D: 状态机 + 诊断规则
    D-->>A: DiagnosisReport
    A-->>U: 当前到达位置、失败原因、证据和建议
```

推荐 Tool Calling 最大循环次数为 8，每次工具调用设置独立超时，总会话设置 30～60 秒诊断预算。

## 6. 意图模型

```java
public enum AgentIntent {
    SEND_MESSAGE,
    TRACE_MESSAGE,
    DIAGNOSE_MESSAGE,
    EXPLAIN_FAILURE,
    QUERY_TEMPLATE_STATS,
    CHECK_CHANNEL,
    RETRY_MESSAGE,
    RECALL_MESSAGE,
    UNKNOWN
}
```

参数实体：

```java
public class AgentContext {
    private String tenantId;
    private String operatorId;
    private Set<String> roles;
    private String conversationId;
    private String messageId;
    private String bizId;
    private Long businessId;
    private Long templateId;
    private String receiver;
    private Integer channelType;
    private String environment;
}
```

信息不足时必须追问。例如用户只说“这条短信为什么失败”，Agent 应要求提供 `messageId`、`bizId`、接收人加时间范围，不能自行猜测。

## 7. 工具设计

所有工具使用固定 JSON Schema，禁止模型构造 SQL、Redis Key 或任意 URL。

### 7.1 `trace_message`

输入：

```json
{
  "messageId": "msg-123",
  "includeProviderReceipt": true
}
```

输出：

```json
{
  "messageId": "msg-123",
  "businessId": 2000001720230815,
  "templateId": 17,
  "channel": "SMS",
  "receiverMasked": "138****0000",
  "currentStage": "CHANNEL_REQUEST",
  "events": [],
  "complete": false
}
```

### 7.2 `search_messages`

用于没有 `messageId` 的情况，通过以下组合查询：

- `bizId`
- `businessId`
- `templateId`
- 脱敏接收人
- 时间范围
- 渠道

必须限制时间范围和返回条数，避免越权枚举消息。

### 7.3 `get_template`

返回模板状态、审核状态、发送渠道、屏蔽策略、渠道账号、变量定义，但不返回明文密钥。

### 7.4 `inspect_mq`

返回：

- Producer 投递结果。
- Topic、Partition、Offset。
- Consumer Group。
- 消费延迟。
- 是否进入重试队列或死信队列。
- 对应消费者实例。

禁止向模型返回其他租户的消息内容。

### 7.5 `inspect_channel`

返回：

- 渠道账号是否启用。
- 必需配置是否完整。
- Token 是否有效。
- 最近错误率与限流状态。
- Provider 错误码及标准化解释。
- 第三方消息 ID 和回执状态。

### 7.6 `send_message`

写操作，必须包含：

```json
{
  "templateId": 1001,
  "receiver": ["13800000000"],
  "variables": {},
  "idempotencyKey": "agent-conversation-turn-id",
  "dryRun": false,
  "confirmationToken": "short-lived-token"
}
```

执行前先返回发送预览，包括模板、渠道、接收人数、脱敏接收人、预计影响。用户确认后才签发短时 `confirmationToken`。

### 7.7 `retry_message`

不建议直接复用旧消息 ID。应创建新的发送任务，并记录：

- `originalMessageId`
- `retryMessageId`
- `retryReason`
- `operatorId`
- `agentConversationId`

通过幂等键避免重复重发。

## 8. 可观测数据改造

### 8.1 现状缺口

当前 `AnchorInfo` 只有：

- `bizId`
- `messageId`
- `ids`
- `state`
- `businessId`
- `logTimestamp`

只能回答消息到达了粗粒度的哪个业务状态，无法可靠回答：

- Producer 是否真正写入 MQ。
- 消息在哪个 Topic、Partition 和 Offset。
- 哪个消费者实例处理。
- 消费是否重试或进入死信队列。
- 调用渠道耗时、错误码和第三方消息 ID。
- 渠道是否最终送达。

### 8.2 新增统一事件模型

建议新增：

```java
public class TraceEvent {
    private String eventId;
    private String traceId;
    private String messageId;
    private String bizId;
    private Long businessId;
    private String tenantId;
    private String receiverHash;
    private TraceStage stage;
    private TraceStatus status;
    private String reasonCode;
    private String reasonMessage;
    private String topic;
    private Integer partition;
    private Long offset;
    private String consumerGroup;
    private String instanceId;
    private Integer attempt;
    private String provider;
    private String providerMessageId;
    private String providerCode;
    private Long durationMs;
    private Long timestamp;
    private Map<String, String> attributes;
}
```

建议阶段：

```java
public enum TraceStage {
    API_RECEIVED,
    TEMPLATE_LOADED,
    PARAMETER_VALIDATED,
    TASK_ASSEMBLED,
    MQ_PUBLISHING,
    MQ_PUBLISHED,
    MQ_CONSUMED,
    RULE_DISCARD,
    NIGHT_SHIELD,
    DEDUPLICATED,
    RATE_LIMITED,
    CHANNEL_REQUEST,
    CHANNEL_ACCEPTED,
    CHANNEL_REJECTED,
    PROVIDER_DELIVERED,
    PROVIDER_UNDELIVERED,
    RETRY_SCHEDULED,
    DEAD_LETTERED,
    RECALL_REQUESTED,
    RECALLED
}
```

### 8.3 存储策略

- Kafka `austinTraceEvent`：完整事件流。
- Redis：最近 72 小时单消息时间线，适合在线诊断。
- MySQL：消息诊断索引、最终状态和 Agent 审计。
- Hive/ClickHouse/Elasticsearch：长期聚合与历史诊断，可按现有基础设施选型。
- Prometheus：只存指标，不用于单消息事实查询。

Redis Key 示例：

```text
Austin:Trace:Message:{tenantId}:{messageId}
Austin:Trace:Biz:{tenantId}:{bizId}
Austin:Trace:Provider:{providerMessageId}
```

所有 Key 设置 TTL；长期查询回退到历史存储。

## 9. 确定性诊断引擎

LLM 不直接判断故障根因。`DiagnosisEngine` 根据最后成功事件、失败事件和外部证据执行规则。

| 已有证据 | 诊断结论 | 下一步 |
| --- | --- | --- |
| 无 `API_RECEIVED` | Austin 未收到或记录已过期 | 检查调用方日志、网关和时间范围 |
| 有 API 事件，无 `MQ_PUBLISHED` | 发送前校验或 MQ Producer 失败 | 查看参数、模板、Producer 错误 |
| 有 `MQ_PUBLISHED`，无 `MQ_CONSUMED` | 消费积压、消费者离线或路由错误 | 查询 Consumer Lag 和实例健康 |
| 有 `MQ_CONSUMED`，出现 `RULE_DISCARD` | 消息被业务规则主动丢弃 | 返回具体规则和配置 |
| 出现 `NIGHT_SHIELD` | 夜间屏蔽 | 返回预计恢复发送时间 |
| 出现 `DEDUPLICATED` | 内容或频次去重 | 返回窗口、命中规则和前序消息 |
| 有 `CHANNEL_REQUEST`，无结果 | 渠道超时或进程中断 | 查看调用耗时、日志和重试状态 |
| `CHANNEL_REJECTED` | 第三方渠道拒绝 | 解释 Provider 错误码 |
| `CHANNEL_ACCEPTED`，无送达回执 | 渠道已受理，最终状态未知 | 查询 Provider Receipt |
| `PROVIDER_UNDELIVERED` | 运营商或终端未送达 | 返回最终回执原因 |

报告对象：

```java
public class DiagnosisReport {
    private String messageId;
    private TraceStage currentStage;
    private String conclusion;
    private DiagnosisConfidence confidence;
    private List<DiagnosisEvidence> evidence;
    private List<String> possibleCauses;
    private List<RecommendedAction> nextActions;
    private List<AgentAction> safeActions;
}
```

## 10. 知识库

知识库只负责解释和操作建议，不作为消息是否送达的事实源。

内容包括：

- 各渠道 Provider 错误码。
- Austin 状态与配置项说明。
- Kafka/RabbitMQ/RocketMQ 常见故障 Runbook。
- 去重、夜间屏蔽、白名单和限流规则。
- 生产故障处理 SOP。
- 历史故障复盘。

每条知识记录包含版本、适用环境、渠道、更新时间和审核人。检索结果必须在回答中标注来源版本。

## 11. API 设计

### 11.1 对话

```http
POST /agent/v1/chat
Content-Type: application/json
```

```json
{
  "conversationId": "optional",
  "message": "帮我查一下 msg-123 为什么没发送",
  "context": {
    "environment": "prod"
  }
}
```

同步返回适合简单查询；复杂诊断建议使用 SSE：

```http
POST /agent/v1/chat/stream
Accept: text/event-stream
```

事件类型：

- `thinking_status`：只返回当前步骤名称，不暴露模型思维链。
- `tool_started`
- `tool_completed`
- `confirmation_required`
- `answer_delta`
- `completed`
- `error`

### 11.2 写操作确认

```http
POST /agent/v1/actions/{actionId}/confirm
```

确认请求必须校验当前用户、会话、动作摘要、过期时间和幂等键。

### 11.3 诊断直连接口

为了让非 LLM 系统复用诊断能力：

```http
GET /diagnostic/v1/messages/{messageId}
POST /diagnostic/v1/messages/search
POST /diagnostic/v1/messages/{messageId}/diagnose
GET /diagnostic/v1/channels/{accountId}/health
```

## 12. 数据表

建议新增：

### `agent_conversation`

- `id`
- `tenant_id`
- `operator_id`
- `title`
- `environment`
- `created_at`
- `updated_at`

### `agent_message`

- `id`
- `conversation_id`
- `role`
- `content_encrypted`
- `token_usage`
- `created_at`

### `agent_tool_call`

- `id`
- `conversation_id`
- `tool_name`
- `arguments_masked`
- `result_summary`
- `status`
- `duration_ms`
- `trace_id`
- `created_at`

### `agent_action_audit`

- `id`
- `action_type`
- `operator_id`
- `tenant_id`
- `target_id`
- `before_snapshot`
- `request_snapshot`
- `confirmation_status`
- `idempotency_key`
- `result`
- `created_at`

敏感对话内容应加密存储并设置短保留周期。

## 13. 权限与安全

1. Agent 必须复用系统身份，不允许匿名访问生产环境。
2. 每个 Tool 单独定义权限，如 `message:trace`、`message:send`、`message:retry`。
3. 查询必须带 `tenantId`，服务端强制数据隔离。
4. 手机、邮箱、OpenID 等默认脱敏；只有特殊权限可查看。
5. 渠道 Secret、Token、密码永不进入模型上下文。
6. 防 Prompt Injection：工具参数由 Schema 验证；知识文档不能改变系统策略。
7. 防数据外泄：模型调用前执行字段白名单和脱敏。
8. 防重复发送：写操作必须使用幂等键。
9. 防越权工具链：模型无权动态创建工具、SQL 或 URL。
10. 所有写操作记录用户、会话、模型、Tool、参数摘要和结果。

## 14. 降级与容错

- LLM 不可用：保留结构化诊断 API 和消息追踪页面。
- 单个 Tool 超时：报告部分结果，并明确哪些证据未取得。
- Redis 事件过期：自动回退历史存储。
- MQ 查询不可用：不能下结论为“MQ 正常”，应标记 `UNKNOWN`。
- Provider API 不可用：返回“渠道状态未知”，不伪造最终送达结论。
- 模型输出必须通过 Response Schema 校验，不合格时由模板渲染兜底。

## 15. 前端方案

在 `austin-admin` 增加：

- Agent 对话入口。
- 消息卡片：模板、渠道、脱敏接收人、当前阶段。
- 链路时间线：API、MQ、消费、规则、渠道、回执。
- 证据面板：错误码、MQ Lag、实例、时间戳。
- 建议操作按钮：查看模板、检查渠道、重新发送、撤回。
- 写操作确认弹窗。

不要只显示模型生成的自然语言；关键状态必须由结构化字段渲染。

## 16. 分阶段实施

### 阶段一：只读诊断 MVP

预计 2～3 周：

- 新增 `austin-agent` 和 `austin-diagnostic-api`。
- 实现 `trace_message`、`search_messages`、`get_template`。
- 建立确定性诊断规则。
- 提供 Agent 对话页。
- 只支持 `messageId` 单消息诊断。
- 不开放任何写操作。

验收标准：

- 对当前已有 AnchorState 能给出确定性解释。
- 每个结论有证据。
- 无证据时明确返回未知。
- 100% 工具调用可审计。

### 阶段二：链路观测增强

预计 3～5 周：

- 上线 `TraceEvent`。
- 补齐 MQ Producer、Consumer、重试和死信埋点。
- 补齐渠道错误码、Provider Message ID 和回执。
- 实现 `inspect_mq`、`inspect_channel`。
- 支持历史消息与模板失败聚类。

### 阶段三：受控操作

预计 2～3 周：

- `send_message`、`retry_message`、`recall_message`。
- RBAC、二次确认、幂等、审批和审计。
- Dry Run 与测试渠道。

### 阶段四：智能运营

- 失败趋势归因。
- 批量故障摘要。
- Runbook 推荐。
- 告警触发 Agent 自动收集证据，但不自动执行高风险修复。

## 17. 测试策略

- Tool Contract Test：验证工具 JSON Schema 和权限。
- Diagnosis Rule Test：每种阶段组合对应固定诊断结果。
- Trace Replay Test：重放真实脱敏事件。
- Prompt Injection Test：恶意消息不能绕过 Tool 和权限。
- Data Leakage Test：模型上下文中不出现 Secret 或明文敏感信息。
- Idempotency Test：重复确认不会重复发送。
- Chaos Test：模拟 Redis、MQ、Provider 和 LLM 不可用。
- Evaluation Set：建立“用户问题—工具调用—证据—标准结论”评测集。

核心指标：

- 已确认根因准确率。
- 无证据时的拒答正确率。
- 平均诊断耗时。
- Tool 成功率和 P95 延迟。
- 人工接管率。
- 写操作误触发数，目标必须为 0。

## 18. 示例诊断结果

用户：

> 帮我查一下 msg-123 为什么没发送出去，现在到哪里了？

Agent：

> 消息已经成功写入 Kafka，并在 10:21:03 被消费者实例 `handler-2` 获取；随后命中“5 分钟内相同内容去重”规则，因此没有调用短信供应商。
>
> 当前阶段：`DEDUPLICATED`
>
> 确认依据：
> 1. `MQ_PUBLISHED`：Topic `austinBusiness`，Partition 2，Offset 18231。
> 2. `MQ_CONSUMED`：Consumer Group `austin-handler`。
> 3. `DEDUPLICATED`：规则 `CONTENT_DEDUPLICATION`，窗口 5 分钟。
> 4. 未发现 `CHANNEL_REQUEST` 事件。
>
> 建议：检查 10:16:03～10:21:03 是否已向该接收人发送相同内容。若确需重发，可以创建一条新的发送任务；执行前需要你确认。

该回答中的状态、时间和规则均来自 Tool 和诊断引擎，LLM 只负责组织语言。
