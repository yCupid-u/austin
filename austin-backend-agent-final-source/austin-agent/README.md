# Austin Agent

消息推送中台的智能诊断模块。当前版本优先复用 Austin 已有的消息链路数据，支持用户通过自然语言或 `messageId` 查询消息为什么未发送、当前到达哪个处理阶段，并给出下一步排查建议。

## 接口

### 健康检查

```http
GET /agent/health
```

### 消息诊断

```http
POST /agent/chat
Content-Type: application/json
X-Request-Id: optional-request-id
X-Tenant-Id: tenant-a
X-Operator-Id: user-1001
X-Agent-Api-Key: injected-by-api-gateway

{
  "messageId": "123456789",
  "question": "为什么这条消息没有发送成功，现在到哪里了？"
}
```

`messageId` 可以不单独填写，只要问题文本中包含消息 ID，Agent 会自动提取。

## 工作方式

1. 调用现有 `TraceService` 查询 Redis 中的消息链路。
2. 将 Austin 的 `AnchorState` 转换为用户可读的时间线。
3. 根据最后一个状态生成确定性结论和排查建议。
4. 可选调用 OpenAI-compatible Chat Completions 接口，润色结论；模型不可用时自动回退到确定性诊断，不影响基础能力。

## 配置

通过环境变量配置：

```properties
AUSTIN_AGENT_ENABLED=true
AUSTIN_AGENT_API_KEY_ENABLED=true
AUSTIN_AGENT_API_KEY=
AUSTIN_AGENT_OPERATOR_REQUIRED=true
AUSTIN_AGENT_RATE_LIMIT_ENABLED=true
AUSTIN_AGENT_RATE_LIMIT_PER_MINUTE=30
AUSTIN_AGENT_LLM_ENABLED=false
AUSTIN_AGENT_LLM_BASE_URL=https://api.openai.com/v1
AUSTIN_AGENT_LLM_API_KEY=
AUSTIN_AGENT_LLM_MODEL=gpt-4o-mini
AUSTIN_AGENT_LLM_CONNECT_TIMEOUT_MS=3000
AUSTIN_AGENT_LLM_READ_TIMEOUT_MS=10000
```

生产环境不要把 API Key 提交到代码仓库，建议通过 Kubernetes Secret、Vault 或云厂商密钥服务注入。

浏览器端不应直接保存 `X-Agent-Api-Key`。推荐由 API Gateway 完成 SSO/OIDC
认证、RBAC 鉴权并向后端注入调用身份和内部凭证。

## 企业治理能力

- 请求参数长度和 messageId 格式校验
- 可关闭模块及独立 API Key 防护
- 操作者、租户和请求 ID 透传
- 按操作者和客户端地址的本机分钟级限流
- 统一参数错误、鉴权错误、限流和服务异常响应
- messageId 哈希化审计日志，不记录问题全文和渠道密钥
- 大模型连接、读取和总调用超时，失败自动降级
- 确定性诊断事实与大模型语言组织解耦

当前限流器是单实例保护机制。多实例生产部署应在 API Gateway 或 Redis
中实施全局限流，本模块的本机限流作为第二道防线。

## 当前边界

- 诊断数据受现有 Redis 链路保存时间限制，默认只能查询最近约 72 小时。
- `SEND_SUCCESS` 表示 Austin 已完成渠道发送调用，不等同于终端用户一定已收到消息。
- 当前链路状态粒度有限。若需准确回答“卡在哪个 MQ Topic、哪个消费者实例、第三方返回了什么”，应按技术方案继续建设统一 `TraceEvent`、OpenTelemetry 和 ClickHouse 长期链路存储。
