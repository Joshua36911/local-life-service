# local-life-service · 黑马点评 Plus（企业级重构版）

> 基于"黑马点评"场景重构的**企业级本地生活服务平台**：围绕优惠券秒杀与热点查询，补齐高并发稳定性、动态令牌限流、消息可靠投递、数据一致性闭环，并加入订阅通知、候补排队等亮点功能。

## 📌 项目简介

"本地生活与商户运营"综合实战项目，覆盖：**商户浏览与查询、优惠券发放与抢购、达人探店、好友关注、签到与 UV 统计**等核心业务，围绕"高并发下的优惠券秒杀"与"热点查询"提供端到端的稳定性与一致性解决方案。

在经典版能力之上，重点补齐了以下企业级能力：

| 能力 | 说明 |
|---|---|
| 🚦 **全链路流控** | 令牌前置授权 + 令牌桶限流，资格判断与流量控制前置到入口 |
| 🗄️ **多层缓存** | 本地缓存 + Redis + 空值缓存 + 布隆过滤器，缓解穿透/击穿/雪崩 |
| 🔁 **一致性闭环** | Redis 扣减 → 订单创建 → 消息投递 → 数据库落库，状态流转 + 补偿策略 |
| 📦 **MQ 可靠性** | Kafka 发布确认、重试退避、死信/延迟队列、消费幂等与去重 |
| 🗂️ **分库分表** | ShardingSphere 分片路由 + 全局 ID 生成，订单类数据按需拆分 |
| 🔒 **分布式锁** | Redisson 重构：读锁/写锁/公平锁/非公平锁，注解式/命令式接入 |
| 📈 **运营能力** | 每日 Top 买家、订阅-通知-领取玩法 |

## 🏗️ 技术栈

| 层 | 技术 |
|---|---|
| 框架 | Spring Boot 3.5、MyBatis-Plus 3.5、ShardingSphere 5.3 |
| 中间件 | MySQL 8（双库分片）、Redis、Kafka 4.x、Redisson |
| 工具 | Hutool、Sa-Token、Knife4j、Jackson、Jasypt |
| 前端 | Vue 3 + Vite + Element Plus（`hmdp-vue3` 模块） |

> 环境要求：**JDK 17**、Maven 3.9+、MySQL 8、Redis、Kafka（KRaft 模式免 Zookeeper）。

## 📁 模块结构

```
hmdp-plus
├── hmdp-core-service        # 核心业务服务（入口，端口 8085）
├── hmdp-common              # 公共常量/工具
├── hmdp-parameter           # DTO 定义
├── hmdp-sharding            # 分库分表配置
├── hmdp-redisson-framework  # 分布式锁 / 布隆过滤器 / 延迟队列
├── hmdp-redis-tool-framework# Redis 工具 / 限流
├── hmdp-mq-framework        # Kafka 可靠消息
├── hmdp-id-generator-framework # 全局 ID 生成
└── hmdp-vue3                # Vue3 前端
```

## 🚀 快速启动

### 0. 环境准备

- JDK 17（`JAVA_HOME` 指向 JDK 17）
- MySQL 8：创建双库并导入脚本
- Redis（如设密码，同步修改 `application.yml`）
- Kafka（KRaft 单节点即可）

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

`hmdp-core-service/src/main/resources/` 下两个文件按本机环境调整：

- `application.yml`：`spring.data.redis`（host/port/password）
- `shardingsphere.yaml`：两个数据源的 `username`/`password`

### 3. 启动 Kafka（KRaft 单节点，免 Zookeeper）

```bash
# 首次需格式化（只需一次）
kafka-storage.sh random-uuid
kafka-storage.sh format -t <UUID> -c config/kraft-single.properties
# 启动
kafka-server-start.sh config/kraft-single.properties
```

应用启动时若 topic 不存在会自动创建（`auto.create.topics.enable=true`）。

### 4. 构建并启动后端

```bash
# 根目录（多模块，先 install 依赖模块）
mvn install -DskipTests
# 启动核心服务（端口 8085）
cd hmdp-core-service && mvn spring-boot:run
```

启动成功后访问：`http://localhost:8085/shop-type/list`

### 5. 启动前端（开发模式）

```bash
cd hmdp-vue3
npm install
npm run dev   # 默认 http://localhost:5173，代理 /api → 8085
```

生产构建：`npm run build`，产物在 `hmdp-vue3/dist`，可交给 nginx 托管（需配置 `/api` 反向代理到 8085 + SPA `try_files` 回退）。

## 🔑 登录说明

- 短信验证码模式：手机号 + 验证码（未注册手机号自动创建账户）
- 验证码由后端生成，日志/响应中可查看（演示环境未接真实短信通道）

## 📊 核心业务链路

```
用户 → 登录(Redis会话) → 浏览商户(多层缓存+布隆) → 领券(令牌限流)
     → 秒杀(Lua原子扣减 + Kafka可靠投递) → 订单落库(分库分表)
     → 对账补偿(定时扫描 + DLQ) → 订阅通知(延迟队列)
```

## ⚠️ 已知适配说明

- **GEO 附近商户**：代码默认将坐标查询置空（兼容 Redis 5.0，`GEOSEARCH` 需 Redis 6.2+），按类型查询走数据库分页
- **分库分表**：用户/优惠券/订单等 8 类表按 MOD/HASH 分片，广播表（店铺/类型/博客等）双库同步

## 📄 License

Apache License 2.0
