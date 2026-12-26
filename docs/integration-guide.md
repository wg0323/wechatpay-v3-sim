# 新项目接入微信支付仿真网关指南

本文面向第一次接入 `wechatpay-v3-sim` 的业务项目开发者：读完可以完成开户、客户端配置、回调接收、手工联调与自动化测试，并了解哪些行为与真实微信不同。

## 1. 先理解适用边界

仿真网关只替代**服务端**的微信支付 APIv3 与异步通知：

- 可以本地或内网跑通下单、查单、关单、退款、查退款、支付回调、退款回调、签名验签与解密。
- 不承载真实资金，也不签发能被真实客户端拉起的 `prepay_id`。
- 小程序 `wx.requestPayment`、APP 微信 SDK 调起支付在开发环境必须由业务前端做**适配层 stub**（模拟成功、取消、失败三种返回）；真实拉起与小额真单联调仍需甲方真实商户号。
- 仅在 dev/test 配置启用，生产配置不得出现仿真地址与仿真密钥。

## 2. 接入总流程

1. 启动仿真网关（本机 jar 或 Docker 单容器）。
2. 管理员为业务项目创建项目与商户，拿到项目令牌和接入包（或本地先用 `demo` 项目）。
3. 业务项目配置 SDK / HTTP 客户端与回调接收地址，dev 配置指向仿真网关。
4. 联调：设置规则 → 下单 → 控制面推进支付 → 检查业务状态与回调。
5. 端上适配层 stub 模拟支付结果，走同一套后端确认逻辑。

## 3. 启动网关与开户

### 启动

```powershell
# 本机启动：需先设置管理员令牌，否则管理员接口返回 503
$env:SIM_ADMIN_TOKEN="dev-admin-token"
java -jar target/wechatpay-v3-sim-0.1.0.jar

# 本机验证存活
curl http://127.0.0.1:18080/__sim/health
```

Docker 部署见仓库根 `README.md`。业务回调在宿主机上时，容器内用 `host.docker.internal`；回调端口不是 80/443/8080 时，必须通过 `sim.notify.allowed-ports` 显式加白（例如 `--sim.notify.allowed-ports=80,443,8080,19090`）。

### 创建项目与商户（管理员接口）

```bash
# 1. 创建项目，响应中的 projectToken 只返回这一次，请保存
curl -X POST http://127.0.0.1:18080/__sim/admin/projects \
  -H "Authorization: Bearer dev-admin-token" -H "Content-Type: application/json" \
  -d '{"projectKey":"order-center"}'
# => 201 {"projectKey":"order-center","projectToken":"sim_...","projectId":"..."}

# 2. 为项目登记商户（appId 与 mchId 按业务实际填写；mchId 全局唯一）
curl -X POST http://127.0.0.1:18080/__sim/admin/projects/order-center/merchants \
  -H "Authorization: Bearer dev-admin-token" -H "Content-Type: application/json" \
  -d '{"appId":"wx0000000000000101","mchId":"1900000101"}'
# => 201 返回 appId、mchId、merchantSerialNo、wechatpayPublicKeyId、apiV3Key
#        与 merchantPrivateKey / merchantPublicKey / wechatpayPublicKey 三段 PEM

# 3. 令牌轮换（旧令牌立即失效）
curl -X POST http://127.0.0.1:18080/__sim/admin/projects/order-center/token \
  -H "Authorization: Bearer dev-admin-token"

# 4. 随时重新读取当前项目接入包（不含 projectToken）
curl http://127.0.0.1:18080/__sim/fixtures \
  -H "X-Sim-Project: order-center" -H "X-Sim-Token: <projectToken>"
```

每个商户号自动生成独立的商户密钥对、平台密钥对、`PUB_KEY_ID_...` 公钥 ID 与 32 字节 APIv3 密钥；`demo` 项目使用仓库 `fixtures/dev/` 中的固定测试密钥（`projectKey=demo`，`projectToken=sim_demo_token_7f3c9a2e5b1d4c60`）。多个项目禁止共用 `demo` 商户。

### 把接入包落成配置

从 `/__sim/fixtures` 或开户响应中取出值，保存到业务项目的本地开发配置文件（例如 `application-dev.yml`，不要提交真实密钥，仿真密钥也建议放本地）：

