demo 项目开发夹具
==================

警告：以下全部密钥、令牌与参数仅用于本地与内网仿真测试，禁止用于生产环境或真实资金交易。

projectKey = demo
projectToken = sim_demo_token_7f3c9a2e5b1d4c60
appid = wx0000000000000001
mchid = 1900000001
merchantSerialNo = 5A1B2C3D4E5F60718293A4B5C6D7E8F901234567
wechatpayPublicKeyId = PUB_KEY_ID_00000000000000000000000000000001
apiV3Key = 0123456789abcdef0123456789abcdef

base-url = http://127.0.0.1:18080

文件说明：
- merchant_private_key.pem    商户私钥，交给接入方签请求
- merchant_public_key.pem     商户公钥，仿真网关验签使用
- wechatpay_public_key.pem    平台公钥，接入方验证应答与回调签名
- platform_private_key.pem    平台私钥，仅仿真网关签应答与回调使用，不交付接入方

控制面调用头：
- 项目接口：X-Sim-Project: demo，X-Sim-Token: sim_demo_token_7f3c9a2e5b1d4c60
- 管理员接口：Authorization: Bearer ${SIM_ADMIN_TOKEN}

协议请求要求：
- Authorization: WECHATPAY2-SHA256-RSA2048 ...（商户私钥签名）
- Wechatpay-Serial: PUB_KEY_ID_00000000000000000000000000000001

回调地址白名单：
- 仅允许回环地址、RFC1918 内网地址与配置的主机名（如 host.docker.internal），端口限 allowed-ports，禁止公网地址与 3xx 跳转。
