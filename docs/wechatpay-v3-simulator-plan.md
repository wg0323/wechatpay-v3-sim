# 微信支付 V3 协议仿真网关：独立项目需求与实施规划

本文是独立项目 `wechatpay-v3-sim` 的需求与实施规划，开发在单独仓库进行，不向 `come-often` 仓库写入代码。读者是后续实现者与各接入项目的开发者；读完应能直接建仓库、按里程碑实现与验收，并明确仿真覆盖不到的范围。

## 1. 要解决的问题

微信支付 APIv3 没有官方沙箱，小程序支付与 APP 支付也没有测试商户号，`wx.requestPayment` 与 APP 端微信 SDK 调起都必须由真实商户号签发的 `prepay_id` 才能拉起。支付宝有官方沙箱，微信这条链路在拿到甲方商户资质前只能靠自建测试环境。

这一步要解决三件事：

- 把下单、查单、关单、退款、异步回调这条链路按微信 V3 协议跑通，包含签名、验签、AES-256-GCM 回调解密、重放与幂等。
- 能在测试里主动制造异常：重复回调、回调丢失、延迟到账、退款处理中、金额或订单号不符、签名错误、回调失败重试。
- 一个服务同时供多个项目使用，不需要为每个仓库重复造 mock。

适用于开发联调、自动化集成测试、交付前演练。不适用于生产，不承载真实资金，不能替代甲方真实商户号的联调窗口。

## 2. 范围

### 2.1 纳入范围

- 协议面（`/v3/**`）：默认按微信支付 APIv3 协议，用 RSA-SHA256 处理请求签名与应答签名，用 AES-256-GCM 加密回调 `resource`。
- 控制面（`/__sim/**`）：与协议面同容器部署，不暴露公网；提供项目与商户管理、订单与退款查询、人工推进状态、场景规则、回调记录与重发、项目内数据重置。
- 两个密钥模式：默认使用微信支付公钥模式；平台证书模式作为第二阶段能力，需提供 `/v3/certificates`。
- 支付方式：首版覆盖小程序 JSAPI 支付与 APP 支付，两者共用查单、关单、退款、回调、幂等与场景规则。
- 多项目与多商户：一份进程可登记多个项目，每个项目可绑定多个 `appid`/`mchid`；项目之间数据、规则、令牌与重置范围隔离，互不影响。
- 历史留档：SQLite 持久化保存订单、退款、回调尝试与人工操作审计，不做定时清理。
- 交付物：可执行 jar、Docker 镜像与单容器 compose（最终运行形态）、默认开发用 fixture、Postman/curl 脚本、接入说明、自动化契约测试。

### 2.2 不纳入范围

- 支付宝。支付宝有官方沙箱，直接使用官方环境。
- 真实资金流转、真实结算、真实对账文件、风控与限额。
- H5、付款码、Native、合单、分账、转账、服务商/电商收付通。APP 支付已纳入首版，其余后续按接入项目需要增加端点。
- 微信登录 `code2session`、订阅消息、发货信息管理，这些不属于支付网关协议面。
- 公网部署。它是共享内网测试工具，不具备任何生产用途。

## 3. 参考依据

协议与行为以官方文档为准，实现阶段逐项对照：

- 微信支付 APIv3 接口规则、签名生成与验证、证书和回调报文解密、微信支付公钥验签说明；
- 官方接入易错点（公钥模式请求头、`wechatpay-java` ≥ 0.2.15、重发通知重新签名）：`https://pay.wechatpay.cn/doc/v3/merchant/4054257713`；
- 如何从平台证书切换成微信支付公钥：`https://pay.wechatpay.cn/doc/v3/partner/4012925289`；
- 如何使用平台证书验签名（时间戳 5 分钟偏差建议）：`https://pay.weixin.qq.com/doc/v3/partner/4013059030`；
- JSAPI 下单、APP 下单、查询订单、关闭订单、申请退款、查询单笔退款、支付通知与退款通知接口文档；
- 官方 Java SDK `wechatpay-apiv3/wechatpay-java`，同时作为仿真服务的“标准消费方”，用于契约测试。

开源对照（2026-12-25 查证）：

