# local-life-service · 黑马点评 Plus（企业级重构版）

> 基于"黑马点评"场景重构的**企业级本地生活服务平台**：围绕优惠券秒杀与热点查询，补齐高并发稳定性、动态令牌限流、消息可靠投递、数据一致性闭环，并加入 AI 智能客服、订阅通知等亮点功能。

## 📌 项目简介

"本地生活与商户运营"综合实战项目，覆盖：**商户浏览与查询、优惠券发放与抢购、达人探店、AI 智能客服**等核心业务，围绕"高并发下的优惠券秒杀"与"热点查询"提供端到端的稳定性与一致性解决方案。

在经典版能力之上，重点补齐了以下企业级能力：

| 能力 | 说明 |
|---|---|
| 🚦 **全链路流控** | 令牌前置授权 + 令牌桶限流（IP/用户双维度），资格判断与流量控制前置到入口 |
| 🗄️ **多层缓存** | 本地缓存 + Redis + 空值缓存 + 布隆过滤器，缓解穿透/击穿/雪崩 |
| 🔁 **一致性闭环** | Redis 扣减 → 订单创建 → 消息投递 → 数据库落库，状态流转 + 补偿策略 |
| 📦 **MQ 可靠性** | RabbitMQ 发布确认、失败重试、死信队列（DLQ）、消费手动 ACK、回滚失败日志兜底 |
| 🗂️ **分库分表** | ShardingSphere 双库分片路由 + 雪花全局 ID，订单类数据按需拆分 |
| 🔒 **分布式锁** | Redisson 重构：读锁/写锁/公平锁/非公平锁，注解式/命令式接入 |
| 🤖 **AI 客服** | DeepSeek 大模型 + Function Calling 函数调用 + SSE 流式输出，查询真实业务数据 |
| 📈 **运营能力** | 每日 Top 买家、订阅-通知-领取玩法 |

## 🏗️ 技术栈

| 层 | 技术 |
|---|---|
| 框架 | Spring Boot 3.5、MyBatis-Plus 3.5、ShardingSphere 5.3 |
| 中间件 | MySQL 8（hmdp_0/hmdp_1 双库分片）、Redis、**RabbitMQ 4.x**、Redisson |
| AI | DeepSeek API（OpenAI 兼容接口）、Function Calling、SSE 流式 |
| 工具 | Hutool、Sa-Token、Knife4j、Jackson、Lombok |
| 前端 | Vue 3 + Vite + Element Plus（`hmdp-vue3` 模块） |

> 环境要求：**JDK 17**、Maven 3.9+、MySQL 8、Redis、**RabbitMQ 4.x**（需 Erlang 26+）。

## 📁 模块结构

```
hmdp-plus
├── hmdp-core-service        # 核心业务服务（入口，端口 8085）
├── hmdp-common              # 公共常量/工具
├── hmdp-parameter           # DTO 定义
├── hmdp-sharding            # 分库分表配置
├── hmdp-redisson-framework  # 分布式锁 / 布隆过滤器 / 延迟队列
├── hmdp-redis-tool-framework# Redis 工具 / 限流
├── hmdp-mq-framework        # RabbitMQ 可靠消息（生产者/消费者抽象）
├── hmdp-id-generator-framework # 全局 ID 生成
└── hmdp-vue3                # Vue3 前端
```

## 🚀 快速启动

### 0. 环境准备

- JDK 17（`JAVA_HOME` 指向 JDK 17）
- MySQL 8：创建双库并导入脚本
- Redis（如设密码，同步修改 `application.yml`）
- **RabbitMQ 4.x**（需 Erlang 26+，默认 guest/guest 本地连接）

### 1. 初始化数据库

```sql
-- 创建双库（分库分表）
source sql/1_create_database.sql;
-- 分别导入表结构与种子数据
mysql -uroot -p hmdp_0 < sql/hmdp_0.sql
mysql -uroot -p hmdp_1 < sql/hmdp_1.sql
```

> 分库分表规则见 `hmdp-core-service/src/main/resources/shardingsphere.yaml`，默认账号 root，**请按本机修改密码**。

### 2. 修改配置

`hmdp-core-service/src/main/resources/` 下按本机环境调整：

- `application.yml`：`spring.data.redis`（host/port/password）、`spring.rabbitmq`（host/port/username/password）、`rate-limit`（压测时本机 IP 加白名单）、`ai.api-key`（`${DEEPSEEK_API_KEY}` 环境变量注入）
- `shardingsphere.yaml`：两个数据源的 `username`/`password`

### 3. 启动 RabbitMQ

```bash
# Windows 免安装版（Erlang 27 + RabbitMQ 4.x zip 解压即用）
export ERLANG_HOME=<erlang解压路径>
rabbitmq-server.bat   # 或注册为 Windows 服务
```

应用启动时自动声明队列（秒杀订单 / 缓存失效 / DLQ）。

### 4. 构建并启动后端

```bash
# 根目录（多模块，先 install 依赖模块）
mvn install -DskipTests
# 启动核心服务（端口 8085），AI 功能需注入 DeepSeek Key
export DEEPSEEK_API_KEY=<你的key>
cd hmdp-core-service && mvn spring-boot:run
```