| 接入包字段 | 业务配置含义 |
| ---- | ---- |
| `appId` / `mchId` | 调用协议接口时的 `appid` / `mchid` |
| `merchantSerialNo` | 请求头 `Authorization` 中的 `serial_no`，SDK 的 `merchantSerialNumber` |
| `wechatpayPublicKeyId` | 请求头 `Wechatpay-Serial`，SDK 的 `publicKeyId`；验签回调时也要用 |
| `apiV3Key` | 回调解密密钥，SDK 的 `apiV3Key` |
| `merchantPrivateKey` | 业务项目签请求用的商户私钥 PEM |
| `merchantPublicKey` | 仿真网关验请求签名用（业务项目一般不需要） |
| `wechatpayPublicKey` | 业务项目验证应答与回调签名用 |
| `base-url` | 仿真网关地址，本机为 `http://127.0.0.1:18080` |

## 4. 业务项目配置示例

### 依赖

官方 Java SDK 必须使用 `0.2.15` 及以上版本，公钥模式使用 `RSAPublicKeyConfig` 初始化：

```xml
<dependency>
    <groupId>com.github.wechatpay-apiv3</groupId>
    <artifactId>wechatpay-java</artifactId>
    <version>0.2.17</version>
</dependency>
```

### 配置属性

```yaml
wxpay:
  base-url: http://127.0.0.1:18080      # 生产环境换成官方域名并移除仿真专用配置
  appid: wx0000000000000101
  mchid: "1900000101"
  merchant-serial-no: 9F1C2A3B4C5D6E7F8091A2B3C4D5E6F708192A3B
  wechatpay-public-key-id: PUB_KEY_ID_00000000000000000000000000000001
  api-v3-key: 0123456789abcdef0123456789abcdef
  merchant-private-key-path: file:/path/to/merchant_private_key.pem
  wechatpay-public-key-path: file:/path/to/wechatpay_public_key.pem
  notify-url: http://127.0.0.1:19090/pay/wechat/notify
  refund-notify-url: http://127.0.0.1:19090/pay/wechat/refund-notify
```

### SDK 客户端（域名改写）

`wechatpay-java` 的 `HostName` 是官方域名枚举，通过自定义 OkHttpClient 把请求改写到仿真网关即可；V3 签名串只含路径与查询串，不含域名，改写不影响签名与应答验签：

```java
@Configuration
public class WxPayClientConfig {

    @Bean
    public RSAPublicKeyConfig wxPayConfig(WxPayProperties props) {
        return new RSAPublicKeyConfig.Builder()
                .merchantId(props.getMchid())
                .privateKeyFromPath(props.getMerchantPrivateKeyPath())
                .merchantSerialNumber(props.getMerchantSerialNo())
                .publicKeyFromPath(props.getWechatpayPublicKeyPath())
                .publicKeyId(props.getWechatpayPublicKeyId())
                .apiV3Key(props.getApiV3Key())
                .build();
    }

    @Bean
    public HttpClient wxPayHttpClient(RSAPublicKeyConfig config, WxPayProperties props) {
        HttpUrl base = HttpUrl.parse(props.getBaseUrl());
        OkHttpClient okHttpClient = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    HttpUrl original = chain.request().url();
                    HttpUrl target = base.newBuilder()
                            .encodedPath(original.encodedPath())
                            .encodedQuery(original.encodedQuery())
                            .build();
                    return chain.proceed(chain.request().newBuilder().url(target).build());
                })
                .build();
        return new DefaultHttpClientBuilder().config(config).okHttpClient(okHttpClient).build();
    }

    @Bean
    public JsapiService jsapiService(RSAPublicKeyConfig config, HttpClient httpClient) {
        return new JsapiService.Builder().config(config).httpClient(httpClient).build();
    }

    @Bean
    public AppService appService(RSAPublicKeyConfig config, HttpClient httpClient) {
        return new AppService.Builder().config(config).httpClient(httpClient).build();
    }

    @Bean
    public RefundService refundService(RSAPublicKeyConfig config, HttpClient httpClient) {
        return new RefundService.Builder().config(config).httpClient(httpClient).build();
    }
}
```

生产环境将 `base-url` 改回 `https://api.mch.weixin.qq.com` 时不要再走该拦截器；业务代码保留 `PayGateway` 抽象，只切换 base-url、密钥与回调配置，不写第二套支付业务代码。

### 自研 HTTP 客户端要点

