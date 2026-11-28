# Austin 系统架构

## 全链路架构图

```mermaid
flowchart TB
    subgraph Client["使用端"]
        Admin["austin-admin<br/>AMIS 管理后台"]
        SDK["业务系统 / SDK"]
        Ops["运维与开发人员"]
    end

    subgraph Web["接入与管理层 · austin-web"]
        TemplateAPI["模板管理<br/>MessageTemplateController"]
        AccountAPI["渠道账号管理<br/>ChannelAccountController"]
        SendAPI["发送入口<br/>SendController"]
        TraceAPI["数据追踪<br/>DataController"]
        MaterialAPI["素材与平台接口<br/>公众号 / 小程序 / 支付宝"]
        HealthAPI["健康检查 / Swagger / Actuator"]
    end

    subgraph Service["业务编排层"]
        API["austin-service-api<br/>发送 / 撤回 / 追踪契约"]
        SendPipeline["发送流水线<br/>前置校验 → 组装任务 → 后置校验 → 投递 MQ"]
        RecallPipeline["撤回流水线<br/>参数校验 → 组装撤回任务 → 投递 MQ"]
    end

    subgraph MQ["消息解耦层 · austin-support"]
        MQFacade["SendMqService / MessageQueuePipeline"]
        Kafka["Kafka<br/>austinBusiness / austinRecall / austinTraceLog"]
        Rabbit["RabbitMQ"]
        Rocket["RocketMQ"]
        EventBus["Guava EventBus / Spring Event"]
    end

    subgraph Handler["消费与执行层 · austin-handler"]
        Receiver["Receiver / ConsumeService"]
        TaskPool["按渠道隔离的消费线程池"]
        HandlePipeline["处理流水线<br/>丢弃检查 → 夜间屏蔽 → 去重 → 渠道发送"]
        Dedup["去重<br/>内容去重 / 频次去重 / 滑动窗口"]
        Flow["流量控制"]
        Receipt["回执拉取与状态更新"]
    end

    subgraph Channels["外部发送渠道"]
        SMS["短信<br/>腾讯云 / 云片 / 联通"]
        Email["邮件"]
        Push["App Push / 个推"]
        WeChat["微信公众号 / 微信小程序"]
        WeCom["企业微信 / 企业微信机器人"]
        Ding["钉钉机器人 / 工作通知"]
        Feishu["飞书机器人"]
        Alipay["支付宝小程序"]
    end

    subgraph Cron["定时与批处理 · austin-cron"]
        XXL["XXL-JOB"]
        Crowd["人群文件分片 / 批量发送"]
        Delay["夜间屏蔽延迟任务"]
        Token["渠道 AccessToken 刷新"]
    end

    subgraph Data["数据与基础设施"]
        MySQL[("MySQL<br/>模板 / 渠道账号 / 短信记录")]
        Redis[("Redis<br/>去重 / 限流 / Token / 延迟队列")]
        Config["本地配置 / Apollo / Nacos"]
        File["CSV 人群文件"]
    end

    subgraph Analytics["实时计算与数据仓库"]
        Stream["austin-stream<br/>Flink 消费追踪日志"]
        DataHouse["austin-data-house<br/>Flink Table / Hive"]
        Hive[("Hive")]
    end

    subgraph Observe["可观测性"]
        Prometheus["Prometheus"]
        Graylog["Graylog"]
        Metabase["Metabase"]
    end

    Admin --> TemplateAPI
    Admin --> AccountAPI
    Admin --> TraceAPI
    Admin --> MaterialAPI
    SDK --> SendAPI
    Ops --> HealthAPI

    TemplateAPI --> MySQL
    AccountAPI --> MySQL
    TraceAPI --> API
    SendAPI --> API
    API --> SendPipeline
    API --> RecallPipeline
    SendPipeline --> MQFacade
    RecallPipeline --> MQFacade

    MQFacade --> Kafka
    MQFacade --> Rabbit
    MQFacade --> Rocket
    MQFacade --> EventBus
    Kafka --> Receiver
    Rabbit --> Receiver
    Rocket --> Receiver
    EventBus --> Receiver

    Receiver --> TaskPool --> HandlePipeline
    HandlePipeline --> Dedup
    Dedup <--> Redis
    HandlePipeline --> Flow
    Flow --> Redis
    HandlePipeline --> SMS
    HandlePipeline --> Email
    HandlePipeline --> Push
    HandlePipeline --> WeChat
    HandlePipeline --> WeCom
    HandlePipeline --> Ding
    HandlePipeline --> Feishu
    HandlePipeline --> Alipay
    Channels --> Receipt
    Receipt --> MySQL

    XXL --> Crowd
    XXL --> Delay
    XXL --> Token
    File --> Crowd --> SendPipeline
    Delay <--> Redis
    Delay --> HandlePipeline
    Token <--> Redis
    Token --> Channels

    Config --> Web
    Config --> Service
    Config --> Handler
    Config --> Cron

    Kafka --> Stream
    Stream --> Redis
    Kafka --> DataHouse
    DataHouse --> Hive

    HealthAPI --> Prometheus
    Handler --> Graylog
    Hive --> Metabase
```

## 核心发送时序

```mermaid
sequenceDiagram
    participant C as 调用方
    participant W as austin-web
    participant S as service-api-impl
    participant Q as MQ
    participant R as Receiver
    participant H as Handler Pipeline
    participant D as 外部渠道
    participant DB as MySQL / Redis

    C->>W: 发送请求（模板 ID、接收者、变量）
    W->>S: SendRequest / BatchSendRequest
    S->>DB: 查询模板与渠道账号
    S->>S: 前置校验、参数替换、任务组装
    S->>Q: 投递 TaskInfo
    Q-->>W: 接受成功
    W-->>C: 返回业务 ID
    Q->>R: 异步消费
    R->>H: 分配到渠道线程池
    H->>DB: 丢弃检查、屏蔽、去重、限流
    H->>D: 调用渠道 SDK / HTTP API
    D-->>H: 发送结果 / 回执
    H->>DB: 写入状态与追踪数据
```

## 模块职责

| 模块 | 主要职责 |
| --- | --- |
| `austin-admin` | AMIS 页面、模板和账号维护、发送追踪 |
| `austin-web` | HTTP API、后台管理接口、健康与监控入口 |
| `austin-service-api` | 发送、撤回、追踪服务契约 |
| `austin-service-api-impl` | 发送和撤回流水线、任务组装、MQ 投递 |
| `austin-handler` | MQ 消费、去重、屏蔽、限流、渠道发送、回执 |
| `austin-support` | 数据访问、Redis、MQ、配置与公共基础设施 |
| `austin-cron` | XXL-JOB、批量人群、延迟任务、Token 刷新 |
| `austin-stream` | Kafka 追踪日志的 Flink 实时处理 |
| `austin-data-house` | Flink Table 与 Hive 离线数据链路 |
| `austin-common` | 公共 DTO、枚举、常量和流水线基础模型 |