启动成功后访问：`http://localhost:8085/shop-type/list`，AI 健康检查：`http://localhost:8085/ai/health`

### 5. 启动前端（开发模式）

```bash
cd hmdp-vue3
npm install
npm run dev   # 默认 http://localhost:5173，代理 /api → 8085
```

生产构建：`npm run build`，产物在 `hmdp-vue3/dist`，可交给 nginx 托管（需配置 `/api` 反向代理到 8085 + SPA `try_files` 回退）。

## 🔑 登录说明

- 短信验证码模式：手机号 + 验证码（未注册手机号自动创建账户）
- 验证码由后端生成，**响应 JSON 的 `data` 字段直接返回**（演示环境未接真实短信通道）

## 🤖 AI 智能客服

基于 DeepSeek 大模型（OpenAI 兼容接口）开发的智能客服组件，前端入口：首页右上角 💬 / `/aiChat`。

| 能力 | 实现 |
|---|---|
| **Function Calling** | 3 个业务工具（`list_shop_types` 列类型 / `search_shop` 按类型·商圈·关键词搜店 / `get_shop_detail` 店铺详情），JSON Schema 工具定义，模型识别意图后自动调用后端查询**真实数据库数据**再组织回答，工具调用循环上限 3 轮防死循环 |
| **SSE 流式输出** | `SseEmitter` + 异步线程，`text/event-stream` 逐字推送，打字机效果；流式 + 工具调用并存（工具轮不输出，结果回填后最终轮流式输出） |
| **多轮上下文** | 前端维护历史，携带最近 10 条对话保持会话连贯 |
| **技术细节** | JDK HttpClient 流式读取（RestTemplate 不适用）；独立 ObjectMapper 隔离全局数字序列化配置；`/ai/**` 登录放行 |

调用链路：

```
前端 /aiChat → POST /ai/chat/stream
  → LlmClient.chatWithTools(history)   [带 tools 参数]
  → 模型返回 tool_calls → AiToolExecutor 执行工具（复用 ShopService 缓存链路）
  → 结果回填(role=tool) → 模型组织最终回答 → SseEmitter 逐字推送
```

## 📊 秒杀核心链路与压测结果

### 秒杀链路

```
用户 → 登录(Redis会话) → 浏览商户(多层缓存+布隆) → 领券(令牌限流)
     → 秒杀(Lua原子扣减 + RabbitMQ异步投递) → 订单落库(分库分表)
     → 对账补偿(回滚失败日志 + 定时扫描) → DLQ 兜底
```

### 压测结果（本机实测，两种口径）

> 口径说明：**「纯抢票时间」**= 环境全部预置好（用户已登录、券已建好、库存/缓存已预热、access token 已发放），从"同时开抢"到"所有请求响应结束"的耗时，是秒杀场景最核心的指标；**「完整流程」**= 注册 → 登录 → 令牌 → 秒杀全流程串行总耗时。

#### ① 纯抢票时间（本次实测，1000 人抢 100 券，推荐口径）

| 指标 | 结果 |
|---|---|
| 并发用户 / 库存 | 1000 / 100 |
| **纯抢票总耗时** | **2.47s** |
| **成功下单** | **100 单（=库存，零超卖）** |
| 库存不足拒绝 | 900 单（Lua 原子扣减精确拦截） |
| 一人一单 | ✅ 100 单 = 100 个不同用户 |
| 订单落库 | ✅ 100/100（hmdp_0:51 + hmdp_1:49，分片路由正确） |
| MQ 消费 | ✅ 0 积压、0 丢失（发布确认 + 手动 ACK + 对账日志闭环） |
| Redis 库存 | ✅ 100 → 0 |

#### ② 完整流程总耗时（早期实测，含注册/登录/令牌，作对照）

| 指标 | 结果 |
|---|---|
| 总耗时 | 5.15s（1000 个完整注册-登录-令牌-秒杀流程） |
| 秒杀接口耗时 | avg 0.12s / p95 0.16s / max 0.21s |

> 压测要点：本机压测需在 `rate-limit.ip-whitelist` 加入本机 IP 绕过 IP 级限流（保留用户级限流）；每个用户独立手机号自动注册。
>
> 压测方式：`loadtest/SeckillLoadTest.java`（JDK HttpClient，无第三方依赖）。准备阶段批量注册登录 N 个用户并发放 access token（不计时），随后用 `CyclicBarrier` 同步 N 个线程同时发起秒杀请求，统计从放行到全部响应结束的墙钟耗时。用法：`java SeckillLoadTest <用户数> <库存> <baseUrl>`。

## ⚠️ 已知适配说明

- **GEO 附近商户**：代码默认将坐标查询置空（兼容 Redis 5.0，`GEOSEARCH` 需 Redis 6.2+），按类型查询走数据库分页
- **分库分表**：用户/优惠券/订单等 8 类表按 MOD/HASH 分片，广播表（店铺/类型/博客等）双库同步
- **分表取单条查询**：`orderByDesc().one()` 类查询必须带 `LIMIT 1`，否则分片广播会返回多行（`TooManyResultsException`）
- **RabbitMQ 队列**：队列由 `RabbitConfig` 显式声明（`@RabbitListener` 默认不自动建队列，不声明会静默丢消息）

## 📄 License

Apache License 2.0
