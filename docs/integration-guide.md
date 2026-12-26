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

Docker 部署见仓库根 `README.md`。容器场景要分别确认两个地址：

- `base-url` 从**业务后端**视角填写：后端在宿主机时用 `http://127.0.0.1:18080`（compose 已把容器端口映射到宿主机回环 `127.0.0.1`）；业务后端也在容器内时改用仿真服务名或同一 Docker 网络内的可达地址，不能填 `127.0.0.1`。同理，compose 只把 18080 映射到宿主机回环，其他容器不能通过宿主机回环访问，需走同一 Docker 网络或调整端口绑定。
- `notify_url` 从**仿真容器**视角填写：业务后端在宿主机时用 `host.docker.internal`；后端也在同一 Docker 网络时用后端服务名，并保证解析出的地址命中 `sim.notify.allowed-cidrs` 或 `sim.notify.allow-hosts`。
- Linux 上 `host.docker.internal` 不会自动注入，需要在仿真容器加 `extra_hosts: ["host.docker.internal:host-gateway"]`（Windows Docker Desktop 通常开箱可用）。
- 回调端口默认只放行 `80,443,8080`，其他端口必须通过 `sim.notify.allowed-ports` 显式加白，例如启动参数 `--sim.notify.allowed-ports=80,443,8080,19090`，或在 compose 的 `command` 中追加同一参数。
- 控制面 `/__sim/**` 与协议面同端口：容器只应对本机/内网暴露，反向代理必须屏蔽 `/__sim`（或只暴露 `/v3`），不要直接发布到公网。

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

创建约束与令牌安全：

- `projectKey` 仅允许 `[A-Za-z0-9_-]` 且长度 2~32，全局唯一，重复创建返回 409。
- `appId` 仅允许 `[A-Za-z0-9_-]` 且长度 4~64；`mchId` 仅允许字母数字且长度 6~32，全局唯一。
- `projectToken` 只在创建或轮换响应中返回一次，必须保存在业务后端配置里，禁止下发到小程序、H5 或客户端；轮换后旧令牌立即失效。
- 管理员令牌 `SIM_ADMIN_TOKEN` 未配置时 `/__sim/admin/**` 返回 503；生产/共享测试实例不要留空或使用弱口令。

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
| `base-url` | 业务后端视角访问仿真网关的地址：同宿主机为 `http://127.0.0.1:18080`，业务后端也在 Docker 内时用仿真服务名或同网络可达地址 |

## 4. 业务项目配置示例

### 依赖

官方 Java SDK 必须使用 `0.2.15` 及以上版本，公钥模式使用 `RSAPublicKeyConfig` 初始化：

```xml
<dependency>
    <groupId>com.github.wechatpay-apiv3</groupId>
    <artifactId>wechatpay-java</artifactId>
    <version>0.2.17</version>
</dependency>
<!-- 业务代码直接使用 HttpUrl / OkHttpClient 时必须显式引入；wechatpay-java-core 把 okhttp 声明为 runtime scope -->
<dependency>
    <groupId>com.squareup.okhttp3</groupId>
    <artifactId>okhttp</artifactId>
    <version>4.12.0</version>
</dependency>
```

`wechatpay-java-core` 的 OkHttp、HttpClient、Gson 都是 `runtime` 依赖，只在运行时生效；只引 `wechatpay-java` 时下面的自定义 `OkHttpClient` 代码会编译失败，所以需要显式补 OkHttp（4.12.0 已实测兼容）。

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

- `base-url` 按业务后端所在环境填写：后端在宿主机用 `http://127.0.0.1:18080`，后端也在容器内用仿真服务名或同网络可达地址，不能填 `127.0.0.1`。
- `notify-url` 与 `refund-notify-url` 必须是**仿真容器视角**可达且在白名单内的地址（见第 3 节 Docker 说明）；`refund-notify-url` 可选，不传时退款不会产生退款结果回调，只能查单或到控制面查询。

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

### 预下单与退款调用要点