- 请求头：`Authorization: WECHATPAY2-SHA256-RSA2048 mchid="...",nonce_str="...",signature="...",timestamp="...",serial_no="..."`，并携带 `Wechatpay-Serial: <wechatpayPublicKeyId>`、`Accept: application/json`、`Content-Type: application/json`。
- 签名串：`HTTP方法\nURL路径与查询串\n时间戳\n随机串\n请求体\n`，用商户私钥做 SHA256withRSA 后 Base64；时间戳偏差不超过 300 秒，同一 nonce 不要重复使用。
- 应答：校验 `Wechatpay-Timestamp`、`Wechatpay-Nonce`、`Wechatpay-Signature`、`Wechatpay-Serial` 与原始响应体组成的签名串；关闭（204）与错误响应也带签名头。
- 回调：用 `Wechatpay-Serial` 找到平台公钥验签，再用 APIv3 密钥按 `AEAD_AES_256_GCM` 解密 `resource`（`associated_data` 支付为 `transaction`、退款为 `refund`），`ciphertext` 为密文+16 字节 tag 的 Base64。

### 回调接收端

```java
@Bean
public NotificationParser notificationParser(WxPayProperties props) {
    NotificationConfig config = new RSAPublicKeyNotificationConfig.Builder()
            .publicKeyFromPath(props.getWechatpayPublicKeyPath())
            .publicKeyId(props.getWechatpayPublicKeyId())
            .apiV3Key(props.getApiV3Key())
            .build();
    return new NotificationParser(config);
}
```

```java
@RestController
@RequestMapping("/pay/wechat")
@RequiredArgsConstructor
public class WxPayNotifyController {

    private final NotificationParser notificationParser;
    private final PayOrderService payOrderService;
    private final ObjectMapper objectMapper;

    @PostMapping("/notify")
    public ResponseEntity<Map<String, String>> payNotify(
            @RequestHeader("Wechatpay-Serial") String serial,
            @RequestHeader("Wechatpay-Timestamp") String timestamp,
            @RequestHeader("Wechatpay-Nonce") String nonce,
            @RequestHeader("Wechatpay-Signature") String signature,
            @RequestHeader("Wechatpay-Signature-Type") String signType,
            @RequestBody String body) throws Exception {
        RequestParam param = new RequestParam.Builder()
                .serialNumber(serial).timestamp(timestamp).nonce(nonce)
                .signature(signature).signType(signType).body(body).build();
        String eventType = objectMapper.readTree(body).path("event_type").asText();
        if (eventType.startsWith("TRANSACTION.")) {
            Transaction tx = notificationParser.parse(param, Transaction.class);
            if (tx.getTradeState() == Transaction.TradeStateEnum.SUCCESS) {
                payOrderService.handlePaid(tx);
            }
        } else if (eventType.startsWith("REFUND.")) {
            RefundNotification refund = notificationParser.parse(param, RefundNotification.class);
            payOrderService.handleRefund(refund);
        }
        return ResponseEntity.ok(Map.of("code", "SUCCESS", "message", "成功"));
    }
}
```

回调处理要求：

- 验签解密成功后再处理业务；按 `out_trade_no` / `out_refund_no` 做幂等，已处理过的通知直接返回成功。
- 返回 HTTP 200 或 204 视为投递成功并停止重试；返回 4xx/5xx、超时或 3xx 都会按规则重试。不要做 3xx 重定向。
- 业务侧回调地址必须在仿真网关白名单内：本机 jar 常用 `http://127.0.0.1:19090/...`；Docker 内用 `host.docker.internal`。端口不在 `80,443,8080` 时必须加入 `sim.notify.allowed-ports`；主机名不在允许 CIDR 内时加入 `sim.notify.allow-hosts`。
- 支付通知与退款通知建议分成两个接口（或按 `event_type` 分支选择解析模型）；`event_type` 仅用于选模型，不能跳过验签。
- 回调重试每次都会重新生成时间戳、随机串和签名，重复通知复用通知 `id`；5 分钟时间戳校验不会拦截重试。

### 小程序 / APP 端适配层

开发模式不要拿仿真 `prepay_id` 调真实 `wx.requestPayment` 或 APP 微信 SDK，在端上封装支付适配层：

- 开发模式调用业务后端下单接口拿到 `prepay_id` 后，直接弹出“模拟支付成功 / 取消 / 失败”操作，按选择调用业务后端自己的支付确认接口或由测试脚本调用控制面推进。
- 真实环境同一适配层改调 `wx.requestPayment` / APP 微信 SDK，业务后端只切换支付网关配置。
- 后端仍需支持“主动查单补偿”：回调丢失时（规则 `notify.drop=true`）能通过查单接口确认支付结果。

## 5. 手工联调示例

