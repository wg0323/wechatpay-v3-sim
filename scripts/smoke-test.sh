#!/usr/bin/env bash
# 冒烟脚本：验证服务存活、demo fixture、下单、控制面推进支付与查单。
# 用法：先启动网关（默认 http://127.0.0.1:18080），再执行 bash scripts/smoke-test.sh
set -euo pipefail

BASE="${SIM_BASE_URL:-http://127.0.0.1:18080}"
FIXTURE_DIR="${FIXTURE_DIR:-fixtures/dev}"
PROJECT_KEY="demo"
PROJECT_TOKEN="sim_demo_token_7f3c9a2e5b1d4c60"
APP_ID="wx0000000000000001"
MCH_ID="1900000001"
MERCHANT_SERIAL="5A1B2C3D4E5F60718293A4B5C6D7E8F901234567"
PUB_KEY_ID="PUB_KEY_ID_00000000000000000000000000000001"
OUT_TRADE_NO="SMOKE_$(date +%s)"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "${TMP_DIR}"' EXIT

echo "== 1. 健康检查 =="
curl -fsS "${BASE}/__sim/health"
echo

echo "== 2. 读取 demo fixture 参数 =="
curl -fsS -H "X-Sim-Project: ${PROJECT_KEY}" -H "X-Sim-Token: ${PROJECT_TOKEN}" \
  "${BASE}/__sim/fixtures" -o "${TMP_DIR}/fixtures.json"
echo "fixtures 已写入临时文件，共 $(wc -c < "${TMP_DIR}/fixtures.json") 字节"
echo

echo "== 3. 设置 smoke 规则（不发送回调） =="
curl -fsS -X PUT "${BASE}/__sim/rules" \
  -H "Content-Type: application/json" \
  -H "X-Sim-Project: ${PROJECT_KEY}" -H "X-Sim-Token: ${PROJECT_TOKEN}" \
  -d "{\"mchId\":\"${MCH_ID}\",\"prefix\":\"SMOKE_\",\"autoPay\":\"manual\",\"notify\":{\"drop\":true}}"
echo

echo "== 4. 用 demo 商户私钥签名并调用 JSAPI 下单 =="
BODY_FILE="${TMP_DIR}/body.json"
printf '%s' "{\"appid\":\"${APP_ID}\",\"mchid\":\"${MCH_ID}\",\"description\":\"冒烟测试\",\"out_trade_no\":\"${OUT_TRADE_NO}\",\"notify_url\":\"http://127.0.0.1:18080/__sim/health\",\"amount\":{\"total\":100,\"currency\":\"CNY\"},\"payer\":{\"openid\":\"smoke-openid\"}}" > "${BODY_FILE}"
TIMESTAMP="$(date +%s)"
NONCE="smoke$(date +%s%N | tail -c 12)"
PATH_URL="/v3/pay/transactions/jsapi"
SIGNATURE="$({ printf '%s\n' "POST" "${PATH_URL}" "${TIMESTAMP}" "${NONCE}"; cat "${BODY_FILE}"; printf '\n'; } \
  | openssl dgst -sha256 -sign "${FIXTURE_DIR}/merchant_private_key.pem" | openssl base64 -A)"
PREPAY_RESPONSE="$(curl -fsS -X POST "${BASE}${PATH_URL}" \
  -H "Content-Type: application/json" \
  -H "Accept: application/json" \
  -H "Wechatpay-Serial: ${PUB_KEY_ID}" \
  -H "Authorization: WECHATPAY2-SHA256-RSA2048 mchid=\"${MCH_ID}\",nonce_str=\"${NONCE}\",signature=\"${SIGNATURE}\",timestamp=\"${TIMESTAMP}\",serial_no=\"${MERCHANT_SERIAL}\"" \
  --data-binary "@${BODY_FILE}")"
echo "${PREPAY_RESPONSE}"

echo "== 5. 通过控制面推进支付 =="
curl -fsS -X POST "${BASE}/__sim/orders/${OUT_TRADE_NO}/pay" \
  -H "X-Sim-Project: ${PROJECT_KEY}" -H "X-Sim-Token: ${PROJECT_TOKEN}"
echo

echo "== 6. 通过控制面确认订单状态 =="
curl -fsS -H "X-Sim-Project: ${PROJECT_KEY}" -H "X-Sim-Token: ${PROJECT_TOKEN}" \
  "${BASE}/__sim/orders/${OUT_TRADE_NO}"
echo

echo "== 7. 清理 smoke 规则 =="
curl -fsS -X DELETE "${BASE}/__sim/rules?mchId=${MCH_ID}&prefix=SMOKE_" \
  -H "X-Sim-Project: ${PROJECT_KEY}" -H "X-Sim-Token: ${PROJECT_TOKEN}"
echo