JSAPI 下单只返回 `prepay_id`；业务后端再按微信支付规范生成小程序 `wx.requestPayment` 参数（`timeStamp`、`nonceStr`、`package=prepay_id=...`、`signType=RSA`、`paySign`，其中 `paySign` 用商户私钥对 `appId\ntimeStamp\nnonceStr\npackage\n` 做 SHA256withRSA）。APP 下单同样只返回 `prepay_id`，业务后端还需按微信支付 APP 规范生成调起 SDK 的二次签名。这两步属于业务侧代码，仿真网关不参与。

```java
PrepayRequest request = new PrepayRequest();
request.setAppid("wx0000000000000101");
request.setMchid("1900000101");
request.setDescription("订单 ORD_1001");
request.setOutTradeNo("ORD_1001");
request.setNotifyUrl("http://127.0.0.1:19090/pay/wechat/notify");
Amount amount = new Amount();
amount.setTotal(6800);             // 单位：分
amount.setCurrency("CNY");
request.setAmount(amount);
Payer payer = new Payer();
payer.setOpenid("dev_openid_001"); // JSAPI 必填；仿真网关不调用 code2session，非空字符串均接受
request.setPayer(payer);
PrepayResponse response = jsapiService.prepay(request);
String prepayId = response.getPrepayId();
```

```java
CreateRequest request = new CreateRequest();
request.setOutTradeNo("ORD_1001");
request.setOutRefundNo("ORD_1001_RF1");
request.setReason("用户取消");
request.setNotifyUrl("http://127.0.0.1:19090/pay/wechat/refund-notify");
AmountReq amount = new AmountReq();
amount.setRefund(6800L);           // 本次退款金额，单位：分
amount.setTotal(6800L);            // 原订单金额，不是本次退款金额
amount.setCurrency("CNY");
request.setAmount(amount);
Refund refund = refundService.create(request);
```

字段约束与语义：

| 项 | 说明 |
| --- | --- |
| `payer.openid` | JSAPI 必填；APP 下单不传 `payer`。仿真不校验 openid 真实性，仅原样记录 |
| `out_trade_no` | 仿真允许 `[A-Za-z0-9_\-\|*@]{1,32}`；真实微信要求 6~32 位，接入方按 6~32 位生成 |
| `description` | 必填，1~127 字符 |
| 支付 `notify_url` | 必填，合法 `http/https` 地址；投递时再做白名单校验 |
| `amount` | 支付 `total` 为正整数分；退款 `refund` 与 `total` 都为正整数分且 `total` 必须等于原订单金额；币种仅 `CNY`，省略默认 `CNY` |
| `out_refund_no` | `[A-Za-z0-9_\-\|*@]{1,64}`，同商户下唯一；同参数重复提交幂等返回原退款单，参数不同返回 400 `INVALID_REQUEST` |
| 退款状态 | 退款默认创建为 `PROCESSING`；只有规则 `refundDefaultStatus` 直接配成终态，或后续调控制面 `finish` 才进入 `SUCCESS` / `ABNORMAL` / `CLOSED`，查单只读取当前状态。业务侧不要把 `PROCESSING` 当退款成功，应等 `REFUND.*` 回调或轮询查单确认终态 |
| 退款通知 | 仅当创建退款时传了 `notify_url`，且退款创建/变更为非 `PROCESSING` 终态时发送，事件为 `REFUND.SUCCESS` / `REFUND.ABNORMAL` / `REFUND.CLOSED` |
| 部分退款 | 同一订单可多次部分退款，累计退款金额不能超过原订单金额，超出返回 400 `INVALID_REQUEST` |
| 退款原因 | `reason` 建议不超过 80 字符（真实微信限制，仿真侧不截断） |
| `time_expire`、`funds_account`、`goods_detail` | 可传但仿真仅接收不参与状态变化；`time_expire` 不触发自动关单 |

查询接口要点：按商户单号查单必须带 `mchid` 查询参数且与签名商户号一致；返回 `trade_state`（`NOTPAY` / `SUCCESS` / `CLOSED`）、`transaction_id`、`success_time`、`amount.total` 等字段，未支付或已关闭订单不返回 `payer_total`。查退款按 `out_refund_no` 查询，返回当前 `status`。回调丢失时（规则 `notify.drop=true`）用查单结果补偿。

### 自研 HTTP 客户端要点