以业务项目在 `http://127.0.0.1:19090`，使用项目 `order-center`、商户号 `1900000101` 为例：

```bash
# 1. 配置规则：前缀 ORD_ 下单后不自动支付，也不发通知；回调地址端口 19090 需在网关 allowed-ports 中
curl -X PUT http://127.0.0.1:18080/__sim/rules \
  -H "Content-Type: application/json" \
  -H "X-Sim-Project: order-center" -H "X-Sim-Token: <projectToken>" \
  -d '{"mchId":"1900000101","prefix":"ORD_","autoPay":"manual","notify":{"drop":true}}'

# 2. 业务系统调用自己的下单接口（内部通过 SDK 调仿真网关）
curl -X POST http://127.0.0.1:19090/api/orders \
  -H "Content-Type: application/json" -d '{"orderNo":"ORD_1001","amount":100}'

# 3. 模拟用户支付成功：控制面推进订单，触发回调
curl -X POST http://127.0.0.1:18080/__sim/orders/ORD_1001/pay \
  -H "X-Sim-Project: order-center" -H "X-Sim-Token: <projectToken>"

# 4. 查看订单与回调记录
curl "http://127.0.0.1:18080/__sim/orders/ORD_1001" \
  -H "X-Sim-Project: order-center" -H "X-Sim-Token: <projectToken>"
curl "http://127.0.0.1:18080/__sim/callbacks?outTradeNo=ORD_1001" \
  -H "X-Sim-Project: order-center" -H "X-Sim-Token: <projectToken>"
```

## 6. 场景规则与测试配方

规则在下单或退款创建时匹配并快照到单据：同一项目同一商户按单号前缀最长匹配，其次默认规则（`prefix` 为空串）。规则需在创建订单或退款前设置；规则修改不影响已创建单据；人工推进接口始终可用。

| 测试场景 | 规则设置（`PUT /__sim/rules` 的 body 片段） | 操作与断言 |
| ---- | ---- | ---- |
| 正常支付 | `"autoPay":"immediate"` | 下单后轮询订单变 `SUCCESS`，业务收到支付回调并幂等入账 |
| 延迟到账 | `"autoPay":"immediate","payDelayMs":2000` | 下单先返回 `prepay_id`，约 2 秒后才 `SUCCESS` 并回调 |
| 手动支付 | `"autoPay":"manual"`（默认） | 调 `POST /__sim/orders/{单号}/pay` 后变 `SUCCESS`，再触发回调 |
| 下单后超时关单 | `"closeAfterMs":1500` | 不支付时约 1.5 秒后订单自动 `CLOSED` |
| 查单补偿 | `"autoPay":"immediate","notify":{"drop":true}` | 收不到回调，业务定时查单得到 `SUCCESS` |
| 回调失败重试 | `"notify":{"maxAttempts":4}` | 回调接口前两次返回 500，观察控制面 `attempts` 记录 500/500/200 后成功 |
| 重复通知 | `"notify":{"duplicateTimes":2}` | 首次成功后共收到 3 次通知，通知 `id` 相同，业务靠幂等去重 |
| 验签失败 | `"notify":{"tamper":"signature"}` | 回调签名被破坏，消费端 `NotificationParser` 抛 `ValidationException` |
| 报文被改 | `"notify":{"tamper":"body"}` | 回调体被追加字符但未重签，验签失败 |
| 金额不符 | `"notify":{"tamper":"amount"}` | 签名有效但解密后金额比订单多 1 分，消费端金额校验必须拦截 |
| 退款处理中 | `"refundDefaultStatus":"PROCESSING"`（默认） | 申请退款返回 `PROCESSING`，再调 `POST /__sim/refunds/{退款单号}/finish` 指定终态并触发退款通知 |
| 退款直接成功/异常 | `"refundDefaultStatus":"SUCCESS"` 或 `"ABNORMAL"` / `"CLOSED"` | 退款申请返回即终态，并按对应 `REFUND.*` 事件触发退款通知（需传 `notify_url`） |
| 延迟通知 | `"notify":{"delayMs":1000}` | 下单后延迟 1 秒才投递回调 |

规则示例：

```bash
curl -X PUT http://127.0.0.1:18080/__sim/rules \
  -H "Content-Type: application/json" \
  -H "X-Sim-Project: order-center" -H "X-Sim-Token: <projectToken>" \
  -d '{"mchId":"1900000101","prefix":"TEST_RETRY_","autoPay":"immediate","notify":{"maxAttempts":4}}'
```

