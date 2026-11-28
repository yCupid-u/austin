# Austin Agent 模块使用与开发文档

> 文档版本：1.0  
> 适用工程：Austin Java 8 / Spring Boot 2.5.6  
> 模块目录：`austin-agent`  
> 前端页面：`austin-admin/pages/agent-chat.json`

## 一、模块说明

### 01、建设背景

消息推送失败时，排查人员通常需要分别查看调用日志、MQ 消费情况、
业务过滤状态和渠道调用结果。Agent 模块将 Austin 已有的在线链路数据
转换成统一的诊断结论，使用户可以直接询问：

```text
为什么 messageId: 123456789 没有发送成功？
这条消息现在到哪里了？
消息是不是被去重或者白名单过滤了？
```

### 02、当前已经实现的能力

| 能力 | 状态 | 说明 |
|---|---|---|
| 根据 messageId 查询链路 | 已实现 | 复用现有 `TraceService` |
| 自动提取问题中的 messageId | 已实现 | 支持中英文 messageId 表达 |
| 确定性状态诊断 | 已实现 | 依据 `AnchorState` 生成结论 |
| 消息时间线展示 | 已实现 | 返回状态、时间及 businessId |
| 可选大模型增强 | 已实现 | OpenAI-compatible Chat Completions |
| 无模型降级 | 已实现 | 始终保留规则诊断能力 |
| API Key 防护 | 已实现 | 可通过环境变量开启 |
| 操作者和租户上下文 | 已实现 | 通过请求头透传 |
| 本机限流 | 已实现 | 按操作者和客户端地址限制 |
| 脱敏审计日志 | 已实现 | messageId 仅记录哈希摘要 |
| 全局分布式限流 | 规划中 | 推荐由网关或 Redis 实现 |
| ClickHouse 长期链路 | 规划中 | 当前仍受 Redis 保存周期限制 |
| 自动重试/补发 | 未开放 | 属于写操作，需审批和幂等设计 |

### 03、设计原则

1. 诊断事实由代码和链路数据决定，大模型不能编造事实。
2. 模型不可用时不影响基础诊断。
3. 默认只读，不允许 Agent 直接补发或修改模板。
4. 每个诊断结论都返回证据、建议和时间线。
5. 生产环境由 API Gateway 负责 SSO、RBAC、WAF 和全局限流。

## 二、模块架构

### 01、调用架构

```mermaid
flowchart LR
    User["平台用户"] --> Admin["Austin Admin<br/>Agent 诊断页面"]
    Admin --> Gateway["API Gateway<br/>认证 / RBAC / 全局限流"]
    Gateway --> Controller["AgentController"]
    Controller --> Guard["AgentRequestGuard<br/>凭证 / 本机限流"]
    Controller --> Chat["AgentChatService"]
    Chat --> Diagnosis["MessageDiagnosisService"]
    Diagnosis --> Trace["TraceService"]
    Trace --> Redis[("Redis 在线链路")]
    Chat --> LLM["AgentLlmClient<br/>可选模型增强"]
    Controller --> Audit["AgentAuditService<br/>脱敏审计"]
    Chat --> Admin
```

### 02、代码结构

```text
austin-agent/
├── pom.xml
├── README.md
└── src/
    ├── main/java/com/xingxing/austin/agent/
    │   ├── config/
    │   │   └── AgentProperties.java
    │   ├── controller/
    │   │   ├── AgentController.java
    │   │   └── AgentExceptionHandler.java
    │   ├── domain/
    │   │   ├── AgentChatRequest.java
    │   │   ├── AgentChatResponse.java
    │   │   ├── AgentDiagnosis.java
    │   │   └── AgentTimelineItem.java
    │   ├── exception/
    │   │   └── AgentApiException.java
    │   └── service/
    │       ├── AgentChatService.java
    │       ├── AgentRequestGuard.java
    │       ├── AgentAuditService.java
    │       ├── MessageDiagnosisService.java
    │       └── AgentLlmClient.java
    └── test/java/com/xingxing/austin/agent/service/
        ├── AgentRequestGuardTest.java
        └── MessageDiagnosisServiceTest.java
```

### 03、核心类职责

