# wechatpay-v3-sim

> 面向开发联调与自动化测试的微信支付 APIv3 协议仿真网关，供本机与内网多个业务项目共用，仅用于仿真测试，禁止用于生产或真实资金交易。

## 📋 目录

- [项目简介](#项目简介)
- [技术栈](#技术栈)
- [项目结构](#项目结构)
- [环境要求](#环境要求)
- [快速开始](#快速开始)
- [配置说明](#配置说明)
- [部署指南](#部署指南)
- [常见问题](#常见问题)

## 项目简介

微信支付 APIv3 没有官方沙箱，小程序支付与 APP 支付也无法为测试单独申请商户号。本项目按微信支付 APIv3 协议实现下单、查单、关单、退款与异步通知，提供协议面 `/v3/**` 与控制面 `/__sim/**`，可在测试中主动制造重复回调、回调丢失、延迟到账、退款处理中、金额或单号不符、签名错误与投递失败重试。

### 核心功能

- √ JSAPI 与 APP 下单、按商户单号/微信支付单号查单、关单、申请退款、查询单笔退款
- √ 请求 RSA-SHA256 验签、应答签名、回调 AES-256-GCM 加密与签名，公钥模式下按商户号独立生成密钥
- √ 多项目与多商户隔离：项目令牌、管理员开户与令牌轮换、`demo` 固定夹具
- √ 控制面查询订单/退款/回调、人工推进支付/关单/退款终态、回调重发与篡改、场景规则与项目内重置、人工操作审计
- √ SQLite 持久化、回调重试与重启恢复、延迟自动支付、定时关单、重复通知、丢通知、三种篡改通知、回调 SSRF 白名单
- √ 官方 `wechatpay-java` 契约测试与集成测试
- 平台证书模式与 `GET /v3/certificates`（规划中）
- Native、H5、付款码等端点（规划中）
- 极简管理页面（规划中）

### 已知限制与适配差异

- 仅实现公钥模式，平台证书模式与 `/v3/certificates` 尚未实现。
- 回调重试节奏、`Request-ID` 格式与部分提示文案为近似实现，不代表真实微信行为。
- 仿真网关允许内网 `http://` 回调地址（真实微信要求 HTTPS），并在公钥模式强制校验请求头 `Wechatpay-Serial`、对时间戳窗口内重复的 `nonce` 返回 401；这些属于仿真侧加严，接入方不能据此判断生产能力。
- 控制面与协议面同端口部署，严禁公网暴露；反向代理必须屏蔽 `/__sim`。
- 上线前必须使用真实商户号完成小额真单联调，仿真结果不能替代真实微信验证。

## 技术栈

| 分类 | 技术 | 版本 |
| ---- | ---- | ---- |
| 运行时 | OpenJDK (Temurin) | 17.0.21 |
| 后端框架 | Spring Boot | 3.5.16 |
| 构建工具 | Maven | 3.9.8 |
| 存储 | SQLite (sqlite-jdbc) + HikariCP | 3.46.0.1 / 6.3.3 |
| Web / JSON | Spring MVC + Jackson | Jackson 2.21.4 |
| HTTP 客户端 | OkHttp（回调投递） | 4.12.0 |
| 日志 | SLF4J + Logback | Logback 1.5.34 |
| 代码简化 | Lombok | 1.18.46 |
| 测试 | JUnit 5 + wechatpay-java | 5.12.2 / 0.2.17 |

## 项目结构

```text
wechatpay-v3-sim/
├── pom.xml                          # 单模块 Maven 工程与依赖版本
├── Dockerfile                       # 多阶段构建可执行 jar 镜像
├── docker-compose.yml               # 单容器 + 持久化数据卷
├── db/schema.sql                    # SQLite 建表脚本（启动时自动执行，仅嵌入式 SQLite 适用）
├── docs/                            # 需求规划、接入指南（docs/integration-guide.md）与接入方标准（docs/payment-integration-standard.md）
├── fixtures/dev/                    # demo 项目固定密钥、参数与 README
├── scripts/smoke-test.sh            # 冒烟脚本：健康检查、下单、推进支付
└── src/
    ├── main/
    │   ├── java/com/wechatpaysim/
    │   │   ├── Protocol 相关：protocol/    # 协议面控制器、鉴权过滤器、应答签名、DTO
    │   │   ├── crypto/                     # RSA 签名验签、AES-256-GCM、PEM 处理
    │   │   ├── domain/                     # 项目/商户/订单/退款/规则/审计服务与实体
    │   │   ├── store/                      # SQLite 仓储与表结构初始化
    │   │   ├── notify/                     # 回调任务、投递、重试、SSRF 校验、调度
    │   │   ├── control/                    # 控制面控制器、令牌过滤器与 DTO
    │   │   ├── fixture/                    # demo 夹具加载
    │   │   ├── config/                     # 配置属性、数据源与线程池
    │   │   ├── exception/ 与 util/         # 控制面异常、哈希与时间工具
    │   │   └── WechatPaySimApplication.java
    │   └── resources/                      # application.yml、logback-spring.xml
    └── test/java/com/wechatpaysim/         # 加密单测、SDK 契约、隔离、重启恢复测试
```

## 环境要求

- JDK 17+
- Maven 3.9+
- 无外部数据库、Redis 或消息队列依赖；Docker 部署时需 Docker 24+ 与 Docker Compose v2

## 快速开始

### 本机启动

```powershell
# 1. 打包生成可执行 jar（pom 默认跳过测试，产物在 target/wechatpay-v3-sim-0.1.0.jar）
mvn clean package

# 2. 启动仿真网关（默认监听 18080；未设置 SIM_ADMIN_TOKEN 时管理员接口返回 503）
$env:SIM_ADMIN_TOKEN="dev-admin-token"; java -jar target/wechatpay-v3-sim-0.1.0.jar

# 3. 健康检查，返回 status=UP 即启动成功（另开终端执行）
curl http://127.0.0.1:18080/__sim/health
```

### 获取 demo 接入包

```powershell
# 查询 demo 项目全部商户参数与 PEM 文本（不返回 projectToken；demo 固定 token 同时写在 application.yml 与 fixtures/dev/README.txt）
curl -H "X-Sim-Project: demo" -H "X-Sim-Token: sim_demo_token_7f3c9a2e5b1d4c60" http://127.0.0.1:18080/__sim/fixtures
```

### 接入步骤

1. 将业务项目 `base-url` 指向仿真网关（本机 `http://127.0.0.1:18080`），只在 dev/test 配置启用。
2. 使用官方 SDK 时版本不低于 `0.2.15` 并以 `RSAPublicKeyConfig` 初始化；SDK 的 `HostName` 是枚举，通过自定义 OkHttpClient 拦截器改写域名即可，签名串只含路径与查询串，不受域名改写影响：

```java
OkHttpClient okHttpClient = new OkHttpClient.Builder()
        .addInterceptor(chain -> {
            HttpUrl rewritten = chain.request().url().newBuilder()
                    .scheme("http").host("127.0.0.1").port(18080).build();
            return chain.proceed(chain.request().newBuilder().url(rewritten).build());
        })
        .build();
RSAPublicKeyConfig config = new RSAPublicKeyConfig.Builder()
        .merchantId("1900000001")
        .privateKeyFromPath("fixtures/dev/merchant_private_key.pem")
        .merchantSerialNumber("5A1B2C3D4E5F60718293A4B5C6D7E8F901234567")
        .publicKeyFromPath("fixtures/dev/wechatpay_public_key.pem")
        .publicKeyId("PUB_KEY_ID_00000000000000000000000000000001")
        .apiV3Key("0123456789abcdef0123456789abcdef")
        .build();
HttpClient httpClient = new DefaultHttpClientBuilder().config(config).okHttpClient(okHttpClient).build();
JsapiService jsapiService = new JsapiService.Builder().config(config).httpClient(httpClient).build();
```

3. 自研 HTTP 客户端按 APIv3 规则签名，并在请求头携带 `Wechatpay-Serial: <商户公钥 ID>`；缺失或不匹配返回 400。
4. 回调接收端使用 `RSAPublicKeyNotificationConfig` + `NotificationParser` 验签解密，处理成功返回 HTTP 200 或 204；`notify_url` 必须位于允许的 CIDR/主机/端口内且不做 3xx 跳转。
5. 测试用例统一顺序：设置规则 → 下单 → 控制面推进 → 校验业务状态与回调。规则在订单或退款创建时快照，需在创建单据前设置；跨项目访问返回 404。
6. 新项目完整接入步骤、客户端配置、回调示例、测试配方与排障见 [docs/integration-guide.md](docs/integration-guide.md)；渠道无关的接入强制条款、场景矩阵与上线验收清单见 [docs/payment-integration-standard.md](docs/payment-integration-standard.md)。

### 场景规则设置示例

```powershell
# 为单号前缀 DROP_ 设置自动支付且不发送回调（实际请求需带项目令牌头）
curl -X PUT http://127.0.0.1:18080/__sim/rules -H "Content-Type: application/json" -H "X-Sim-Project: demo" -H "X-Sim-Token: sim_demo_token_7f3c9a2e5b1d4c60" -d "{\"mchId\":\"1900000001\",\"prefix\":\"DROP_\",\"autoPay\":\"immediate\",\"notify\":{\"drop\":true}}"
```

### 运行测试与冒烟

```powershell
# 运行全部测试（pom 默认跳过测试，必须显式关闭；覆盖加密工具、官方 SDK 契约、场景规则、隔离与重启恢复）
mvn test -Dmaven.test.skip=false

# 启动网关后另开终端执行冒烟脚本（需 bash、curl、openssl）
bash scripts/smoke-test.sh
```

## 配置说明

| 配置项 | 说明 | 默认值 |
| ---- | ---- | ---- |
| `server.port` | 协议面与控制面监听端口 | `18080` |
| `sim.storage.db-path` | SQLite 数据文件路径 | `data/wechatpay-sim.db` |
| `sim.admin-token` | 管理员接口令牌，对应环境变量 `SIM_ADMIN_TOKEN`；为空时 `/__sim/admin/**` 返回 503 | 空 |
| `sim.key-mode` | 密钥模式，当前仅支持 `PUBLIC_KEY` | `PUBLIC_KEY` |
| `sim.auth.timestamp-tolerance-seconds` | 请求时间戳允许偏差秒数，0 表示不校验 | `300` |
| `sim.auth.nonce-cache-seconds` | 进程内 nonce 去重窗口秒数 | `300` |
| `sim.demo-fixture-dir` | demo 项目密钥目录 | `fixtures/dev` |
| `sim.notify.allowed-cidrs` | 回调目标允许的 CIDR 列表 | 回环与 RFC1918 内网段 |
| `sim.notify.allow-hosts` | 回调目标显式允许的主机名列表（命中后跳过 CIDR 限制，仍校验协议、端口、userinfo 与解析地址固定） | `host.docker.internal` |
| `sim.notify.allowed-ports` | 回调目标允许的端口列表，内网项目自定义端口需显式添加 | `80,443,8080` |
| `sim.notify.max-attempts` | 全局回调最大尝试次数，规则 `notify.maxAttempts` 可覆盖 | `5` |
| `sim.notify.retry-intervals-ms` | 回调失败重试间隔（毫秒） | `1000,2000,5000,10000` |
| `sim.notify.timeout-ms` | 单次回调连接与读取超时（毫秒） | `5000` |
| `sim.notify.worker-threads` | 回调投递线程数 | `4` |
| `sim.scheduler.poll-interval-ms` | 自动支付、定时关单与回调派发轮询间隔（毫秒） | `200` |

## 部署指南

### Docker 单容器部署

```powershell
# 1. 构建镜像并以单容器启动，数据写入命名卷 wechatpay-sim-data，端口仅映射到本机 127.0.0.1
$env:SIM_ADMIN_TOKEN="replace-with-admin-token"; docker compose up -d --build

# 2. 健康检查
curl http://127.0.0.1:18080/__sim/health

# 3. 停止容器（保留数据卷；禁止使用 docker compose down -v，否则会删除历史数据）
docker compose down
```

- 跨机接入时把 compose 端口映射改为内网网段地址，并在反向代理屏蔽 `/__sim`，禁止公网暴露。
- 容器内 SQLite 文件为 `/data/wechatpay-sim.db`，重建容器必须复用同一命名卷。
- 备份使用 `sqlite3 /data/wechatpay-sim.db ".backup '/data/backup.db'"` 或停容器后复制，不要直接复制 WAL 模式下的单个 `.db` 文件。

### 可执行 jar 部署

```powershell
# 打包并以后台进程方式运行，日志写入 logs/wechatpay-v3-sim.log；本机 jar 运行使用相对数据路径
mvn clean package
java -Dfile.encoding=UTF-8 -jar target/wechatpay-v3-sim-0.1.0.jar --sim.storage.db-path=data/wechatpay-sim.db
```

## 常见问题

**Q: 启动后调用 `/__sim/admin/**` 返回 503？**
A: 未设置 `SIM_ADMIN_TOKEN`。管理员接口在未配置令牌时禁用，不提供默认令牌；设置环境变量或启动参数后重启。

**Q: SDK 抛 `ServiceException`，错误为 `平台证书序列号 Wechatpay-Serial 错误`？**
A: 公钥模式下所有 `/v3/**` 请求都必须携带 `Wechatpay-Serial` 且等于该商户的公钥 ID；使用 `RSAPublicKeyConfig` 初始化 SDK 会自动携带，自研客户端需手动设置。

**Q: 请求返回 401 `SIGN_ERROR`？**
A: 依次检查：时间戳偏差是否超过 300 秒、同一 nonce 是否重复使用、签名串是否使用原始未重排的路径与查询串及原始请求体字节、商户证书序列号是否与 fixture 一致。

**Q: 回调日志提示“回调地址被拒绝”或一直重试失败？**
A: 检查 `notify_url` 主机是否在允许 CIDR 或 `sim.notify.allow-hosts` 内、端口是否在 `sim.notify.allowed-ports` 内、是否使用 3xx 跳转；容器内访问宿主机用 `host.docker.internal`，同网络用服务名，使用非 80/443 端口时需显式加入允许端口。

**Q: 回调重试会在重启后继续吗？**
A: 会。投递任务与尝试记录持久化在 SQLite 中，启动时会把 `SENDING` 状态恢复为 `PENDING` 并按到期时间继续重试；自动支付与定时关单的到期时间同样持久化。

**Q: 为什么对象存储用 SQLite，且建表脚本在启动时自动执行？**
A: 仿真网关定位为单实例内网测试工具，SQLite 单文件配合 WAL 足以承载测试流量；嵌入式数据库无法要求用户先手工执行 SQL，`db/schema.sql` 在启动时按 `CREATE TABLE IF NOT EXISTS` 自动检查。需要多副本或更高并发时再迁移 MySQL，仓储层使用标准 SQL。

**Q: 为什么控制面接口没有引入 Spring Security 与 OpenAPI 文档？**
A: 本项目是按需求规划实现的内部测试工具，协议面鉴权遵循微信支付 V3 签名协议，控制面使用项目令牌/管理员令牌过滤器与 `/__sim/**` 路径约束；如需在线接口文档，可后续按团队规范接入 Knife4j。