清空规则：`DELETE /__sim/rules`（整个项目）、`DELETE /__sim/rules?mchId=...`（该商户全部）、`DELETE /__sim/rules?mchId=...&prefix=...`（单条）。

回调重发与篡改：

```bash
# 对指定回调任务重新投递，可覆盖 tamper 并追加重复次数
curl -X POST http://127.0.0.1:18080/__sim/callbacks/<callbackId>/resend \
  -H "Content-Type: application/json" \
  -H "X-Sim-Project: order-center" -H "X-Sim-Token: <projectToken>" \
  -d '{"tamper":"body","duplicateTimes":1}'
```

`callbackId` 来自 `GET /__sim/callbacks?outTradeNo=...` 返回的 `tasks[].callbackId`。

## 7. 自动化测试写法

- 测试用例先为独立前缀设置规则，再创建订单/退款，最后用控制面推进；不要依赖事后改规则影响已创建单据。
- 每个用例使用本项目的独立 `out_trade_no` 前缀（不超过 32 字符）；共享实例上优先用前缀隔离，不要依赖 `/__sim/reset`，它会清掉当前项目全部交易、退款、回调与规则（保留项目、商户与密钥，并写入审计）。
- 回调验签断言直接使用官方 `NotificationParser`，能同时验证协议兼容性与密钥配置。
- 回调到达是异步的：轮询等待目标回调（带超时上限），或先轮询控制面 `GET /__sim/callbacks?outTradeNo=` 的任务状态再断言业务库。
- 同一项目登记多个商户时，控制面按单号查询/推进可传 `mchId` 参数；相同单号命中多商户未指定 `mchId` 会返回 409 `AMBIGUOUS_ORDER`。
- 退款不传 `notify_url` 不会产生退款通知任务；`amount.currency` 省略时按 `CNY` 处理。
- 测试结束不需要手工清理数据；本地可用独立临时数据库（`--sim.storage.db-path=/tmp/wechatpay-sim-test.db`）保证每次从干净状态开始。

JUnit 断言思路示例（伪代码结构，按业务测试框架替换 HTTP 客户端）：

```java
String outTradeNo = "IT_PAY_" + System.nanoTime();
putRule("IT_PAY_", Map.of("autoPay", "manual"));
// 调业务下单接口，拿到 prepayId
controlClient.post("/__sim/orders/" + outTradeNo + "/pay");   // 模拟支付成功
awaitUntil(() -> "SUCCESS".equals(controlClient.order(outTradeNo).get("tradeState")));
awaitUntil(() -> notifyProbe.received("ORDER_PAID", outTradeNo));
assertThat(orderRepository.findByNo(outTradeNo).getStatus()).isEqualTo(OrderStatus.PAID);
```

## 8. 控制面接口速查

认证头：项目接口 `X-Sim-Project` + `X-Sim-Token`；管理员接口 `Authorization: Bearer ${SIM_ADMIN_TOKEN}`；未知或错误令牌返回 401，跨项目访问返回 404。

| 方法与路径 | 说明 |
| ---- | ---- |
| `GET /__sim/health` | 无需令牌，返回版本、密钥模式、项目数 |
| `POST /__sim/admin/projects` | 创建项目，body `{"projectKey":"..."}`，返回一次性 `projectToken` |
| `POST /__sim/admin/projects/{projectKey}/token` | 轮换项目令牌 |
| `POST /__sim/admin/projects/{projectKey}/merchants` | 登记商户，body `{"appId":"...","mchId":"..."}` |
| `GET /__sim/fixtures` | 当前项目商户接入包（参数与 PEM，不含 token） |
| `GET /__sim/orders`、`GET /__sim/orders/{outTradeNo}?mchId=` | 当前项目订单列表/详情（详情含回调任务与尝试） |
| `POST /__sim/orders/{outTradeNo}/pay\|close\|fail?mchId=` | 推进支付成功 / 关闭未支付订单 / 仅记录失败审计 |
| `GET /__sim/refunds`、`POST /__sim/refunds/{outRefundNo}/finish?mchId=` | 退款列表；body `{"status":"SUCCESS\|ABNORMAL\|CLOSED"}`，仅 `PROCESSING` 可结束 |
| `GET /__sim/callbacks?outTradeNo=` | 回调任务与每次投递尝试明细 |
| `POST /__sim/callbacks/{callbackId}/resend` | 重发/重复/篡改通知，body 可选 `{"tamper":"none\|signature\|body\|amount","duplicateTimes":0}` |
| `PUT /__sim/rules`、`DELETE /__sim/rules` | 设置/清理场景规则 |
| `POST /__sim/reset` | 清空当前项目交易、退款、回调与规则，写审计 |