| 类 | 职责 |
|---|---|
| `AgentController` | 接收请求、建立请求上下文、调用服务并记录审计 |
| `AgentRequestGuard` | 校验 API Key、操作者和分钟级调用频率 |
| `AgentChatService` | 提取 messageId、组织诊断回答、调用模型增强 |
| `MessageDiagnosisService` | 查询 TraceService 并执行确定性诊断 |
| `AgentLlmClient` | 调用 OpenAI-compatible 模型并执行超时降级 |
| `AgentAuditService` | 输出不包含原始 messageId 的结构化审计日志 |
| `AgentExceptionHandler` | 统一处理参数、鉴权、限流和系统异常 |

## 三、诊断流程

### 01、时序

```mermaid
sequenceDiagram
    participant U as 用户
    participant C as AgentController
    participant G as AgentRequestGuard
    participant A as AgentChatService
    participant D as MessageDiagnosisService
    participant T as TraceService
    participant L as LLM

    U->>C: 问题 + messageId
    C->>G: 校验身份与限流
    G-->>C: 通过
    C->>A: chat(request)
    A->>D: diagnose(messageId)
    D->>T: traceByMessageId(messageId)
    T-->>D: 在线链路事件
    D-->>A: 确定性诊断
    opt 开启模型增强
        A->>L: 问题 + 确定性事实
        L-->>A: 语言增强结果
    end
    A-->>C: 回答 + 诊断 + 时间线
    C-->>U: 统一响应
```

### 02、messageId 获取规则

优先级如下：

1. 使用请求体中的 `messageId`。
2. 请求体未提供时，从 `question` 中提取。
3. 两处均不存在时，返回提示，不查询链路。

合法 messageId 长度为 8～128，只允许字母、数字、下划线和短横线。

### 03、状态诊断映射

| 状态值 | Agent 阶段 | 诊断含义 |
|---:|---|---|
| 10 | `RECEIVED` | 消息已被消费端接收，暂未发现后续事件 |
| 20 | `DISCARDED` | 消息被业务规则主动丢弃 |
| 22 | `NIGHT_SHIELD` | 命中夜间屏蔽，本次不继续发送 |
| 24 | `NIGHT_SHIELD_DELAYED` | 命中夜间屏蔽，等待次日发送 |
| 30 | `CONTENT_DEDUPLICATED` | 命中内容去重 |
| 40 | `FREQUENCY_DEDUPLICATED` | 命中频次去重 |
| 50 | `WHITE_LIST_FILTERED` | 未通过非生产环境白名单 |
| 60 | `CHANNEL_ACCEPTED` | Austin 调用渠道接口成功 |
| 64 | `CLICKED` | 已产生用户点击事件 |
| 70 | `CHANNEL_FAILED` | Austin 调用渠道接口失败 |

注意：

- 状态 60 表示渠道接口调用成功，不保证终端用户最终收到。
- 没有链路不代表一定没有发送，可能是 messageId 错误或链路已过期。
- 当前在线链路通常只保存最近约 72 小时。

## 四、接口文档

### 01、健康检查

```http
GET /agent/health
```

响应示例：

```json
{
  "status": "0",
  "msg": "操作成功",
  "data": {
    "module": "austin-agent",
    "status": "UP",
    "capability": "message-diagnosis"
  }
}
```

### 02、消息诊断

```http
POST /agent/chat
Content-Type: application/json
X-Request-Id: 4bf92f3577b34da6a3ce929d0e0e4736
X-Tenant-Id: tenant-a
X-Operator-Id: user-1001
X-Agent-Api-Key: gateway-injected-secret
```

请求体：

```json
{
  "messageId": "123456789",
  "question": "为什么这条消息没有发送成功，现在到哪里了？"
}
```

字段说明：

| 字段 | 必填 | 约束 | 说明 |
|---|---|---|---|
| `question` | 是 | 1～1000 字符 | 用户自然语言问题 |
| `messageId` | 否 | 8～128 字符 | 未填写时尝试从问题中提取 |

请求头说明：

| 请求头 | 必填 | 说明 |
|---|---|---|
| `X-Request-Id` | 否 | 未填写时由后端生成 |
| `X-Tenant-Id` | 生产建议必填 | 租户标识 |
| `X-Operator-Id` | 可配置为必填 | 操作者标识 |
| `X-Agent-Api-Key` | 开启防护后必填 | 应由网关注入，不得写入浏览器 |

成功响应：

