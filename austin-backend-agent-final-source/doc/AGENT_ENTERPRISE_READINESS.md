# Agent 企业级落地说明

> 当前接口、配置、启动和排障说明参见
> [Agent 使用与开发文档](./AGENT.md)。

## 已落实

| 领域 | 实现 |
|---|---|
| 接口契约 | Bean Validation、长度限制、messageId 格式约束、统一响应 |
| 身份边界 | `X-Tenant-Id`、`X-Operator-Id`、可选内部 API Key |
| 流量治理 | 按调用方的本机分钟级限流，超限返回 HTTP 429 |
| 可观测性 | requestId、处理耗时、诊断阶段、模型降级状态 |
| 审计 | 结构化审计日志；messageId 仅保留 SHA-256 摘要 |
| 安全 | 密钥仅从环境变量注入；浏览器不承载内部 API Key |
| 稳定性 | LLM 连接/读取/总调用超时；失败自动回退规则诊断 |
| 数据可信 | LLM 只能基于确定性链路事实生成回答 |
| 发布控制 | `AUSTIN_AGENT_ENABLED` 可整体关闭 Agent |

## 推荐生产拓扑

```mermaid
flowchart LR
    User["企业用户"] --> SSO["SSO / OIDC"]
    SSO --> GW["API Gateway<br/>认证 / RBAC / WAF / 全局限流"]
    GW --> Agent["Austin Agent<br/>本机限流 / 审计 / 降级"]
    Agent --> Trace["TraceService"]
    Trace --> Redis[("Redis 在线链路")]
    Trace --> CH[("ClickHouse 长期 TraceEvent")]
    Agent --> LLMGW["企业 LLM Gateway<br/>脱敏 / 配额 / 审计"]
    LLMGW --> Model["私有或托管模型"]
    Agent --> Logs["日志平台 / SIEM"]
    Agent --> Metrics["Prometheus / Grafana"]
```

## 上线前必须完成

1. 网关接入企业 SSO/OIDC，并对 Agent 查询权限配置 RBAC。
2. 网关覆盖外部传入的身份请求头，禁止客户端伪造租户和操作者。
3. 开启 `AUSTIN_AGENT_API_KEY_ENABLED` 与
   `AUSTIN_AGENT_OPERATOR_REQUIRED`，密钥通过 Secret 管理系统注入。
4. 在网关或 Redis 部署分布式限流，本机限流只作为兜底。
5. 将审计日志接入集中日志平台，并配置留存、检索与告警策略。
6. 若查询包含敏感接收人信息，增加字段级脱敏与数据权限校验。
7. 建设统一 `TraceEvent` 和长期存储，避免诊断受 72 小时 Redis
   生命周期与粗粒度状态限制。
8. 通过企业 LLM Gateway 调用模型，配置内容脱敏、模型白名单、
   Token 配额和提示词攻击检测。

## 架构边界

当前工程基于 Java 8 与 Spring Boot 2.5.6，本次实现遵循其兼容边界。
新一代独立 Agent 服务可逐步升级到 Java 21、Spring Boot 3、OpenTelemetry、
ClickHouse、Redis Cluster、OIDC 和企业 LLM Gateway，但不建议为了技术栈
丰富而一次性重写稳定的消息发送主链路。