| 项目 | 语言 / 许可 | 可借鉴 | 不能直接满足的点 |
| --- | --- | --- | --- |
| [env107/pay-sandbox](https://github.com/env107/pay-sandbox) | Go + Vue，MIT，v1.1.0（2026-01-14） | 控制面思路、模拟支付页、回调重试任务 | 不校验请求签名，响应不带签名头，回调为明文且 `ciphertext` 写死，官方 SDK 无法直接消费 |
| [MUedsa/wechat-mch-mock](https://github.com/MUedsa/wechat-mch-mock) | Java，Spring Boot 3 | 证书接口 Mock 的最小结构 | 只实现 `/v3/certificates` |
| [oolon-io/simu-server](https://github.com/oolon-io/simu-server) | Java，2021 年 | JSAPI 支付与退款的流程状态 | 明确不做加解密与验签，关单未实现，多年未更新 |
| [taizan-saas 的 wechatpay 包](https://github.com/pt21014/taizan-saas/blob/HEAD/packages/wechatpay) | TypeScript | 回调验签解密的测试写法、原始报文验签的坑 | 不是服务端网关 |
| [MsNan/uniapp-wx-lab](https://github.com/MsNan/uniapp-wx-lab) | Node.js | 本地回调验签解密工具与测试夹具 | 只做接收端验证，不是完整网关 |

结论：没有开箱即用且协议完整的开源网关，协议加密层必须自己实现；控制面设计与测试方法可以借鉴上述项目。

## 4. 技术选型

建议采用 **Java 17 + Spring Boot 3 + Maven**，打成单个可执行 jar，最终以一个 Docker 容器实例常驻运行，默认端口 `18080`。状态落在一个挂载到 volume 的 SQLite 文件里，不引入数据库或消息队列容器。

选它的理由：

- 本机与后续多数项目是 Java 栈，维护成本低；官方 `wechatpay-java` 可直接用于验证协议实现是否正确。
- HTTP 协议面对其他语言项目无侵入，Go、Node、Python 项目只需把请求基地址指向仿真服务地址。
- 单实例测试流量下，瓶颈在每次请求的 RSA 签名验签与等价的回调加密，不在数据库写入；SQLite 单文件配合 WAL 足以承载，后续若实测不够再加 MySQL 容器，不影响对外协议。

否决的方案：

- fork `env107/pay-sandbox` 并补加密：要同时维护 Go 与 Vue 两套技术栈，且用 Go 再写一遍签名验签后，与 Java SDK 的对照成本没有减少。
- 继续在每个业务仓库写 `MockPayGateway`：无法覆盖验签、异步通知、退款通知等真实分支，且每加一个项目就复制一遍。

需提前注意的接入限制：`wechatpay-java` 各服务类的 `HostName` 只接受官方域名枚举。接入方要么用自己的 HTTP 客户端实现 `PayGateway` 并配置 `base-url`，要么传入自定义 `HttpClient`（用 OkHttp 拦截器把域名改写到 `http://127.0.0.1:18080`）。推荐前者；如果项目选择直接使用官方 SDK，文档给出一段可复制的拦截器示例。不要采用改 hosts 加自签 HTTPS 证书的方案。V3 请求签名串只含路径与查询串、不含 scheme 与 host，所以域名改写不影响签名，这是拦截器方案可行的前提。公钥模式下 `wechatpay-java` 需使用 `0.2.15` 及以上版本并以 `RSAPublicKeyConfig` 初始化，旧版本与 `RSAAutoCertificateConfig` 不支持纯公钥模式。

## 5. 总体结构

```mermaid
flowchart LR
  subgraph 业务项目["接入项目（测试/开发环境）"]
    APP["业务服务<br/>PayGateway 实现"]
    MP["小程序/APP 端<br/>支付适配层 stub"]
  end
  subgraph 仿真网关["wechatpay-v3-sim（单 Docker 容器）"]
    P["协议面 /v3/**<br/>验签、签名、错误码"]
    C["控制面 /__sim/**<br/>项目隔离、状态推进、规则"]
    N["回调调度<br/>签名、加密、重试"]
    K["项目与密钥<br/>商户密钥 / 平台密钥 / APIv3 密钥"]
    S[("SQLite 文件<br/>/data/wechatpay-sim.db")]
  end
  APP -->|"签名请求指向仿真服务地址"| P
  P --> S
  C --> S
  S --> N
  N -->|"加密回调到 notify_url"| APP
  K --> P
  K --> N
  N -.->|"解析与验签"| APP
```

模块划分（单 Maven 模块即可，不拆微服务）：

- `protocol`：`/v3/**` 控制器、请求鉴权过滤器、应答签名、错误码映射、请求参数校验。
- `crypto`：RSA-SHA256 签名与验签、AES-256-GCM 加解密、公钥/证书加载与自签证书生成、签名串构造。
- `domain`：项目、商户、支付交易、退款、回调记录的状态机与幂等规则。
- `store`：SQLite 连接、PRAGMA 初始化与迁移脚本、按项目/商户限定的查询与写入、持久化调度字段、人工操作审计。
- `notify`：通知报文组装、签名加密、持久化投递任务与独立有界线程池、启动恢复、HTTP 投递、失败重试、白名单与防 SSRF 校验、投递记录。
- `control`：`/__sim/**` 管理接口、项目令牌校验、场景规则匹配、项目内重置。
- `fixture`：项目密钥生成、导出接入包。
- `config`：监听地址、数据库路径、项目预置、回调重试参数、密钥模式。

### 5.1 存储方案：SQLite 单文件

- 数据文件固定在容器内 `/data/wechatpay-sim.db`，通过 Docker volume 或宿主机目录挂载；重建容器不能丢文件。
- 每个连接初始化时设置 WAL（`journal_mode=WAL`）、`busy_timeout=5000`、`foreign_keys=ON`；连接池限定为少量连接（如 5 个），数据访问层用 Spring JdbcTemplate 手写标准 SQL。单进程内并发写由 SQLite 串行处理，写事务保持短小，不在事务内发 HTTP 回调。
- 表结构：`projects`、`merchants`、`transactions`、`refunds`、`notify_attempts`、`rules`、`audit_events`。唯一约束：`merchants.mchid` 全局唯一（一个商户号只能归属一个项目，重复开户返回 409）、`projects.project_key` 与 `projects.project_token_hash` 唯一、`(mchid, out_trade_no)`、`(mchid, out_refund_no)`；`appid` 与 `mchid` 成对登记并校验绑定关系；状态流转用带旧状态条件的 UPDATE 防止并发抢写。
- 持久化调度：订单与退款记录保存规则快照及自动动作到期时间，回调尝试保存下一次重试时间与状态；回调重试、延迟自动支付、定时关单、延迟通知均由这些字段驱动，进程启动时扫描恢复未完成任务，不依赖纯内存定时器。
- 时间与令牌：所有对外时间字段统一为 `yyyy-MM-ddTHH:mm:ss+08:00`（东八区），内部时间戳用 UTC 毫秒；`project_token` 只存 SHA-256 哈希，明文仅在创建项目或轮换令牌的响应中返回一次。
- **不做定时清理，也不设 TTL**。订单、退款、回调尝试与人工操作记录一直保留，便于和业务程序侧逐条对账。磁盘占用按每单约 1KB 订单行、每次回调含请求与响应约 4KB 估算：日 1000 单、每单 3 次回调时约 13MB/天。容器只做容量监控与备份，不做自动删除。
- 备份使用 SQLite 在线备份（`sqlite3 .backup`）或停容器后复制，不能直接复制 WAL 模式下的单个 `.db` 文件。
- 切换 MySQL 的触发条件：需要多副本运行；实测出现持续写争用或 `SQLITE_BUSY` 超时影响测试；要求复用既有 MySQL 运维与备份体系。届时新增 MySQL 容器，仓储层保持标准 SQL，主要改数据源与少量方言。

### 5.2 多项目隔离

- `projects` 为租户边界，`project_key` 全局唯一，创建时生成独立的 `project_token`（仅存哈希）；一个 `mchid` 只能登记到一个项目下，一个项目可登记多个商户（`appid` + `mchid`）。
- 协议面不额外做项目令牌：微信请求自带商户签名，仿真网关按 `mchid`/`appid` 找到所属项目，订单、退款、回调尝试、规则全部带 `project_id`。
- 控制面除 `/__sim/health` 外，普通操作必须带 `X-Sim-Project` 与 `X-Sim-Token`；查询、推进、规则、重发、重置都只作用于当前项目，跨项目访问返回 404。项目与商户的开户、令牌轮换走管理员接口，使用环境变量 `SIM_ADMIN_TOKEN`；未配置或为空时管理员接口返回 503，不提供默认令牌。
- 场景规则作用域为「当前项目 + 商户」；同项目内按单号前缀细化。
- 重置是项目内显式操作，只删当前项目的交易、退款、回调和规则，并在 `audit_events` 记录重置时间与项目。共享环境下推荐用独立 `out_trade_no` 前缀隔离测试，不依赖重置。
- 默认 fixture 仅作为 `demo` 项目的本地冒烟示例，正式接入的每个项目必须从管理员处获取自己的项目与商户，禁止共用 fixture 商户号。

## 6. 协议面清单

M0 阶段先把下列端点整理成逐字段对照表，明确请求字段、响应字段、状态码与错误码，再写代码。

| 能力 | 方法与路径 | 优先级 |
| --- | --- | --- |
| JSAPI 下单（小程序） | `POST /v3/pay/transactions/jsapi` | P0 |
| APP 下单 | `POST /v3/pay/transactions/app` | P0 |
| 按商户单号查单 | `GET /v3/pay/transactions/out-trade-no/{out_trade_no}?mchid=` | P0 |
| 按微信支付单号查单 | `GET /v3/pay/transactions/id/{transaction_id}?mchid=` | P0 |
| 关闭订单 | `POST /v3/pay/transactions/out-trade-no/{out_trade_no}/close` | P0 |
| 申请退款 | `POST /v3/refund/domestic/refunds` | P0 |
| 查询单笔退款 | `GET /v3/refund/domestic/refunds/{out_refund_no}` | P0 |
| 支付成功通知 | 仿真网关向 `notify_url` 投递 `TRANSACTION.SUCCESS` | P0 |
| 退款结果通知 | 仿真网关向 `notify_url` 投递退款结果通知 | P0 |
| 平台证书下载 | `GET /v3/certificates` | P1 |
| Native 下单 | `POST /v3/pay/transactions/native` | P2 |
| H5 下单 / 付款码 | 对应 V3 端点 | P2 |

协议实现要点：

- 请求鉴权：解析 `Authorization: WECHATPAY2-SHA256-RSA2048 ...`，按 `HTTP 方法\nURL 路径与查询串\n时间戳\n随机串\n请求体\n` 拼签名串，用商户公钥验证。URL 取原始请求目标串（不做解码重排），请求体取原始字节；验签失败返回 `SIGN_ERROR`，错误体为 `{code,message,detail}`。
- 时间戳与重放：时间戳偏差阈值默认 300 秒（`auth.timestamp-tolerance-seconds` 可配置，300 秒为官方对商户侧的建议值），超限返回 401；`nonce` 在窗口内重复返回 401，去重使用进程内缓存，不逐请求写 SQLite。这是仿真侧加严，真实微信不保证拒绝重放请求，接入方不能依赖该行为。
- 公钥模式请求头：`Wechatpay-Serial` 必填且必须等于该商户登记的公钥 ID，缺失或不匹配返回 400 `PARAM_ERROR`；应答的 `Wechatpay-Serial` 回写同一公钥 ID，`Wechatpay-Signature-Type` 固定为 `WECHATPAY2-SHA256-RSA2048`。
- 应答签名：除 204 空响应外，每个响应均设置 `Wechatpay-Signature`、`Wechatpay-Timestamp`、`Wechatpay-Nonce`、`Wechatpay-Serial`、`Wechatpay-Signature-Type` 与 `Request-ID`。签名串为 `时间戳\n随机串\n响应体\n`，签名对象必须是实际写出的响应字节。
- 回调通知：外层 JSON 包含 `id`、`create_time`、`resource_type`、`event_type`、`summary`、`resource`；`resource_type` 为 `encrypt-resource`，支付通知 `event_type` 为 `TRANSACTION.SUCCESS`、`associated_data` 为 `transaction`，退款通知 `event_type` 为 `REFUND.SUCCESS` / `REFUND.ABNORMAL` / `REFUND.CLOSED`、`associated_data` 为 `refund`；`resource.ciphertext` 用 APIv3 密钥做 AES-256-GCM 加密，`nonce` 为 12 字节随机串，密文为密文串拼接 16 字节 GCM tag 后 Base64；请求头带同样的签名头，`Wechatpay-Serial` 使用当前商户的平台公钥 ID（证书模式为证书序列号）。
- 回调投递与重发：每次投递、重试、重发都重新生成 `Wechatpay-Timestamp`、`Wechatpay-Nonce` 和签名，同一通知的重试与重复通知复用通知 `id`；支付通知发往下单时的 `notify_url`，退款通知仅在退款申请传了 `notify_url` 时投递。回调由独立有界线程池异步执行，不占用协议请求线程。
- 回调应答处理：接入方返回 200 或 204 视为成功并停止重试；返回 4xx/5xx 或超时按规则重试，每次尝试记录 URL、请求头、请求体、响应状态码、响应体与耗时。
- JSAPI 与 APP 下单差异：JSAPI 需传 `payer.openid`；APP 不传 `payer`，响应同样只返回 `prepay_id`。APP 客户端调起支付所需的二次签名（`sign`、`noncestr`、`timestamp` 等参数）由接入项目服务端用商户私钥生成，属于业务侧代码；仿真网关只负责下单、查单、关单、退款与通知，支付通知的 `trade_type` 按实际下单方式分别为 `JSAPI` 与 `APP`。
- 自动支付时序：`autoPay=immediate` 时下单请求仍先返回 `prepay_id`，订单推进 `SUCCESS` 与回调由后台任务异步执行，不在下单请求内同步完成。
- 订单状态与重复下单：`NOTPAY` → `SUCCESS`，或 `NOTPAY` → `CLOSED`；`SUCCESS` 后不可关闭。同一 `out_trade_no` 同参数重复下单幂等返回原 `prepay_id` 且不重复触发通知；同单号修改金额等参数时按官方错误码报错；已支付订单重复下单、对已支付或已关闭订单关单同样按官方错误码返回。
- 退款状态：`PROCESSING` → `SUCCESS` / `ABNORMAL` / `CLOSED`；支持多笔部分退款，累计金额不超过实付金额，仅 `SUCCESS` 订单可退款；同一 `out_refund_no` 同参数重复提交幂等返回原退款单，异参数返回 4xx；状态变更且登记了 `notify_url` 时触发退款通知。
- 金额一律用整数分，币种 `CNY`；`appid` 与 `mchid` 必须已登记且互相对应，请求中二者不匹配返回 400（错误码以 M0 对照表核对官方文档为准）。
- M0 错误码对照表至少逐项固定以下场景的精确 HTTP 状态码与错误码（以官方文档核对，不得自创）：请求签名缺失/错误/过期、`Wechatpay-Serial` 缺失或不匹配；参数缺失或非法、商户未登记、`appid` 与 `mchid` 不匹配；重复下单（同参幂等、异参、已支付）；订单不存在、已支付或已关闭时关单；退款订单不存在/未支付/已关闭、退款金额超出可退余额、重复 `out_refund_no` 异参；除场景规则外不做随机失败注入。

## 7. 密钥与配置

### 7.1 两种模式

- `PUBLIC_KEY`（默认，P0）：每个商户号各自一套密钥材料：商户 RSA 2048 密钥对（商户私钥交接入方签请求）、平台 RSA 2048 密钥对（平台私钥留在仿真网关签应答、回调与退款通知）、平台公钥 ID（`PUB_KEY_ID_` + 32 位数字）与 32 字节 APIv3 密钥。`demo` 商户从 `fixtures/dev/` 加载固定密钥与参数；其他项目在创建商户时按商户生成并落库，不复用 demo 或跨商户共用。密钥 PEM 只在创建商户或轮换密钥的响应与 `/__sim/fixtures` 返回，不写日志。
- `PLATFORM_CERT`（P1）：仿真网关为每个商户生成自签平台证书（序列号 40 位大写十六进制）并实现 `GET /v3/certificates` 的加密返回；用于兼容使用 `RSAAutoCertificateConfig` 或平台证书校验的旧项目。

默认 fixture 放在仓库 `fixtures/dev/`，作为 `demo` 项目的固定 `projectKey`、`projectToken`、商户密钥与平台密钥，随仓库固定，内容明确标注“仅用于本地与内网仿真，禁止用于生产”。接入包包括：

- `projectKey`、`appid`、`mchid`、`apiV3Key`、`wechatpayPublicKeyId`；
- `projectToken` 固定值只写在 fixture 的 `README.txt`，其他项目的 token 只在创建/轮换响应中返回一次，`/__sim/fixtures` 不返回；
- `merchant_private_key.pem`、`merchant_public_key.pem`；
- `wechatpay_public_key.pem`；
- `README.txt` 写明 `projectToken`、`base-url`、控制面调用头与回调地址白名单限制。

运行时通过环境变量与配置覆盖默认值，容器内配置示例：

```yaml
sim:
  server:
    port: 18080
    bind: 0.0.0.0        # 容器内监听；对外范围由宿主机端口映射决定
  storage:
    db-path: /data/wechatpay-sim.db
    busy-timeout-ms: 5000
  key-mode: PUBLIC_KEY
  admin-token: ${SIM_ADMIN_TOKEN}   # 未设置或为空时 /__sim/admin/** 返回 503，无默认令牌
  auth:
    timestamp-tolerance-seconds: 300  # 官方建议值，0 表示不校验
    nonce-cache-seconds: 300          # 进程内 nonce 去重窗口
  demo-merchant:         # 仅本地冒烟用的 demo 项目，不供其他项目共用
    app-id: wx0000000000000001
    mch-id: "1900000001"
    merchant-serial-no: 5A1B2C3D4E5F60718293A4B5C6D7E8F901234567
    pub-key-id: PUB_KEY_ID_00000000000000000000000000000001
    api-v3-key: 0123456789abcdef0123456789abcdef
  notify:
    allowed-cidrs:
      - 127.0.0.0/8
      - 10.0.0.0/8
      - 172.16.0.0/12
      - 192.168.0.0/16
    allow-hosts: [host.docker.internal]
    allowed-ports: [80, 443, 8080]   # 内网项目使用其他端口时显式加入
    max-attempts: 5
    retry-intervals-ms: [1000, 2000, 5000, 10000]
    timeout-ms: 5000
    worker-threads: 4
```

回调目标只允许回环地址、RFC1918 内网地址与显式配置的主机名（如 `host.docker.internal`、同一 Docker 网络的服务名），并要求：仅 `http`/`https` 协议、URL 中不得含 userinfo、端口在 `allowed-ports` 内；DNS 解析出的全部地址都须通过 CIDR 校验（拒绝公网、链路本地、IPv6 公网及 IPv4 映射地址）；连接固定到校验通过的 IP 以防 DNS rebinding；禁止跟随 3xx 跳转。`notify_url` 不在允许范围时拒绝投递并记录错误。

### 7.2 默认 fixture 取值

为避免每台机器生成不同密钥导致测试不可复现，`demo` 项目固定一套开发用密钥与参数：

| 项 | 值 |
| --- | --- |
| `projectKey` | `demo` |
| `projectToken` | `sim_demo_token_7f3c9a2e5b1d4c60`（固定值，仅写在 `fixtures/dev/README.txt`） |
| `appid` | `wx0000000000000001` |
| `mchid` | `1900000001` |
| 商户证书序列号 | `5A1B2C3D4E5F60718293A4B5C6D7E8F901234567` |
| 平台公钥 ID | `PUB_KEY_ID_00000000000000000000000000000001` |
| APIv3 密钥 | `0123456789abcdef0123456789abcdef` |
| 服务地址（本机端口映射示例） | `http://127.0.0.1:18080` |

服务启动时从 `fixtures/dev/` 加载 `demo` 商户的固定密钥与参数；其他项目通过管理员接口创建，由服务按商户生成密钥，绝不复用 demo 密钥。带 `demo` 项目头调用 `GET /__sim/fixtures` 可返回接入参数与 PEM 文本（不含 `projectToken`）。

## 8. 控制面设计

控制面与协议面共用端口，路径以 `/__sim` 开头，不与 `/v3` 冲突。不返回业务风格统一包装，直接用 JSON 与 HTTP 状态码，便于测试脚本调用。

| 端点 | 作用 |
| --- | --- |
| `GET /__sim/health` | 存活检查，无需令牌，返回版本、密钥模式、项目数 |
| `POST /__sim/admin/projects`、`POST /__sim/admin/projects/{projectKey}/merchants` | 管理员接口：创建项目、轮换项目令牌、为项目登记商户并按商户生成密钥材料；`projectToken` 明文只在创建项目或轮换令牌的响应中返回一次，状态码：重复 `projectKey`/`mchid` 返回 409 |
| `GET /__sim/fixtures` | 返回当前项目所有商户的接入包（参数与 PEM，不含 `projectToken`） |
| `GET /__sim/orders`、`GET /__sim/orders/{outTradeNo}` | 查看当前项目的交易状态、金额、回调记录 |
| `POST /__sim/orders/{outTradeNo}/pay` | 将 `NOTPAY` 推进为 `SUCCESS`，生成 `transaction_id`、`success_time` 并触发回调 |
| `POST /__sim/orders/{outTradeNo}/fail` | 模拟支付失败或用户取消，不改变订单为已支付 |
| `POST /__sim/orders/{outTradeNo}/close` | 将未支付订单置为 `CLOSED` |
| `GET /__sim/refunds`、`POST /__sim/refunds/{outRefundNo}/finish` | 查看当前项目退款；`body` 指定终态 `SUCCESS`、`ABNORMAL` 或 `CLOSED`，退款申请带 `notify_url` 时触发退款通知 |
| `GET /__sim/callbacks?outTradeNo=` | 查询当前项目的回调尝试明细 |
| `POST /__sim/callbacks/{callbackId}/resend` | 对指定通知重新投递，可按场景发送重复或篡改版本 |
| `PUT /__sim/rules` | 设置当前项目场景规则；`DELETE /__sim/rules` 清空 |
| `POST /__sim/reset` | 只清空当前项目的交易、退款、回调与规则，保留项目、商户与密钥；写入审计事件 |

除 `/__sim/health` 外，管理员接口使用 `Authorization: Bearer ${SIM_ADMIN_TOKEN}`，项目接口使用 `X-Sim-Project` 与 `X-Sim-Token`。令牌缺失或错误返回 401，跨项目访问返回 404。`SIM_ADMIN_TOKEN` 未配置或为空时，`/__sim/admin/**` 全部返回 503，不提供默认令牌。`project_token` 只存 SHA-256 哈希；`/__sim/fixtures` 需要项目令牌，返回当前项目商户的参数与 PEM，不返回 `projectToken`。控制面与协议面同端口部署时，反向代理必须屏蔽 `/__sim`；令牌、私钥与响应密文不得写入日志。人工推进状态、重发回调、修改规则与重置都写入 `audit_events`，字段包括项目、操作、目标单号、请求参数与时间。

场景规则作用域为「当前项目 + 商户默认」或「当前项目 + 商户 + 单号前缀」，同一请求命中多条时前缀更长者优先。规则在订单或退款创建时按当时生效规则匹配并快照到单据（含 `notify` 字段），之后修改规则不影响已创建单据；控制面人工推进、状态推进与重发不受规则阻止，`autoPay=never` 时仍可调用 `/pay` 推进。`POST /__sim/callbacks/{callbackId}/resend` 默认按当前规则生成报文，可在请求体中覆盖 `tamper` 与重复次数。规则字段：

| 字段 | 取值 | 用途 |
| --- | --- | --- |
| `autoPay` | `manual`（默认）/ `immediate` / `never` | 下单后是否自动支付成功 |
| `payDelayMs` | 非负整数 | 自动支付前的延迟 |
| `closeAfterMs` | 非负整数，0 表示不自动关闭 | 下单后定时关单，用于超时关单测试 |
| `refundDefaultStatus` | `PROCESSING`（默认）/ `SUCCESS` / `ABNORMAL` / `CLOSED` | 退款提交后的初始状态；非 `PROCESSING` 时按官方通知语义触发退款通知 |
| `notify.delayMs` | 非负整数 | 通知投递延迟 |
| `notify.maxAttempts` | 正整数 | 覆盖全局重试次数 |
| `notify.duplicateTimes` | 非负整数 | 成功投递后再重复发送的次数，复用通知 `id` 并重新签名 |
| `notify.drop` | `false`（默认）/ `true` | 不发送通知，用于验证查单补偿 |
| `notify.tamper` | `none`（默认）/ `signature` / `body` / `amount` | `signature` 发错误签名；`body` 改报文且不重签；`amount` 用平台私钥重签但金额与订单不符，用于验证消费方金额校验 |

重试间隔、最大次数均为可配置近似值，不宣称与真实微信完全一致；需要精确节奏的项目通过规则调整。

## 9. 里程碑与验收

每个里程碑结束后执行对应验收，不通过不进入下一阶段。M0 至 M1b 合计约 9–12 人日。

| 阶段 | 工作量估计 | 内容 | 验收动作 |
| --- | --- | --- | --- |
| M0 协议核对 | 2–3 天 | 输出端点、字段与错误码对照表；完成签名、验签、AES-GCM 工具；最小 JSAPI 与 APP 下单及回调 | 官方 `wechatpay-java`（≥0.2.15，`RSAPublicKeyConfig`）的 JSAPI 与 APP 服务类客户端分别对仿真服务完成下单、查单；`NotificationParser` 成功解析两种回调；官方文档样例签名逐字节通过；对照表覆盖重复下单、关单、退款错误语义 |
| M1a 协议面 P0 | 4–5 天 | P0 全部端点（JSAPI + APP）、按商户生成公钥模式密钥、请求 `Wechatpay-Serial` 校验、幂等与错误码、回调投递与重试 | 自动化集成测试覆盖：JSAPI 与 APP 下单→回调→入账；同单号同参重复下单幂等返回原 `prepay_id`；重复回调幂等；查单补偿；关单及已支付/已关闭关单错误码；退款成功、部分退款、重复退款幂等与异参报错；验签失败 401；时间戳过期 401；nonce 重放 401；`Wechatpay-Serial` 缺失/不匹配 400；回调失败重试后成功且每次重试重新签名；`tamper=amount` 重签名金额不符被消费方拒绝 |
| M1b 可用性与交付 | 3–4 天 | 多项目与项目令牌、SQLite 持久化与启动恢复、控制面与场景规则、审计记录、fixture 导出、项目内重置、Dockerfile 与单容器 compose、接入说明 | 两个项目的数据、规则、令牌与重置互不影响，跨项目访问（查询、推进、规则、重发、重置）返回 404；管理员接口无令牌/错令牌 401，未配置 `SIM_ADMIN_TOKEN` 时 503；规则快照与 `autoPay` 异步时序生效；SSRF 校验拒绝公网地址、3xx 跳转与解析到公网的域名并记录；Docker 挂载卷重启后订单、退款、回调、审计记录保留，待重试回调与未到期自动动作在重启后恢复；`come-often` 在 dev 配置下跑通一条真实 `WxPayV3Gateway` 流程 |
| M2 场景与兼容 | 2–4 天 | 规则与故障注入、退款通知、平台证书模式与 `/v3/certificates`、投递日志查询与重发、错误码补齐 | 场景矩阵全绿：延迟到账、丢回调后查单补偿、重复通知（复用通知 `id`、重新签名）、三种篡改通知被消费方识别并拒绝（`amount` 为重签名后金额不符）、退款异步通知、证书模式客户端通过 |
| M3 按需扩展 | 按实际接入 | Native/H5/付款码端点、极简管理页、JUnit 辅助、CI 流水线 | 由真实接入项目提出，不做无项目使用的端点 |

交付物清单：

- 仓库 README：5 分钟启动、项目开户、fixture 获取、接入步骤、已知限制；
- 默认 `demo` fixture 与密钥说明；
- 可执行 jar、Dockerfile 与单容器 compose（挂载数据卷）；
- 契约测试与场景测试集；
- SQLite 备份与恢复说明（在线 `.backup` 或停容器复制）；
- 一份给接入项目的接入示例（自定义 `HttpClient` 改写服务地址、或 `PayGateway` 配置 `base-url`）。

## 10. 独立仓库建议结构

```text
wechatpay-v3-sim/
├── pom.xml
├── Dockerfile
├── docker-compose.yml    # 单容器 + 挂载 wechatpay-sim-data:/data
├── README.md
├── fixtures/dev/
├── scripts/smoke-test.sh
├── src/main/java/...     # protocol / crypto / domain / store / notify / control / fixture / config
├── src/main/resources/application.yml
├── src/main/resources/db/schema.sql
└── src/test/java/...     # 官方 SDK 契约测试 + 场景测试
```

## 11. 消费项目接入约定

- 只在 dev/test 配置启用仿真地址，生产配置不出现仿真服务地址与仿真 fixture 密钥。
- 每个项目向管理员申请独立的 `projectKey`、`projectToken` 与商户接入包，不共用 `demo` 商户；业务程序与控制面请求都带项目头，仿真侧按项目隔离数据。
- 每个项目的支付代码保留 `PayGateway` 抽象：真实微信 V3 与仿真共用同一套逻辑，只切换 `base-url`、密钥与回调处理方式，不写第二套支付业务代码。`projectToken` 只在开户或轮换时下发一次，丢失只能联系管理员轮换。
- 使用官方 SDK 时 `wechatpay-java` 版本不低于 `0.2.15` 并用 `RSAPublicKeyConfig` 初始化；自研 HTTP 客户端按 V3 协议签名并在请求头携带 `Wechatpay-Serial: <商户公钥 ID>`，否则仿真网关返回 400。
- 小程序端 `wx.requestPayment` 与 APP 端微信支付 SDK 调起都用适配层包装，开发模式可模拟成功、取消、失败三种返回；仿真服务只替代服务端下单与回调，不改变端上真实拉起逻辑。
- 测试用例统一模式：配置规则 → 下单 → 调控制面推进支付 → 校验订单、支付流水与消息；规则在单据创建时快照，用例应在创建订单或退款前设置好规则；每个用例使用本项目的独立 `out_trade_no` 前缀。`/__sim/reset` 仅用于本地或独占测试环境，共享实例上慎用，因为它会清掉该项目已有历史记录但不会写进业务库。
- `notify_url` 要从仿真容器视角可达：同机宿主机用 `host.docker.internal`，同 Docker 网络用服务名，跨机用内网 IP；目标必须处于允许 CIDR/主机白名单与端口白名单内，且直接返回 200/204，不做 3xx 重定向。生产微信要求 `notify_url` 为 HTTPS，仿真网关为内网联调允许 `http://` 且不做 TLS 校验，这是有意保留的适配差异。

## 12. 风险与边界

- 仿真正确性取决于实现是否严格对照官方文档；缓解手段是用官方 SDK 做契约测试、用官方文档样例做密码学测试，并把每个端点的字段与错误码对照表作为 M0 交付物。仿真服务仍不能保证 100% 复刻微信行为，上线前必须经过甲方真实商户号的小额真单联调。
- 官方 SDK 的域名是内置枚举，接入改造有一定学习成本；文档必须给出可直接复制的适配代码。
- SQLite 为单写入者，短事务加 WAL 与 `busy_timeout` 足以覆盖单实例测试流量；若实测在两个以上项目高并发推进时出现持续 `SQLITE_BUSY`，或需要多副本运行，再迁移 MySQL 容器。仓储层保持标准 SQL 以控制迁移成本。
- 历史不自动清理，数据库会持续增长，需要卷监控、磁盘告警与定期在线备份；容器删除或 `docker compose down -v` 会丢卷，部署时必须使用独立命名卷并禁止带 `-v` 重建。
- 回调重试节奏、`Request-ID` 格式、部分提示文案为近似实现，不作为验收真微信行为的依据。
- 有意保留的适配差异：仿真网关允许内网 `http://` 回调地址（真实微信要求 HTTPS）、在公钥模式强制校验请求 `Wechatpay-Serial`、对时间戳窗口内重复的 nonce 返回 401（真实微信不保证拒绝重放请求），这些仅用于本地/内网测试，接入方不得据此判断生产能力。
- 控制面可强制改单，管理员令牌和项目令牌能限制误操作但不能防内网恶意使用；端口只做内网或本机映射，严禁公网暴露，同端口部署时反向代理必须屏蔽 `/__sim`，管理令牌与项目令牌不写入仓库或镜像。

## 13. 待决事项

开工前确认以下四项，默认建议已写在括号内：

1. 实现语言（建议 Java 17 + Spring Boot 3；若团队更熟 Go，可改 Go，协议面与控制面设计不变）。
2. 首版是否需要平台证书模式（建议放进 M2，M1a/M1b 先跑公钥模式）。
3. 是否需要管理页面（建议 M3 再做，M1b 用控制面 REST 与 curl 脚本即可）。
4. 容器端口暴露范围（最终为单 Docker 实例；建议只对需要接入的内网网段或本机映射，并使用项目令牌与回调白名单，不做公网映射）。

## 14. 参考资料

- 微信支付 APIv3 接口规则、签名生成与验证、证书和回调报文解密、微信支付公钥验签：`https://pay.weixin.qq.com/doc/v3/merchant/` 相关章节
- 官方 Java SDK：`https://github.com/wechatpay-apiv3/wechatpay-java`
- 官方 JSAPI/小程序接入准备：`https://pay.weixin.qq.com/doc/v3/merchant/4015459512`
- 支付宝沙箱支持产品范围：`https://opendocs.alipay.com/common/097jyi`
- 开源对照：`https://github.com/env107/pay-sandbox`、`https://github.com/MUedsa/wechat-mch-mock`、`https://github.com/oolon-io/simu-server`、`https://github.com/MsNan/uniapp-wx-lab`、`https://github.com/pt21014/taizan-saas`