```json
{
  "status": "0",
  "msg": "操作成功",
  "data": {
    "requestId": "4bf92f3577b34da6a3ce929d0e0e4736",
    "processedAt": "2026-07-27T08:00:00Z",
    "durationMs": 35,
    "answer": "消息当前阶段：CHANNEL_FAILED……",
    "modelEnhanced": false,
    "diagnosis": {
      "messageId": "123456789",
      "currentStage": "CHANNEL_FAILED",
      "conclusion": "Austin 调用发送渠道失败，需要结合渠道日志继续排查。",
      "confidence": "CONFIRMED",
      "evidence": [
        "2026-07-27 15:59:00 - RECEIVED - 消息已被消费端接收",
        "2026-07-27 15:59:01 - CHANNEL_FAILED - 平台调用渠道接口失败"
      ],
      "suggestions": [
        "查询渠道 Handler 日志和供应商错误码",
        "检查渠道账号、余额、签名、模板和 Token"
      ],
      "timeline": []
    }
  }
}
```

### 03、错误响应

| HTTP 状态 | 场景 |
|---:|---|
| 400 | 参数为空、问题过长或 messageId 格式错误 |
| 401 | 缺少操作者或 API Key 不正确 |
| 429 | 超过分钟级调用上限 |
| 500 | 未预期的服务异常 |
| 503 | 开启 API Key 但服务端未配置密钥 |

错误示例：

```json
{
  "status": "-1",
  "msg": "请求过于频繁，请稍后重试",
  "data": null
}
```

### 04、curl 示例

开发环境：

```bash
curl -X POST "http://localhost:8080/agent/chat" \
  -H "Content-Type: application/json" \
  -H "X-Operator-Id: local-user" \
  -d '{"messageId":"123456789","question":"为什么没有发送成功？"}'
```

生产环境：

```bash
curl -X POST "https://gateway.example.com/austin/agent/chat" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer <SSO_TOKEN>" \
  -H "X-Request-Id: 4bf92f3577b34da6a3ce929d0e0e4736" \
  -d '{"messageId":"123456789","question":"消息现在到哪里了？"}'
```

生产请求中的内部 API Key 应由网关转发时注入。

## 五、配置说明

### 01、完整配置

配置位于：

```text
austin-web/src/main/resources/application.properties
```

| 环境变量 | 默认值 | 说明 |
|---|---|---|
| `AUSTIN_AGENT_ENABLED` | `true` | Agent 模块总开关 |
| `AUSTIN_AGENT_API_KEY_ENABLED` | `false` | 是否启用内部 API Key |
| `AUSTIN_AGENT_API_KEY` | 空 | 内部调用凭证 |
| `AUSTIN_AGENT_OPERATOR_REQUIRED` | `false` | 是否强制操作者请求头 |
| `AUSTIN_AGENT_RATE_LIMIT_ENABLED` | `true` | 是否启用本机限流 |
| `AUSTIN_AGENT_RATE_LIMIT_PER_MINUTE` | `30` | 单调用方每分钟上限 |
| `AUSTIN_AGENT_LLM_ENABLED` | `false` | 是否启用模型增强 |
| `AUSTIN_AGENT_LLM_BASE_URL` | OpenAI URL | Chat Completions 地址 |
| `AUSTIN_AGENT_LLM_API_KEY` | 空 | 模型访问密钥 |
| `AUSTIN_AGENT_LLM_MODEL` | `gpt-4o-mini` | 模型名称 |
| `AUSTIN_AGENT_LLM_CONNECT_TIMEOUT` | `5` | 连接超时，单位秒 |
| `AUSTIN_AGENT_LLM_READ_TIMEOUT` | `20` | 读取超时，单位秒 |

### 02、开发环境建议

```properties
AUSTIN_AGENT_ENABLED=true
AUSTIN_AGENT_API_KEY_ENABLED=false
AUSTIN_AGENT_OPERATOR_REQUIRED=false
AUSTIN_AGENT_RATE_LIMIT_ENABLED=true
AUSTIN_AGENT_RATE_LIMIT_PER_MINUTE=30
AUSTIN_AGENT_LLM_ENABLED=false
```

### 03、生产环境建议

```properties
AUSTIN_AGENT_ENABLED=true
AUSTIN_AGENT_API_KEY_ENABLED=true
AUSTIN_AGENT_API_KEY=${SECRET_MANAGER_VALUE}
AUSTIN_AGENT_OPERATOR_REQUIRED=true
AUSTIN_AGENT_RATE_LIMIT_ENABLED=true
AUSTIN_AGENT_RATE_LIMIT_PER_MINUTE=30
AUSTIN_AGENT_LLM_ENABLED=false
```

