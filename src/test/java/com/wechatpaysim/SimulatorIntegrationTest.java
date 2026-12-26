package com.wechatpaysim;

import com.fasterxml.jackson.databind.JsonNode;
import com.wechat.pay.java.core.RSAPublicKeyConfig;
import com.wechat.pay.java.core.exception.ServiceException;
import com.wechat.pay.java.core.exception.ValidationException;
import com.wechat.pay.java.core.notification.NotificationParser;
import com.wechat.pay.java.service.payments.app.AppService;
import com.wechat.pay.java.service.payments.jsapi.JsapiService;
import com.wechat.pay.java.service.payments.model.Transaction;
import com.wechat.pay.java.service.refund.RefundService;
import com.wechat.pay.java.service.refund.model.CreateRequest;
import com.wechat.pay.java.service.refund.model.QueryByOutRefundNoRequest;
import com.wechat.pay.java.service.refund.model.Refund;
import com.wechat.pay.java.service.refund.model.RefundNotification;
import com.wechat.pay.java.service.refund.model.Status;
import com.wechatpaysim.crypto.RsaUtils;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PublicKey;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SimulatorIntegrationTest extends IntegrationTestSupport {

    private static final AtomicLong ID_SEQ = new AtomicLong(System.currentTimeMillis() % 100000000L);

    private static String uid() {
        return Long.toString(ID_SEQ.incrementAndGet(), 36);
    }

    private JsapiService jsapiService() {
        RSAPublicKeyConfig config = sdkConfig();
        return new JsapiService.Builder().config(config).httpClient(sdkHttpClient(config)).build();
    }

    private AppService appService() {
        RSAPublicKeyConfig config = sdkConfig();
        return new AppService.Builder().config(config).httpClient(sdkHttpClient(config)).build();
    }

    private RefundService refundService() {
        RSAPublicKeyConfig config = sdkConfig();
        return new RefundService.Builder().config(config).httpClient(sdkHttpClient(config)).build();
    }

    private String jsapiPrepay(JsapiService service, String outTradeNo, int total, String notifyUrl) {
        com.wechat.pay.java.service.payments.jsapi.model.PrepayRequest request =
                new com.wechat.pay.java.service.payments.jsapi.model.PrepayRequest();
        request.setAppid(APP_ID);
        request.setMchid(MCH_ID);
        request.setDescription("测试商品");
        request.setOutTradeNo(outTradeNo);
        request.setNotifyUrl(notifyUrl);
        com.wechat.pay.java.service.payments.jsapi.model.Amount amount =
                new com.wechat.pay.java.service.payments.jsapi.model.Amount();
        amount.setTotal(total);
        amount.setCurrency("CNY");
        request.setAmount(amount);
        com.wechat.pay.java.service.payments.jsapi.model.Payer payer =
                new com.wechat.pay.java.service.payments.jsapi.model.Payer();
        payer.setOpenid("oUpF8uMuAJO_M2pxb1Q9zNjWeS6o");
        request.setPayer(payer);
        return service.prepay(request).getPrepayId();
    }

    private String appPrepay(AppService service, String outTradeNo, int total, String notifyUrl) {
        com.wechat.pay.java.service.payments.app.model.PrepayRequest request =
                new com.wechat.pay.java.service.payments.app.model.PrepayRequest();
        request.setAppid(APP_ID);
        request.setMchid(MCH_ID);
        request.setDescription("APP 测试商品");
        request.setOutTradeNo(outTradeNo);
        request.setNotifyUrl(notifyUrl);
        com.wechat.pay.java.service.payments.app.model.Amount amount =
                new com.wechat.pay.java.service.payments.app.model.Amount();
        amount.setTotal(total);
        amount.setCurrency("CNY");
        request.setAmount(amount);
        return service.prepay(request).getPrepayId();
    }

    private JsonNode payOrder(String outTradeNo) {
        ControlResponse response = controlRequest("POST", "/__sim/orders/" + outTradeNo + "/pay", null);
        assertEquals(200, response.status(), response.body());
        return json(response.body());
    }

    @Test
    @Order(1)
    void should_complete_jsapi_pay_flow_when_sdk_client_used() {
        JsapiService service = jsapiService();
        String outTradeNo = "JSAPI_" + uid();
        String notifyPath = "/notify/ok_jsapi_" + uid();
        String prepayId = jsapiPrepay(service, outTradeNo, 100, "http://127.0.0.1:" + CALLBACK_PORT + notifyPath);
        assertTrue(prepayId.startsWith("wx"));

        com.wechat.pay.java.service.payments.jsapi.model.QueryOrderByOutTradeNoRequest query =
                new com.wechat.pay.java.service.payments.jsapi.model.QueryOrderByOutTradeNoRequest();
        query.setOutTradeNo(outTradeNo);
        query.setMchid(MCH_ID);
        Transaction beforePay = service.queryOrderByOutTradeNo(query);
        assertEquals(Transaction.TradeStateEnum.NOTPAY, beforePay.getTradeState());
        assertEquals(100, beforePay.getAmount().getTotal());
        assertNull(beforePay.getTransactionId());

        JsonNode paid = payOrder(outTradeNo);
        assertEquals("SUCCESS", paid.get("tradeState").asText());
        String transactionId = paid.get("transactionId").asText();
        assertFalse(transactionId.isBlank());

        waitUntil("收到支付成功回调", 5000, () -> !receivedForPath(notifyPath).isEmpty());
        ReceivedRequest received = receivedForPath(notifyPath).get(0);
        assertEquals(PUB_KEY_ID, received.header("Wechatpay-Serial"));
        assertEquals("WECHATPAY2-SHA256-RSA2048", received.header("Wechatpay-Signature-Type"));
        Transaction notification = notificationParser().parse(toRequestParam(received), Transaction.class);
        assertEquals(Transaction.TradeStateEnum.SUCCESS, notification.getTradeState());
        assertEquals(outTradeNo, notification.getOutTradeNo());
        assertEquals(transactionId, notification.getTransactionId());
        assertEquals("JSAPI", notification.getTradeType().name());
        assertEquals(100, notification.getAmount().getTotal());
        assertEquals(100, notification.getAmount().getPayerTotal());
        assertEquals("oUpF8uMuAJO_M2pxb1Q9zNjWeS6o", notification.getPayer().getOpenid());

        Transaction afterPay = service.queryOrderByOutTradeNo(query);
        assertEquals(Transaction.TradeStateEnum.SUCCESS, afterPay.getTradeState());
        assertEquals(transactionId, afterPay.getTransactionId());
        com.wechat.pay.java.service.payments.jsapi.model.QueryOrderByIdRequest byId =
                new com.wechat.pay.java.service.payments.jsapi.model.QueryOrderByIdRequest();
        byId.setTransactionId(transactionId);
        byId.setMchid(MCH_ID);
        assertEquals(outTradeNo, service.queryOrderById(byId).getOutTradeNo());
    }

    @Test
    @Order(2)
    void should_complete_app_pay_and_close_flow_when_sdk_client_used() {
        AppService appService = appService();
        String closeOutTradeNo = "APPCLOSE_" + uid();
        appPrepay(appService, closeOutTradeNo, 200, callbackUrl("ok_app_close"));
        com.wechat.pay.java.service.payments.app.model.QueryOrderByOutTradeNoRequest query =
                new com.wechat.pay.java.service.payments.app.model.QueryOrderByOutTradeNoRequest();
        query.setOutTradeNo(closeOutTradeNo);
        query.setMchid(MCH_ID);
        Transaction created = appService.queryOrderByOutTradeNo(query);
        assertEquals(Transaction.TradeStateEnum.NOTPAY, created.getTradeState());
        assertEquals("APP", created.getTradeType().name());

        com.wechat.pay.java.service.payments.app.model.CloseOrderRequest close =
                new com.wechat.pay.java.service.payments.app.model.CloseOrderRequest();
        close.setOutTradeNo(closeOutTradeNo);
        close.setMchid(MCH_ID);
        appService.closeOrder(close);
        assertEquals(Transaction.TradeStateEnum.CLOSED, appService.queryOrderByOutTradeNo(query).getTradeState());
        ServiceException closedAgain = assertThrows(ServiceException.class, () -> appService.closeOrder(close));
        assertEquals("ORDER_CLOSED", closedAgain.getErrorCode());

        String payOutTradeNo = "APPPAY_" + uid();
        String notifyPath = "/notify/ok_app_pay_" + uid();
        appPrepay(appService, payOutTradeNo, 300, "http://127.0.0.1:" + CALLBACK_PORT + notifyPath);
        payOrder(payOutTradeNo);
        waitUntil("收到 APP 支付回调", 5000, () -> !receivedForPath(notifyPath).isEmpty());
        Transaction notification = notificationParser().parse(toRequestParam(receivedForPath(notifyPath).get(0)),
                Transaction.class);
        assertEquals("APP", notification.getTradeType().name());
        assertEquals(Transaction.TradeStateEnum.SUCCESS, notification.getTradeState());
        assertNull(notification.getPayer());
        assertEquals(300, notification.getAmount().getTotal());
    }

    @Test
    @Order(3)
    void should_be_idempotent_and_reject_repeat_orders_when_order_exists() {
        JsapiService service = jsapiService();
        String outTradeNo = "IDEM_" + uid();
        String notifyUrl = callbackUrl("ok_idem");
        String first = jsapiPrepay(service, outTradeNo, 100, notifyUrl);
        String second = jsapiPrepay(service, outTradeNo, 100, notifyUrl);
        assertEquals(first, second);

        com.wechat.pay.java.service.payments.jsapi.model.PrepayRequest changed =
                new com.wechat.pay.java.service.payments.jsapi.model.PrepayRequest();
        changed.setAppid(APP_ID);
        changed.setMchid(MCH_ID);
        changed.setDescription("测试商品");
        changed.setOutTradeNo(outTradeNo);
        changed.setNotifyUrl(notifyUrl);
        com.wechat.pay.java.service.payments.jsapi.model.Amount amount =
                new com.wechat.pay.java.service.payments.jsapi.model.Amount();
        amount.setTotal(101);
        amount.setCurrency("CNY");
        changed.setAmount(amount);
        com.wechat.pay.java.service.payments.jsapi.model.Payer payer =
                new com.wechat.pay.java.service.payments.jsapi.model.Payer();
        payer.setOpenid("oUpF8uMuAJO_M2pxb1Q9zNjWeS6o");
        changed.setPayer(payer);
        ServiceException reused = assertThrows(ServiceException.class, () -> service.prepay(changed));
        assertEquals("OUT_TRADE_NO_USED", reused.getErrorCode());
        assertEquals(400, reused.getHttpStatusCode());

        payOrder(outTradeNo);
        ServiceException paidAgain = assertThrows(ServiceException.class,
                () -> jsapiPrepay(service, outTradeNo, 100, notifyUrl));
        assertEquals("ORDERPAID", paidAgain.getErrorCode());
        com.wechat.pay.java.service.payments.jsapi.model.CloseOrderRequest close =
                new com.wechat.pay.java.service.payments.jsapi.model.CloseOrderRequest();
        close.setOutTradeNo(outTradeNo);
        close.setMchid(MCH_ID);
        ServiceException closePaid = assertThrows(ServiceException.class, () -> service.closeOrder(close));
        assertEquals("ORDERPAID", closePaid.getErrorCode());

        String closedNo = "IDEM_CLOSED_" + uid();
        String closedPrepay = jsapiPrepay(service, closedNo, 120, notifyUrl);
        assertNotNull(closedPrepay);
        com.wechat.pay.java.service.payments.jsapi.model.CloseOrderRequest closeUnpaid =
                new com.wechat.pay.java.service.payments.jsapi.model.CloseOrderRequest();
        closeUnpaid.setOutTradeNo(closedNo);
        closeUnpaid.setMchid(MCH_ID);
        service.closeOrder(closeUnpaid);
        ServiceException closedReuse = assertThrows(ServiceException.class,
                () -> jsapiPrepay(service, closedNo, 120, notifyUrl));
        assertEquals("ORDER_CLOSED", closedReuse.getErrorCode());
    }

    @Test
    @Order(4)
    void should_create_partial_refund_and_send_notification_when_refund_finished() {
        JsapiService jsapi = jsapiService();
        RefundService refundService = refundService();
        String outTradeNo = "REFUND_" + uid();
        String orderNotifyPath = "/notify/ok_refund_order_" + uid();
        String refundNotifyPath = "/notify/ok_refund_result_" + uid();
        jsapiPrepay(jsapi, outTradeNo, 100, "http://127.0.0.1:" + CALLBACK_PORT + orderNotifyPath);
        payOrder(outTradeNo);

        String outRefundNo = "R_" + uid();
        CreateRequest request = new CreateRequest();
        request.setOutTradeNo(outTradeNo);
        request.setOutRefundNo(outRefundNo);
        request.setReason("部分退款");
        request.setNotifyUrl("http://127.0.0.1:" + CALLBACK_PORT + refundNotifyPath);
        com.wechat.pay.java.service.refund.model.AmountReq amountReq =
                new com.wechat.pay.java.service.refund.model.AmountReq();
        amountReq.setRefund(30L);
        amountReq.setTotal(100L);
        amountReq.setCurrency("CNY");
        request.setAmount(amountReq);

        Refund created = refundService.create(request);
        assertEquals(Status.PROCESSING, created.getStatus());
        assertFalse(created.getRefundId().isBlank());
        assertEquals(30, created.getAmount().getRefund());
        Refund duplicate = refundService.create(request);
        assertEquals(created.getRefundId(), duplicate.getRefundId());

        request.getAmount().setRefund(31L);
        ServiceException changed = assertThrows(ServiceException.class, () -> refundService.create(request));
        assertEquals("INVALID_REQUEST", changed.getErrorCode());
        request.getAmount().setRefund(30L);

        QueryByOutRefundNoRequest query = new QueryByOutRefundNoRequest();
        query.setOutRefundNo(outRefundNo);
        assertEquals(outRefundNo, refundService.queryByOutRefundNo(query).getOutRefundNo());

        ControlResponse finish = controlRequest("POST", "/__sim/refunds/" + outRefundNo + "/finish",
                Map.of("status", "SUCCESS"));
        assertEquals(200, finish.status(), finish.body());
        assertEquals("SUCCESS", json(finish.body()).get("status").asText());
        Refund finished = refundService.queryByOutRefundNo(query);
        assertEquals(Status.SUCCESS, finished.getStatus());
        assertNotNull(finished.getSuccessTime());
        ControlResponse finishAgain = controlRequest("POST", "/__sim/refunds/" + outRefundNo + "/finish",
                Map.of("status", "CLOSED"));
        assertEquals(409, finishAgain.status());

        waitUntil("收到退款结果通知", 5000, () -> !receivedForPath(refundNotifyPath).isEmpty());
        RefundNotification notification = notificationParser()
                .parse(toRequestParam(receivedForPath(refundNotifyPath).get(0)), RefundNotification.class);
        assertEquals(Status.SUCCESS, notification.getRefundStatus());
        assertEquals(outRefundNo, notification.getOutRefundNo());
        assertEquals(outTradeNo, notification.getOutTradeNo());
        assertEquals(30, notification.getAmount().getRefund());

        CreateRequest second = new CreateRequest();
        second.setOutTradeNo(outTradeNo);
        second.setOutRefundNo("R2_" + uid());
        second.setAmount(amountReqWith(70L, 100L));
        assertEquals(Status.PROCESSING, refundService.create(second).getStatus());

        CreateRequest over = new CreateRequest();
        over.setOutTradeNo(outTradeNo);
        over.setOutRefundNo("R3_" + uid());
        over.setAmount(amountReqWith(1L, 100L));
        ServiceException exceeded = assertThrows(ServiceException.class, () -> refundService.create(over));
        assertEquals("INVALID_REQUEST", exceeded.getErrorCode());
    }

    private com.wechat.pay.java.service.refund.model.AmountReq amountReqWith(long refund, long total) {
        com.wechat.pay.java.service.refund.model.AmountReq amountReq =
                new com.wechat.pay.java.service.refund.model.AmountReq();
        amountReq.setRefund(refund);
        amountReq.setTotal(total);
        amountReq.setCurrency("CNY");
        return amountReq;
    }

    @Test
    @Order(5)
    void should_auto_pay_and_skip_notify_when_rule_drop_enabled() {
        String prefix = "DROP_" + uid() + "_";
        Map<String, Object> notify = new LinkedHashMap<>();
        notify.put("drop", true);
        Map<String, Object> rule = new LinkedHashMap<>();
        rule.put("autoPay", "immediate");
        rule.put("notify", notify);
        putRule(prefix, rule);

        JsapiService service = jsapiService();
        String outTradeNo = prefix + "ORDER";
        String notifyPath = "/notify/drop_target_" + uid();
        jsapiPrepay(service, outTradeNo, 100, "http://127.0.0.1:" + CALLBACK_PORT + notifyPath);
        waitUntil("自动支付完成", 5000, () -> "SUCCESS".equals(orderState(outTradeNo)));
        assertTrue(receivedForPath(notifyPath).isEmpty());

        String delayPrefix = "DELAY_" + uid() + "_";
        Map<String, Object> delayRule = new LinkedHashMap<>();
        delayRule.put("autoPay", "immediate");
        delayRule.put("payDelayMs", 400L);
        putRule(delayPrefix, delayRule);
        String delayNo = delayPrefix + "ORDER";
        jsapiPrepay(service, delayNo, 150, callbackUrl("ok_delay_" + uid()));
        assertEquals("NOTPAY", orderState(delayNo));
        waitUntil("延迟自动支付完成", 5000, () -> "SUCCESS".equals(orderState(delayNo)));
    }

    private String orderState(String outTradeNo) {
        ControlResponse response = controlRequest("GET", "/__sim/orders/" + outTradeNo, null);
        if (response.status() != 200) {
            return "MISSING";
        }
        return json(response.body()).get("tradeState").asText();
    }

    @Test
    @Order(6)
    void should_retry_until_success_when_notify_endpoint_fails_twice() {
        String prefix = "RETRY_" + uid() + "_";
        Map<String, Object> notify = new LinkedHashMap<>();
        notify.put("maxAttempts", 4);
        Map<String, Object> rule = new LinkedHashMap<>();
        rule.put("autoPay", "immediate");
        rule.put("notify", notify);
        putRule(prefix, rule);

        String outTradeNo = prefix + "ORDER";
        String notifyPath = "/notify/retry_" + uid();
        jsapiPrepay(jsapiService(), outTradeNo, 100, "http://127.0.0.1:" + CALLBACK_PORT + notifyPath);
        waitUntil("回调重试后成功", 8000, () -> receivedForPath(notifyPath).size() >= 3);
        List<ReceivedRequest> received = receivedForPath(notifyPath);
        assertEquals(3, received.size());
        assertEquals(json(received.get(0).body()).get("id").asText(), json(received.get(1).body()).get("id").asText());
        assertFalse(received.get(0).header("Wechatpay-Nonce").equals(received.get(1).header("Wechatpay-Nonce")));
        Transaction notification = notificationParser().parse(toRequestParam(received.get(2)), Transaction.class);
        assertEquals(Transaction.TradeStateEnum.SUCCESS, notification.getTradeState());

        waitUntil("回调任务标记成功", 3000, () -> {
            ControlResponse response = controlRequest("GET", "/__sim/callbacks?outTradeNo=" + outTradeNo, null);
            JsonNode tasks = json(response.body()).get("tasks");
            return tasks.size() == 1 && "SUCCESS".equals(tasks.get(0).get("status").asText());
        });
        JsonNode callbacks = json(controlRequest("GET", "/__sim/callbacks?outTradeNo=" + outTradeNo, null).body());
        assertEquals(3, callbacks.get("attempts").size());
        assertEquals(500, callbacks.get("attempts").get(0).get("httpStatus").asInt());
        assertEquals(500, callbacks.get("attempts").get(1).get("httpStatus").asInt());
        assertEquals(200, callbacks.get("attempts").get(2).get("httpStatus").asInt());
    }

    @Test
    @Order(7)
    void should_send_duplicate_notifications_when_duplicate_times_rule_configured() {
        String prefix = "DUP_" + uid() + "_";
        Map<String, Object> notify = new LinkedHashMap<>();
        notify.put("duplicateTimes", 2);
        Map<String, Object> rule = new LinkedHashMap<>();
        rule.put("autoPay", "immediate");
        rule.put("notify", notify);
        putRule(prefix, rule);

        String outTradeNo = prefix + "ORDER";
        String notifyPath = "/notify/dup_" + uid();
        jsapiPrepay(jsapiService(), outTradeNo, 100, "http://127.0.0.1:" + CALLBACK_PORT + notifyPath);
        waitUntil("收到 3 次通知", 8000, () -> receivedForPath(notifyPath).size() >= 3);
        List<ReceivedRequest> received = receivedForPath(notifyPath);
        assertEquals(3, received.size());
        for (ReceivedRequest request : received) {
            Transaction notification = notificationParser().parse(toRequestParam(request), Transaction.class);
            assertEquals(Transaction.TradeStateEnum.SUCCESS, notification.getTradeState());
        }
        String notificationId = json(received.get(0).body()).get("id").asText();
        for (ReceivedRequest request : received) {
            assertEquals(notificationId, json(request.body()).get("id").asText());
        }
    }

    @Test
    @Order(8)
    void should_generate_tampered_notifications_when_rule_requires() {
        String sigPrefix = "TAMPER_SIG_" + uid() + "_";
        String bodyPrefix = "TAMPER_BODY_" + uid() + "_";
        String amountPrefix = "TAMPER_AMOUNT_" + uid() + "_";
        putTamperRule(sigPrefix, "signature");
        putTamperRule(bodyPrefix, "body");
        putTamperRule(amountPrefix, "amount");

        String sigPath = "/notify/tamper_sig_" + uid();
        String bodyPath = "/notify/tamper_body_" + uid();
        String amountPath = "/notify/tamper_amount_" + uid();
        JsapiService service = jsapiService();
        jsapiPrepay(service, sigPrefix + "ORDER", 123, "http://127.0.0.1:" + CALLBACK_PORT + sigPath);
        jsapiPrepay(service, bodyPrefix + "ORDER", 123, "http://127.0.0.1:" + CALLBACK_PORT + bodyPath);
        jsapiPrepay(service, amountPrefix + "ORDER", 123, "http://127.0.0.1:" + CALLBACK_PORT + amountPath);

        waitUntil("收到三种篡改通知", 8000, () -> !receivedForPath(sigPath).isEmpty()
                && !receivedForPath(bodyPath).isEmpty() && !receivedForPath(amountPath).isEmpty());
        NotificationParser parser = notificationParser();
        assertThrows(ValidationException.class,
                () -> parser.parse(toRequestParam(receivedForPath(sigPath).get(0)), Transaction.class));
        assertThrows(ValidationException.class,
                () -> parser.parse(toRequestParam(receivedForPath(bodyPath).get(0)), Transaction.class));
        Transaction amountTampered = parser.parse(toRequestParam(receivedForPath(amountPath).get(0)),
                Transaction.class);
        assertEquals(124, amountTampered.getAmount().getTotal());
    }

    private void putTamperRule(String prefix, String tamper) {
        Map<String, Object> notify = new LinkedHashMap<>();
        notify.put("tamper", tamper);
        Map<String, Object> rule = new LinkedHashMap<>();
        rule.put("autoPay", "immediate");
        rule.put("notify", notify);
        putRule(prefix, rule);
    }

    @Test
    @Order(9)
    void should_close_order_when_close_after_ms_rule_configured() {
        String prefix = "AUTOCLOSE_" + uid() + "_";
        Map<String, Object> rule = new LinkedHashMap<>();
        rule.put("closeAfterMs", 200L);
        putRule(prefix, rule);

        String outTradeNo = prefix + "ORDER";
        AppService appService = appService();
        appPrepay(appService, outTradeNo, 180, callbackUrl("ok_autoclose"));
        waitUntil("订单定时关闭", 5000, () -> "CLOSED".equals(orderState(outTradeNo)));
        com.wechat.pay.java.service.payments.app.model.QueryOrderByOutTradeNoRequest query =
                new com.wechat.pay.java.service.payments.app.model.QueryOrderByOutTradeNoRequest();
        query.setOutTradeNo(outTradeNo);
        query.setMchid(MCH_ID);
        assertEquals(Transaction.TradeStateEnum.CLOSED, appService.queryOrderByOutTradeNo(query).getTradeState());
        ControlResponse manualClose = controlRequest("POST", "/__sim/orders/" + outTradeNo + "/close", null);
        assertEquals(409, manualClose.status());
    }

    @Test
    @Order(10)
    void should_reject_invalid_request_when_auth_or_headers_invalid() throws Exception {
        String path = "/v3/pay/transactions/out-trade-no/NO_SUCH_ORDER?mchid=" + MCH_ID;
        ProtocolResponse noAuth = sendNoAuth("GET", path);
        assertEquals(401, noAuth.status());
        assertEquals("SIGN_ERROR", json(noAuth.body()).get("code").asText());

        ProtocolResponse badSignature = sendProtocol("GET", path, "", System.currentTimeMillis() / 1000,
                "nonce-sign-" + uid(), MERCHANT_SERIAL, PUB_KEY_ID, true, "AAAA");
        assertEquals(401, badSignature.status());
        assertEquals("SIGN_ERROR", json(badSignature.body()).get("code").asText());
        assertNotNull(badSignature.header("Wechatpay-Signature"), "已识别商户的错误响应也应签名");

        long expired = System.currentTimeMillis() / 1000 - 1000;
        ProtocolResponse expiredResponse = sendProtocol("GET", path, "", expired, "nonce-exp-" + uid(),
                MERCHANT_SERIAL, PUB_KEY_ID, true, null);
        assertEquals(401, expiredResponse.status());
        assertEquals("SIGN_ERROR", json(expiredResponse.body()).get("code").asText());

        long now = System.currentTimeMillis() / 1000;
        String replayNonce = "nonce-replay-" + uid();
        ProtocolResponse first = sendProtocol("GET", path, "", now, replayNonce, MERCHANT_SERIAL,
                PUB_KEY_ID, true, null);
        assertEquals(404, first.status());
        assertEquals("ORDER_NOT_EXIST", json(first.body()).get("code").asText());
        ProtocolResponse replay = sendProtocol("GET", path, "", now, replayNonce, MERCHANT_SERIAL,
                PUB_KEY_ID, true, null);
        assertEquals(401, replay.status());

        ProtocolResponse missingSerial = sendProtocol("GET", path, "", System.currentTimeMillis() / 1000,
                "nonce-serial-" + uid(), MERCHANT_SERIAL, PUB_KEY_ID, false, null);
        assertEquals(400, missingSerial.status());
        assertEquals("PARAM_ERROR", json(missingSerial.body()).get("code").asText());
        ProtocolResponse wrongSerial = sendProtocol("GET", path, "", System.currentTimeMillis() / 1000,
                "nonce-serial2-" + uid(), MERCHANT_SERIAL, "PUB_KEY_ID_00000000000000000000000000000009",
                true, null);
        assertEquals(400, wrongSerial.status());
        assertEquals("PARAM_ERROR", json(wrongSerial.body()).get("code").asText());

        String prepayBody = "{\"appid\":\"" + APP_ID + "\",\"mchid\":\"" + MCH_ID
                + "\",\"description\":\"签名验证\",\"out_trade_no\":\"RAW_" + uid()
                + "\",\"notify_url\":\"" + callbackUrl("ok_raw") + "\",\"amount\":{\"total\":100,\"currency\":\"CNY\"},"
                + "\"payer\":{\"openid\":\"openid-raw\"}}";
        ProtocolResponse prepay = sendProtocol("POST", "/v3/pay/transactions/jsapi", prepayBody);
        assertEquals(200, prepay.status(), prepay.body());
        assertNotNull(prepay.header("Wechatpay-Signature"));
        assertEquals(PUB_KEY_ID, prepay.header("Wechatpay-Serial"));
        assertEquals("WECHATPAY2-SHA256-RSA2048", prepay.header("Wechatpay-Signature-Type"));
        assertNotNull(prepay.header("Request-ID"));
        PublicKey platformPublicKey = RsaUtils.parsePublicKey(
                Files.readString(Path.of("fixtures/dev/wechatpay_public_key.pem"), StandardCharsets.UTF_8));
        String signContent = prepay.header("Wechatpay-Timestamp") + "\n" + prepay.header("Wechatpay-Nonce")
                + "\n" + prepay.body() + "\n";
        assertTrue(RsaUtils.verify(signContent, prepay.header("Wechatpay-Signature"), platformPublicKey));

        String outTradeNo = json(prepayBody).get("out_trade_no").asText();
        String closeBody = "{\"mchid\":\"" + MCH_ID + "\"}";
        ProtocolResponse close = sendProtocol("POST",
                "/v3/pay/transactions/out-trade-no/" + outTradeNo + "/close", closeBody);
        assertEquals(204, close.status());
        assertTrue(close.body().isEmpty());
        ProtocolResponse reopen = sendProtocol("POST", "/v3/pay/transactions/out-trade-no/" + outTradeNo + "/close",
                closeBody);
        assertEquals(400, reopen.status());
        assertEquals("ORDER_CLOSED", json(reopen.body()).get("code").asText());
    }

    private ProtocolResponse sendNoAuth(String method, String path) throws Exception {
        java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder(
                        java.net.URI.create(baseUrl + path))
                .method(method, java.net.http.HttpRequest.BodyPublishers.noBody()).build();
        java.net.http.HttpResponse<String> response = rawHttpClient.send(request,
                java.net.http.HttpResponse.BodyHandlers.ofString());
        Map<String, List<String>> headers = new LinkedHashMap<>();
        response.headers().map().forEach((key, value) -> headers.put(key, value));
        return new ProtocolResponse(response.statusCode(), response.body(), headers);
    }

    @Test
    @Order(11)
    void should_reject_unsafe_notify_url_when_delivery_attempted() {
        String ssrfPrefix = "SSRF_" + uid() + "_";
        Map<String, Object> notify = new LinkedHashMap<>();
        notify.put("maxAttempts", 1);
        Map<String, Object> rule = new LinkedHashMap<>();
        rule.put("autoPay", "immediate");
        rule.put("notify", notify);
        putRule(ssrfPrefix, rule);
        String ssrfOrder = ssrfPrefix + "ORDER";
        jsapiPrepay(jsapiService(), ssrfOrder, 100, "http://169.254.169.254/latest/meta-data");
        waitUntil("SSRF 回调被拒绝", 5000, () -> callbackTaskStatus(ssrfOrder).equals("FAILED"));
        JsonNode callbacks = json(controlRequest("GET", "/__sim/callbacks?outTradeNo=" + ssrfOrder, null).body());
        String errorMessage = callbacks.get("attempts").get(0).get("errorMessage").asText();
        assertTrue(errorMessage.contains("特殊地址") || errorMessage.contains("CIDR"), errorMessage);

        String redirectPrefix = "REDIR_" + uid() + "_";
        Map<String, Object> redirectRule = new LinkedHashMap<>();
        redirectRule.put("autoPay", "immediate");
        redirectRule.put("notify", notify);
        putRule(redirectPrefix, redirectRule);
        String redirectOrder = redirectPrefix + "ORDER";
        String redirectPath = "/notify/redirect_" + uid();
        String targetPath = "/notify/redirect_target";
        jsapiPrepay(jsapiService(), redirectOrder, 100, "http://127.0.0.1:" + CALLBACK_PORT + redirectPath);
        waitUntil("3xx 不跟随", 5000, () -> callbackTaskStatus(redirectOrder).equals("EXHAUSTED"));
        assertTrue(receivedForPath(targetPath).isEmpty());

        String portPrefix = "PORT_" + uid() + "_";
        putRule(portPrefix, redirectRule);
        String portOrder = portPrefix + "ORDER";
        jsapiPrepay(jsapiService(), portOrder, 100, "http://127.0.0.1:9999/notify/x");
        waitUntil("非白名单端口拒绝", 5000, () -> callbackTaskStatus(portOrder).equals("FAILED"));
        JsonNode portCallbacks = json(controlRequest("GET", "/__sim/callbacks?outTradeNo=" + portOrder, null).body());
        assertTrue(portCallbacks.get("attempts").get(0).get("errorMessage").asText().contains("端口"));
    }

    private String callbackTaskStatus(String outTradeNo) {
        ControlResponse response = controlRequest("GET", "/__sim/callbacks?outTradeNo=" + outTradeNo, null);
        if (response.status() != 200) {
            return "MISSING";
        }
        JsonNode tasks = json(response.body()).get("tasks");
        return tasks.isEmpty() ? "MISSING" : tasks.get(0).get("status").asText();
    }

    @Test
    @Order(13)
    void should_resend_callback_and_apply_refund_default_status_and_rule_snapshot() {
        String resendPrefix = "RESEND_" + uid() + "_";
        Map<String, Object> autoRule = new LinkedHashMap<>();
        autoRule.put("autoPay", "immediate");
        putRule(resendPrefix, autoRule);
        String resendOrder = resendPrefix + "ORDER";
        String resendPath = "/notify/resend_initial_" + uid();
        jsapiPrepay(jsapiService(), resendOrder, 100, "http://127.0.0.1:" + CALLBACK_PORT + resendPath);
        waitUntil("初始通知投递成功", 5000, () -> callbackTaskStatus(resendOrder).equals("SUCCESS"));
        String callbackId = callbackIdOf(resendOrder);
        int before = receivedForPath(resendPath).size();
        ControlResponse resend = controlRequest("POST", "/__sim/callbacks/" + callbackId + "/resend",
                Map.of("tamper", "body", "duplicateTimes", 1));
        assertEquals(200, resend.status(), resend.body());
        waitUntil("重发与重复通知到达", 5000, () -> receivedForPath(resendPath).size() >= before + 2);
        List<ReceivedRequest> received = receivedForPath(resendPath);
        int invalidCount = 0;
        for (int i = before; i < received.size(); i++) {
            try {
                notificationParser().parse(toRequestParam(received.get(i)), Transaction.class);
            } catch (ValidationException e) {
                invalidCount++;
            }
        }
        assertEquals(2, invalidCount, "篡改重发及其重复通知都应被验签拒绝");

        String refundAutoPrefix = "RAUTO_" + uid() + "_";
        Map<String, Object> refundRule = new LinkedHashMap<>();
        refundRule.put("autoPay", "immediate");
        refundRule.put("refundDefaultStatus", "SUCCESS");
        putRule(refundAutoPrefix, refundRule);
        String refundOrder = refundAutoPrefix + "ORDER";
        jsapiPrepay(jsapiService(), refundOrder, 200, callbackUrl("ok_rauto_order_" + uid()));
        waitUntil("退款规则订单自动支付", 5000, () -> "SUCCESS".equals(orderState(refundOrder)));
        String refundNotifyPath = "/notify/refund_auto_" + uid();
        CreateRequest refundRequest = new CreateRequest();
        refundRequest.setOutTradeNo(refundOrder);
        refundRequest.setOutRefundNo("RA_" + uid());
        refundRequest.setNotifyUrl("http://127.0.0.1:" + CALLBACK_PORT + refundNotifyPath);
        refundRequest.setAmount(amountReqWith(50L, 200L));
        Refund autoRefund = refundService().create(refundRequest);
        assertEquals(Status.SUCCESS, autoRefund.getStatus());
        assertNotNull(autoRefund.getSuccessTime());
        waitUntil("退款自动成功通知", 5000, () -> !receivedForPath(refundNotifyPath).isEmpty());
        RefundNotification refundNotification = notificationParser()
                .parse(toRequestParam(receivedForPath(refundNotifyPath).get(0)), RefundNotification.class);
        assertEquals(Status.SUCCESS, refundNotification.getRefundStatus());
        assertEquals(409, controlRequest("POST", "/__sim/refunds/" + refundRequest.getOutRefundNo() + "/finish",
                Map.of("status", "CLOSED")).status());

        String snapshotPrefix = "SNAP_" + uid() + "_";
        Map<String, Object> manualRule = new LinkedHashMap<>();
        manualRule.put("autoPay", "manual");
        putRule(snapshotPrefix, manualRule);
        String snapshotOrder = snapshotPrefix + "ORDER";
        jsapiPrepay(jsapiService(), snapshotOrder, 100, callbackUrl("ok_snap_" + uid()));
        putRule(snapshotPrefix, autoRule);
        try {
            Thread.sleep(350);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        assertEquals("NOTPAY", orderState(snapshotOrder));

        ControlResponse deleted = controlRequest("DELETE", "/__sim/rules?mchId=" + MCH_ID + "&prefix=" + snapshotPrefix,
                null);
        assertEquals(200, deleted.status(), deleted.body());
        assertTrue(json(deleted.body()).get("count").asInt() >= 1);

        ControlResponse fail = controlRequest("POST", "/__sim/orders/" + snapshotOrder + "/fail", null);
        assertEquals(200, fail.status());
        assertEquals("NOTPAY", json(fail.body()).get("tradeState").asText());
        assertEquals(200, controlRequest("GET", "/__sim/orders", null).status());
        assertEquals(200, controlRequest("GET", "/__sim/refunds", null).status());
        assertEquals(400, controlRequest("GET", "/__sim/callbacks", null).status());
    }

    private String callbackIdOf(String outTradeNo) {
        ControlResponse response = controlRequest("GET", "/__sim/callbacks?outTradeNo=" + outTradeNo, null);
        return json(response.body()).get("tasks").get(0).get("callbackId").asText();
    }

    @Test
    @Order(15)
    void should_isolate_projects_and_enforce_admin_auth() {
        String projectKey = "p2_" + uid();
        ControlResponse noToken = controlRequest("POST", "/__sim/admin/projects", Map.of("projectKey", projectKey));
        assertEquals(401, noToken.status());
        ControlResponse created = adminRequest("POST", "/__sim/admin/projects", Map.of("projectKey", projectKey));
        assertEquals(201, created.status(), created.body());
        String token = json(created.body()).get("projectToken").asText();
        assertEquals(409, adminRequest("POST", "/__sim/admin/projects", Map.of("projectKey", projectKey)).status());

        Map<String, Object> merchantBody = new LinkedHashMap<>();
        merchantBody.put("appId", "wx0000000000000002");
        merchantBody.put("mchId", "1900000002");
        ControlResponse merchant = adminRequest("POST", "/__sim/admin/projects/" + projectKey + "/merchants",
                merchantBody);
        assertEquals(201, merchant.status(), merchant.body());
        String generatedApiV3Key = json(merchant.body()).get("apiV3Key").asText();
        assertEquals(32, generatedApiV3Key.length());
        assertEquals(40, json(merchant.body()).get("merchantSerialNo").asText().length());
        assertEquals(409, adminRequest("POST", "/__sim/admin/projects/" + projectKey + "/merchants",
                merchantBody).status());

        ControlResponse fixtures = controlRequest(projectKey, token, "GET", "/__sim/fixtures", null);
        assertEquals(200, fixtures.status());
        assertEquals(1, json(fixtures.body()).get("merchants").size());
        assertFalse(json(fixtures.body()).get("merchants").get(0).has("projectToken"));
        assertEquals(401, controlRequest(PROJECT_KEY, "wrong-token", "GET", "/__sim/fixtures", null).status());

        ControlResponse demoOrderInOtherProject = controlRequest(projectKey, token, "GET",
                "/__sim/orders/JSAPI_ANY", null);
        assertEquals(404, demoOrderInOtherProject.status());
        ControlResponse wrongProjectMerchantRule = controlRequest(projectKey, token, "PUT", "/__sim/rules",
                Map.of("mchId", MCH_ID, "autoPay", "immediate"));
        assertEquals(404, wrongProjectMerchantRule.status());

        ControlResponse rotated = adminRequest("POST", "/__sim/admin/projects/" + projectKey + "/token", null);
        assertEquals(200, rotated.status());
        String newToken = json(rotated.body()).get("projectToken").asText();
        assertEquals(401, controlRequest(projectKey, token, "GET", "/__sim/fixtures", null).status());
        assertEquals(200, controlRequest(projectKey, newToken, "GET", "/__sim/fixtures", null).status());

        assertEquals(200, controlRequest(projectKey, newToken, "POST", "/__sim/reset", null).status());
        assertEquals(200, controlRequest(projectKey, newToken, "GET", "/__sim/fixtures", null).status());
        assertEquals(200, controlRequest("GET", "/__sim/orders", null).status());
        ControlResponse badPay = controlRequest("POST", "/__sim/orders/JSAPI_ANY/pay", null);
        assertEquals(404, badPay.status());

        ControlResponse encodedAdmin = controlRequest("POST", "/%5f%5fsim/%61dmin/projects",
                Map.of("projectKey", "encoded_" + uid()));
        assertTrue(encodedAdmin.status() == 401 || encodedAdmin.status() == 400 || encodedAdmin.status() == 404,
                "编码路径不能绕过管理员鉴权，实际返回: " + encodedAdmin.status());
        ControlResponse encodedAdminWithProjectToken = controlRequest(PROJECT_KEY, PROJECT_TOKEN, "POST",
                "/__sim/%61dmin/projects", Map.of("projectKey", "encoded2_" + uid()));
        assertTrue(encodedAdminWithProjectToken.status() == 401 || encodedAdminWithProjectToken.status() == 400
                        || encodedAdminWithProjectToken.status() == 404,
                "项目令牌不能通过编码路径访问管理员接口，实际返回: " + encodedAdminWithProjectToken.status());
        ControlResponse matrixParamAdmin = controlRequest(PROJECT_KEY, PROJECT_TOKEN, "POST",
                "/__sim;x/admin/projects", Map.of("projectKey", "matrix_" + uid()));
        assertTrue(matrixParamAdmin.status() == 401 || matrixParamAdmin.status() == 400
                        || matrixParamAdmin.status() == 404,
                "矩阵参数不能绕过管理员鉴权，实际返回: " + matrixParamAdmin.status());
    }

    @Test
    @Order(14)
    void should_default_currency_to_cny_when_amount_currency_omitted() {
        String outTradeNo = "NOCCY_" + uid();
        String notifyUrl = callbackUrl("ok_noccy_" + uid());
        String body = "{\"appid\":\"" + APP_ID + "\",\"mchid\":\"" + MCH_ID
                + "\",\"description\":\"省略币种\",\"out_trade_no\":\"" + outTradeNo
                + "\",\"notify_url\":\"" + notifyUrl + "\",\"amount\":{\"total\":100},"
                + "\"payer\":{\"openid\":\"openid-noccy\"}}";
        ProtocolResponse prepay = sendProtocol("POST", "/v3/pay/transactions/jsapi", body);
        assertEquals(200, prepay.status(), prepay.body());
        JsonNode paid = payOrder(outTradeNo);
        assertEquals("SUCCESS", paid.get("tradeState").asText());
        assertEquals("CNY", paid.get("currency").asText());
        String refundBody = "{\"out_trade_no\":\"" + outTradeNo + "\",\"out_refund_no\":\"RNOCCY_" + uid()
                + "\",\"amount\":{\"refund\":10,\"total\":100}}";
        ProtocolResponse refund = sendProtocol("POST", "/v3/refund/domestic/refunds", refundBody);
        assertEquals(200, refund.status(), refund.body());
        assertEquals("CNY", json(refund.body()).get("amount").get("currency").asText());
    }
}