- 请求头：`Authorization: WECHATPAY2-SHA256-RSA2048 mchid="...",nonce_str="...",signature="...",timestamp="...",serial_no="..."`，并携带 `Wechatpay-Serial: <wechatpayPublicKeyId>`、`Accept: application/json`、`Content-Type: application/json`。
- 签名串：`HTTP方法\nURL路径与查询串\n时间戳\n随机串\n请求体\n`，用商户私钥做 SHA256withRSA 后 Base64；时间戳偏差不超过 300 秒，同一 nonce 不要重复使用。
- 应答：用 `Wechatpay-Timestamp`、`Wechatpay-Nonce` 与原始响应体拼签名串校验 `Wechatpay-Signature`，并确认 `Wechatpay-Serial` 等于配置的 `wechatpayPublicKeyId`；204 空响应与错误响应也带签名头。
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
            @RequestBody String body) {
        RequestParam param = new RequestParam.Builder()
                .serialNumber(serial).timestamp(timestamp).nonce(nonce)
                .signature(signature).signType(signType).body(body).build();
        try {
            String eventType = objectMapper.readTree(body).path("event_type").asText();
            if (eventType.startsWith("TRANSACTION.")) {
                // parse 内部先验签再解密，失败会抛 ValidationException
                Transaction tx = notificationParser.parse(param, Transaction.class);
                if (tx.getTradeState() == Transaction.TradeStateEnum.SUCCESS) {
                    payOrderService.handlePaid(tx);
                }
            } else if (eventType.startsWith("REFUND.")) {
                RefundNotification refund = notificationParser.parse(param, RefundNotification.class);
                payOrderService.handleRefund(refund);
            } else {
                return ResponseEntity.badRequest()
                        .body(Map.of("code", "FAIL", "message", "不支持的事件类型"));
            }
            return ResponseEntity.ok(Map.of("code", "SUCCESS", "message", "成功"));
        } catch (ValidationException e) {
            return ResponseEntity.status(401)
                    .body(Map.of("code", "SIGN_ERROR", "message", "验签失败"));
        } catch (Exception e) {
            return ResponseEntity.status(500)
                    .body(Map.of("code", "FAIL", "message", "处理失败"));
        }
    }
}
```

回调处理要求：

- 已识别事件必须先经 `NotificationParser.parse` 验签解密，再校验业务字段并处理；未知事件类型返回 4xx，不能直接返回 200。`event_type` 只用于选择解析模型，不能跳过验签。
- 除按 `out_trade_no` / `out_refund_no` 做幂等外，支付通知必须校验 `appid`、`mchid` 与本商户一致，`trade_state=SUCCESS`，`amount.total` 等于本地订单应付金额且订单存在；退款通知按 `out_refund_no` 找本地退款单并核对退款金额。
- 幂等实现要能承受并发重复通知：数据库唯一索引 + 事务 + 带旧状态条件的更新或等价 CAS，不要只靠“先查后插”；已处理过的通知直接返回成功。
- 只有 HTTP 200 或 204 视为投递成功并停止重试；`201/202`、4xx/5xx、超时或 3xx 都会按规则重试，且不要做 3xx 重定向。
- 单次回调超时默认 5 秒，全局默认最多 5 次、重试间隔 1s/2s/5s/10s；回调接口应快速应答，耗时业务异步处理，超时会被重试。
- 业务侧回调地址必须在仿真网关白名单内：默认允许回环与 RFC1918 内网 CIDR，默认 `allow-hosts` 仅 `host.docker.internal`，默认端口 `80,443,8080`。端口不在其中时加入 `sim.notify.allowed-ports`；主机名不在允许 CIDR 内时加入 `sim.notify.allow-hosts`（该列表是显式信任列表，命中后跳过 CIDR 校验，不要随手加入公网域名）。本机 jar 常用 `http://127.0.0.1:19090/...`，Docker 内后端在宿主机时用 `host.docker.internal`。
- 仿真网关每次重试都会重新生成时间戳、随机串和签名，不会因首次发送时间过期被拒；重复通知复用外层 `id`。
- 支付通知只发送 `TRANSACTION.SUCCESS`；退款通知仅在创建退款时传了 `notify_url`、且退款处于或进入 `SUCCESS` / `ABNORMAL` / `CLOSED` 终态时发送 `REFUND.SUCCESS` / `REFUND.ABNORMAL` / `REFUND.CLOSED`。