不得将真实 API Key 提交到 Git。建议使用 Kubernetes Secret、Vault
或云厂商密钥管理服务注入。

### 04、启用大模型

```properties
AUSTIN_AGENT_LLM_ENABLED=true
AUSTIN_AGENT_LLM_BASE_URL=https://llm-gateway.example.com/v1/chat/completions
AUSTIN_AGENT_LLM_API_KEY=${LLM_SECRET}
AUSTIN_AGENT_LLM_MODEL=approved-model
```

模型输入只包含用户问题和确定性诊断文本。生产环境仍建议经过企业
LLM Gateway 完成脱敏、模型白名单、配额和审计。

## 六、编译与启动

### 01、环境要求

与 Austin 主工程保持一致：

```text
JDK：8
Maven：3.6+
Redis：复用 Austin 在线链路 Redis
```

### 02、执行测试

在后端根目录执行：

```bash
mvn -pl austin-agent -am test
```

当前自动化测试覆盖：

- 渠道失败状态诊断
- 空链路诊断
- API Key 错误拦截
- 单调用方分钟级限流

### 03、启动服务

Agent 已作为依赖接入 `austin-web`，按原方式启动 Web 模块即可：

```bash
mvn -pl austin-web -am spring-boot:run
```

启动后验证：

```bash
curl "http://localhost:8080/agent/health"
```

### 04、关闭 Agent

```properties
AUSTIN_AGENT_ENABLED=false
```

关闭后 `AgentController` 不会注册，Agent 接口不可访问。

## 七、前端说明

### 01、页面入口

```text
智能 Agent
└── 消息智能诊断
```

路由：

```text
/agent/chat
```

页面文件：

```text
austin-admin/pages/agent-chat.json
```

菜单文件：

```text
austin-admin/pages/site.json
```

### 02、页面能力

- 输入 messageId 和问题。
- 展示 Agent 结论。
- 展示当前阶段、置信度、请求 ID 和处理耗时。
- 展示消息链路时间线。
- 透传当前 `openId` 作为操作者标识。

浏览器端不配置 `X-Agent-Api-Key`，该请求头必须由企业网关注入。

## 八、安全与权限

### 01、推荐权限模型

| 权限 | 能力 |
|---|---|
| `agent:diagnosis:read` | 查询消息诊断 |
| `agent:audit:read` | 查询 Agent 审计记录 |
| `agent:config:manage` | 管理 Agent 配置 |
| `agent:action:execute` | 未来执行受控写操作 |

当前代码实现只读诊断。正式环境应由 SSO/OIDC 和 API Gateway 校验
`agent:diagnosis:read` 权限。

### 02、身份请求头要求

企业网关必须覆盖而不是信任客户端直接传入的：

```text
X-Tenant-Id
X-Operator-Id
X-Agent-Api-Key
```

否则客户端可能伪造租户或操作者身份。

### 03、审计规则

审计日志格式：

```text
agent_audit requestId=... tenantId=... operatorId=...
messageIdHash=... stage=... modelEnhanced=false durationMs=...
```

默认不记录：

- 原始 messageId
- 用户完整问题
- 消息正文
- 接收人
- 渠道 Token、账号和 API Key

## 九、限流与高可用

### 01、本机限流

`AgentRequestGuard` 提供单 JVM 分钟级保护，适合开发环境及生产兜底。

### 02、集群限流

多实例部署时，每个实例的本机计数相互独立。因此生产环境需要在以下
任一位置增加全局限流：

- API Gateway
- Redis + Lua
- Sentinel
- 云厂商 API 网关

### 03、模型降级

以下情况自动回退到确定性诊断：

- 未启用模型
- API Key 为空
- 连接超时
- 读取超时
- 模型返回非 2xx
- 响应中没有合法 `choices`

模型异常不会阻断消息链路查询。

## 十、日志与监控

### 01、建议指标

当前返回中已经包含 `durationMs`。生产环境建议增加以下 Micrometer 指标：

```text
austin_agent_request_total
austin_agent_request_duration
austin_agent_diagnosis_total{stage}
austin_agent_llm_call_total{result}
austin_agent_rate_limit_total
```

### 02、建议告警

| 告警 | 建议条件 |
|---|---|
| Agent 错误率高 | 5 分钟内 5xx 比例超过 5% |
| 诊断延迟高 | P95 超过 2 秒 |
| 模型持续降级 | 连续 10 分钟模型失败率超过 30% |
| 查询不到链路 | `NOT_FOUND` 比例突增 |
| 限流频繁 | 429 数量持续上升 |