规则字段：`mchId`、`prefix`、`autoPay`（`manual`/`immediate`/`never`）、`payDelayMs`、`closeAfterMs`、`refundDefaultStatus`（`PROCESSING`/`SUCCESS`/`ABNORMAL`/`CLOSED`）、`notify.delayMs`、`notify.maxAttempts`（0 表示使用全局值）、`notify.duplicateTimes`、`notify.drop`、`notify.tamper`（`none`/`signature`/`body`/`amount`）。

## 9. 协议面行为与常见错误码

协议端点为标准 APIv3 路径：`/v3/pay/transactions/jsapi`、`/v3/pay/transactions/app`、`/v3/pay/transactions/out-trade-no/{out_trade_no}`、`/v3/pay/transactions/id/{transaction_id}`、`/v3/pay/transactions/out-trade-no/{out_trade_no}/close`、`/v3/refund/domestic/refunds`、`/v3/refund/domestic/refunds/{out_refund_no}`。

| 场景 | HTTP / 错误码 |
| ---- | ---- |
| Authorization 缺失、签名失败、时间戳偏差超 300 秒、nonce 重放、商户序列号不匹配 | 401 `SIGN_ERROR` |
| `Wechatpay-Serial` 缺失或不等于商户公钥 ID | 400 `PARAM_ERROR` |
| 字段缺失/非法、金额非正整数、币种非 CNY | 400 `PARAM_ERROR` |
| `appid` 与 `mchid` 不匹配 | 400 `APPID_MCHID_NOT_MATCH` |
| 同 `out_trade_no` 重复下单但参数不同 | 400 `OUT_TRADE_NO_USED` |
| 已支付订单重复下单或关单 | 400 `ORDERPAID` |
| 已关闭订单重复下单或关单 | 400 `ORDER_CLOSED` |
| 查单/关单的订单不存在 | 404 `ORDER_NOT_EXIST` |
| 退款原订单不存在、查退款单不存在 | 404 `RESOURCE_NOT_EXISTS` |
| 退款订单未支付、累计退款超可退金额、同退款单号参数不一致 | 400 `INVALID_REQUEST` |
| 退款 `amount.total` 与原订单不一致 | 400 `PARAM_ERROR` |
| 未知路径 / 不支持的方法 | 404 / 405 `INVALID_REQUEST` |

同一 `out_trade_no` 同参数重复下单会幂等返回原 `prepay_id`；同一 `out_refund_no` 同参数重复提交返回原退款单。未支付或已关闭订单的查单结果不返回 `payer_total`。

## 10. 排障要点

- **401 `SIGN_ERROR`**：确认时间戳在 300 秒内、同一 nonce 不复用、签名串使用原始路径与查询串及原始请求体字节；SDK 客户端确认使用 `RSAPublicKeyConfig`。
- **400 `PARAM_ERROR` 提示 `Wechatpay-Serial`**：使用接入包里的 `wechatpayPublicKeyId`，不要填平台证书序列号或商户证书序列号。
- **回调一直失败/被拒绝**：查 `GET /__sim/callbacks?outTradeNo=` 的 `attempts[].errorMessage`。端口未加白、`notify_url` 含 3xx、公网地址、userinfo 都会拒绝；容器访问宿主机用 `host.docker.internal`。
- **消费端验签失败**：检查 `wechatpayPublicKey.pem` 与 `wechatpayPublicKeyId` 是否属于同一个商户；规则 `tamper` 不为 `none` 时验签失败是预期结果。
- **管理接口 503**：未设置 `SIM_ADMIN_TOKEN`。
- **业务端到端跑通但端上不能拉起支付**：属预期，仿真网关不签发真实可支付 `prepay_id`，开发环境使用端上适配层 stub。

## 11. 当前限制

- 仅实现公钥模式；平台证书模式与 `GET /v3/certificates` 未实现。
- 仅实现 JSAPI、APP 支付与退款相关端点；Native/H5/付款码未实现。
- 下单 `time_expire`、退款 `funds_account`、`goods_detail` 等字段不参与校验或状态变化；回调重试节奏与 `Request-ID` 格式为近似实现。
- 回调地址允许内网 `http://`，不校验证书链中的自签 HTTPS；仅用于本地与内网测试。
- 最终上线必须切换到真实商户号完成小额真单联调。