### 小程序 / APP 端适配层

开发模式不要拿仿真 `prepay_id` 调真实 `wx.requestPayment` 或 APP 微信 SDK，在端上封装支付适配层：

- 推荐由业务后端提供一个仅 dev profile 的支付确认接口（例如 `POST /api/dev/pay/success`）：前端选择“模拟成功”后调用它，后端持有 `projectToken` 调用仿真控制面 `POST /__sim/orders/{outTradeNo}/pay`，等待真实回调入账后返回最新订单状态。`projectToken` 与 `SIM_ADMIN_TOKEN` 绝不能下发到小程序或前端。
- 也可以用规则 `autoPay=immediate` 让下单后自动支付、前端轮询订单状态，但会跳过“模拟取消/失败”分支；按测试目标选择。
- 真实环境同一适配层改调 `wx.requestPayment` / APP 微信 SDK（调起参数由业务后端用商户私钥签发），支付成功后轮询业务订单状态等待异步回调，不要假设调用返回时订单已入账。
- 后端仍需支持“主动查单补偿”：回调丢失时（规则 `notify.drop=true`）能通过查单接口确认支付结果。

## 5. 手工联调示例

以业务项目在 `http://127.0.0.1:19090`，使用项目 `order-center`、商户号 `1900000101` 为例：