## 十一、常见问题

### 01、接口返回 404

检查：

```properties
AUSTIN_AGENT_ENABLED=true
```

并确认 `austin-web` 已依赖 `austin-agent`。

### 02、返回“没有查到在线链路”

依次检查：

1. messageId 是否正确。
2. 消息是否在最近约 72 小时内发送。
3. 调用方是否真正收到 Austin 返回的 messageId。
4. Redis 连接和链路数据是否正常。
5. 原始发送链路是否产生埋点。

### 03、返回 401

检查：

1. 是否开启 `AUSTIN_AGENT_API_KEY_ENABLED`。
2. 网关是否注入 `X-Agent-Api-Key`。
3. 是否开启 `AUSTIN_AGENT_OPERATOR_REQUIRED`。
4. 网关是否注入 `X-Operator-Id`。

### 04、返回 429

当前调用方超过：

```properties
AUSTIN_AGENT_RATE_LIMIT_PER_MINUTE
```

开发环境可临时调高。生产环境应检查是否存在前端重复提交或自动化滥用。

### 05、模型没有生效

检查：

1. `AUSTIN_AGENT_LLM_ENABLED=true`。
2. 模型 API Key 是否正确注入。
3. Base URL 是否为完整 `/chat/completions` 地址。
4. 模型名称是否受企业网关允许。
5. 后端日志中是否出现模型降级警告。

即使模型未生效，`modelEnhanced=false` 时仍会返回规则诊断。

### 06、状态 60 但用户没有收到

状态 60 只表示 Austin 调用渠道接口成功。需要继续查询短信、邮件、
微信等渠道的异步回执和最终送达状态。

## 十二、测试与验收

### 01、功能验收

- [ ] 能通过 messageId 查询消息。
- [ ] 能从问题中提取 messageId。
- [ ] 状态 20/22/24/30/40/50/60/64/70 结论正确。
- [ ] 无链路时提示 messageId 和保存时间问题。
- [ ] 模型关闭时正常返回确定性诊断。
- [ ] 模型异常时自动降级。
- [ ] 前端展示结论、阶段、证据、建议和时间线。

### 02、安全验收

- [ ] 开启 API Key 后，无凭证请求返回 401。
- [ ] 开启操作者必填后，无操作者请求返回 401。
- [ ] 超过限流阈值返回 429。
- [ ] 日志不包含原始 messageId、接收人和问题全文。
- [ ] 浏览器中不存在内部 API Key。
- [ ] 网关覆盖身份请求头。

### 03、稳定性验收

- [ ] 模型超时不阻断规则诊断。
- [ ] Redis 无数据时返回可理解结论。
- [ ] Agent 可通过总开关快速下线。
- [ ] 集群环境具有网关或 Redis 全局限流。
- [ ] 审计日志已接入集中日志平台。

## 十三、当前边界与后续规划

### 01、当前边界

- 只支持单 messageId 在线诊断。
- 诊断数据依赖现有 Redis 链路。
- 不能精确展示 MQ Topic、Partition、Offset 和消费者实例。
- 不能获取所有渠道的最终送达回执。
- 不执行补发、重试、修改模板等写操作。

### 02、后续演进

1. 建设统一 `TraceEvent`。
2. 使用 ClickHouse 保存长期链路。
3. 接入 OpenTelemetry Trace ID。
4. 增加模板、MQ、渠道回执诊断工具。
5. 建设 Agent Studio 和版本发布机制。
6. 对补发、重试等写操作增加审批、幂等、Dry Run 和审计。

详细演进方案参见：

- [Agent 模块技术方案](./AGENT_MODULE_TECHNICAL_DESIGN.md)
- [Agent 智能诊断平台设计](./AGENT_PLATFORM_DESIGN.md)
- [Agent 企业级落地说明](./AGENT_ENTERPRISE_READINESS.md)

## 十四、文档维护规范

发生以下变更时必须同步更新本文档：

- 新增或修改 Agent API。
- 新增环境变量。
- 调整状态映射或诊断规则。
- 修改鉴权、限流或审计策略。
- 新增前端入口。
- 开放任何写操作。

接口代码、配置文件、测试用例和文档应在同一个变更中提交，避免文档
与实际行为不一致。
