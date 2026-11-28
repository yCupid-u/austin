# Austin 消息推送中台

Austin 是一个支持多渠道消息发送、模板管理、任务调度、链路追踪和
智能诊断的消息推送中台。

## 文档导航

- [环境安装与中间件部署](./doc/INSTALL.md)
- [项目总体架构](./ARCHITECTURE.md)
- [Agent 文档导航](./doc/AGENT_DOC_INDEX.md)
- [Agent 使用与开发文档](./doc/AGENT.md)
- [Agent 模块技术方案](./doc/AGENT_MODULE_TECHNICAL_DESIGN.md)
- [Agent 平台设计方案](./doc/AGENT_PLATFORM_DESIGN.md)
- [Agent 企业级落地说明](./doc/AGENT_ENTERPRISE_READINESS.md)

## Agent 快速验证

启动 `austin-web` 后执行：

```bash
curl "http://localhost:8080/agent/health"
```

消息诊断：

```bash
curl -X POST "http://localhost:8080/agent/chat" \
  -H "Content-Type: application/json" \
  -H "X-Operator-Id: local-user" \
  -d '{"messageId":"123456789","question":"为什么这条消息没有发送成功？"}'
```

完整配置、安全要求和排障方式请阅读
[Agent 使用与开发文档](./doc/AGENT.md)。