```bash
# 1. 配置规则：前缀 ORD_ 下单后不自动支付，正常发送回调；回调地址端口 19090 需在网关 allowed-ports 中
curl -X PUT http://127.0.0.1:18080/__sim/rules \
  -H "Content-Type: application/json" \
  -H "X-Sim-Project: order-center" -H "X-Sim-Token: <projectToken>" \
  -d '{"mchId":"1900000101","prefix":"ORD_","autoPay":"manual"}'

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

若要验证回调丢失后的查单补偿，把规则改为 `"notify":{"drop":true}`：控制面推进后订单在仿真侧仍为 `SUCCESS`，但不会创建回调任务（`/__sim/callbacks` 的 `tasks` 为空），业务只能通过查单接口确认支付结果。

## 6. 场景规则与测试配方

规则在预下单（`/v3/pay/...`）或退款创建（`/v3/refund/domestic/refunds`）时匹配并快照到单据：同一项目同一商户按交易单号前缀最长匹配，其次默认规则（`prefix` 为空串）。规则必须在调用预下单/退款接口**之前**设置（业务库建单不会触发规则匹配，用户点击支付才预下单时也要在预下单前设好）；规则修改不影响已创建单据；人工推进接口始终可用。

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
| 退款处理中 | `"refundDefaultStatus":"PROCESSING"`（默认） | 申请退款返回 `PROCESSING`，再调 `POST /__sim/refunds/{退款单号}/finish` 指定终态；创建退款时传了 `notify_url` 才触发退款通知 |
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

- 测试用例先为独立前缀设置规则，再调用预下单/退款接口，最后用控制面推进；不要依赖事后改规则影响已创建单据。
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
| JSAPI 缺少 `payer.openid`、`description` 缺失或超 127 字符、`notify_url` 缺失或非法、`out_trade_no` / `out_refund_no` 格式非法 | 400 `PARAM_ERROR` |
| 字段缺失/非法、金额非正整数、币种非 CNY | 400 `PARAM_ERROR` |
| 查单缺少 `mchid` 或与签名商户号不一致；关单 body 的 `mchid` 与签名商户号不一致 | 400 `PARAM_ERROR` |
| `appid` 与 `mchid` 不匹配 | 400 `APPID_MCHID_NOT_MATCH` |
| 同 `out_trade_no` 重复下单但参数不同 | 400 `OUT_TRADE_NO_USED` |
| 已支付订单重复下单或关单 | 400 `ORDERPAID` |
| 已关闭订单重复下单或关单 | 400 `ORDER_CLOSED` |
| 查单/关单的订单不存在 | 404 `ORDER_NOT_EXIST` |
| 退款原订单不存在、查退款单不存在 | 404 `RESOURCE_NOT_EXISTS` |
| 退款订单未支付、累计退款超可退金额、同退款单号参数不一致 | 400 `INVALID_REQUEST` |
| 退款 `amount.total` 与原订单不一致 | 400 `PARAM_ERROR` |
| 未知路径 / 不支持的方法 | 404 / 405 `INVALID_REQUEST` |

协议面错误响应体格式为 `{"code":"...","message":"...","detail":...}`（`detail` 可选），同样带应答签名头。同一 `out_trade_no` 同参数重复下单会幂等返回原 `prepay_id`；同一 `out_refund_no` 同参数重复提交返回原退款单。未支付或已关闭订单的查单结果不返回 `payer_total`。支付通知只发送 `TRANSACTION.SUCCESS`，支付失败/关单不产生通知。

## 10. 排障要点

- **401 `SIGN_ERROR`**：确认时间戳在 300 秒内、同一 nonce 不复用、签名串使用原始路径与查询串及原始请求体字节；SDK 客户端确认使用 `RSAPublicKeyConfig`。
- **400 `PARAM_ERROR` 提示 `Wechatpay-Serial`**：使用接入包里的 `wechatpayPublicKeyId`，不要填平台证书序列号或商户证书序列号。
- **回调一直失败/被拒绝**：查 `GET /__sim/callbacks?outTradeNo=` 的 `attempts[].httpStatus` 与 `attempts[].errorMessage`。只有 200/204 算成功，`201/202` 也会重试；端口未加白、`notify_url` 含 3xx、公网地址、userinfo 都会拒绝；容器访问宿主机用 `host.docker.internal`。
- **Docker 容器下回调收不到**：`base-url` 是业务后端访问仿真网关的地址，`notify_url` 是仿真容器访问业务后端的地址，二者不能都填 `127.0.0.1`；容器调用宿主机后端用 `host.docker.internal`（Linux 需 `extra_hosts`），同网络容器用服务名；端口不在 `80,443,8080` 时加 `sim.notify.allowed-ports`。
- **消费端验签失败**：检查 `wechatpayPublicKey.pem` 与 `wechatpayPublicKeyId` 是否属于同一个商户；规则 `tamper` 不为 `none` 时验签失败是预期结果。
- **业务代码编译找不到 `okhttp3`**：官方 `wechatpay-java-core` 把 OkHttp 声明为 runtime 依赖，需在业务项目显式引入 `com.squareup.okhttp3:okhttp`（4.12.0 已实测）。
- **退款接口返回成功但状态是 `PROCESSING`**：这是受理成功，不是退款成功；需等待 `REFUND.*` 回调（创建退款时须传 `notify_url`）或查单确认终态。
- **管理接口 503**：未设置 `SIM_ADMIN_TOKEN`。
- **业务端到端跑通但端上不能拉起支付**：属预期，仿真网关不签发真实可支付 `prepay_id`，开发环境使用端上适配层 stub。

## 11. 当前限制

- 仅实现公钥模式；平台证书模式与 `GET /v3/certificates` 未实现。
- 仅实现 JSAPI、APP 支付与退款相关端点；Native/H5/付款码未实现。
- 下单 `time_expire`、退款 `funds_account`、`goods_detail` 等字段不参与校验或状态变化；回调重试节奏与 `Request-ID` 格式为近似实现。
- 支付通知只发送 `TRANSACTION.SUCCESS`，支付失败/关单不发送通知；退款通知只在创建退款传了 `notify_url` 且退款为终态时发送，格式为 `REFUND.SUCCESS`、`REFUND.ABNORMAL`、`REFUND.CLOSED`。
- 回调地址允许内网 `http://`，不校验证书链中的自签 HTTPS；仅用于本地与内网测试。
- SQLite 单文件单实例存储：不要让多个仿真副本同时写同一 `/data/wechatpay-sim.db`，也不要用 `docker compose down -v` 清理数据卷；需要重置当前项目数据用 `POST /__sim/reset`。
- 最终上线必须切换到真实商户号完成小额真单联调。
