package com.wechatpaysim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestartRecoveryTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Test
    void should_recover_pending_notify_and_keep_data_after_restart() throws Exception {
        Path dbPath = Files.createTempFile("wechatpay-sim-restart-", ".db");
        Files.deleteIfExists(dbPath);
        AtomicInteger callbackCount = new AtomicInteger();
        HttpServer callbackServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ThreadPoolExecutor executor = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), runnable -> {
                    Thread thread = new Thread(runnable, "restart-callback");
                    thread.setDaemon(true);
                    return thread;
                });
        callbackServer.setExecutor(executor);
        callbackServer.createContext("/notify", exchange -> {
            exchange.getRequestBody().readAllBytes();
            int count = callbackCount.incrementAndGet();
            int status = count <= 2 ? 500 : 200;
            if (status == 500) {
                byte[] body = "fail".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(500, body.length);
                exchange.getResponseBody().write(body);
            } else {
                exchange.sendResponseHeaders(200, -1);
            }
            exchange.close();
        });
        callbackServer.start();
        int callbackPort = callbackServer.getAddress().getPort();

        Map<String, Object> properties = new HashMap<>();
        properties.put("server.port", "0");
        properties.put("sim.storage.db-path", dbPath.toString());
        properties.put("sim.admin-token", "");
        properties.put("sim.notify.allowed-ports", "80,443,8080," + callbackPort);
        properties.put("sim.notify.retry-intervals-ms", "1500,1500,1500");
        properties.put("sim.notify.max-attempts", "5");
        properties.put("sim.scheduler.poll-interval-ms", "50");
        properties.put("sim.demo-fixture-dir", "fixtures/dev");

        ConfigurableApplicationContext first = start(properties);
        ConfigurableApplicationContext second = null;
        try {
            int firstPort = ((WebServerApplicationContext) first).getWebServer().getPort();
            String base1 = "http://127.0.0.1:" + firstPort;
            String rulePrefix = "RESTART_";
            HttpResponse<String> putRule = send(base1, "PUT", "/__sim/rules", "{\"mchId\":\"1900000001\","
                    + "\"prefix\":\"" + rulePrefix + "\",\"autoPay\":\"immediate\"}");
            assertEquals(200, putRule.statusCode(), putRule.body());

            String outTradeNo = rulePrefix + "ORDER";
            String notifyUrl = "http://127.0.0.1:" + callbackPort + "/notify/restart";
            sdkPrepay(firstPort, outTradeNo, notifyUrl);
            long deadline = System.currentTimeMillis() + 5000;
            while (callbackCount.get() < 1 && System.currentTimeMillis() < deadline) {
                Thread.sleep(30);
            }
            assertEquals(1, callbackCount.get(), "首次投递应已到达并返回 500");
            first.close();

            second = start(properties);
            int secondPort = ((WebServerApplicationContext) second).getWebServer().getPort();
            String base2 = "http://127.0.0.1:" + secondPort;
            long recoverDeadline = System.currentTimeMillis() + 15000;
            while (callbackCount.get() < 3 && System.currentTimeMillis() < recoverDeadline) {
                Thread.sleep(50);
            }
            assertTrue(callbackCount.get() >= 3, "重启后应继续重试并最终成功");

            HttpResponse<String> order = send(base2, "GET", "/__sim/orders/" + outTradeNo, null);
            assertEquals(200, order.statusCode(), order.body());
            JsonNode orderJson = MAPPER.readTree(order.body());
            assertEquals("SUCCESS", orderJson.get("tradeState").asText());
            assertTrue(orderJson.has("transactionId"));

            HttpResponse<String> callbacks = send(base2, "GET", "/__sim/callbacks?outTradeNo=" + outTradeNo, null);
            JsonNode callbacksJson = MAPPER.readTree(callbacks.body());
            JsonNode task = callbacksJson.get("tasks").get(0);
            assertEquals("SUCCESS", task.get("status").asText());
            assertTrue(task.get("attempts").asInt() >= 3);
            assertTrue(callbacksJson.get("attempts").size() >= 3);
        } finally {
            if (second != null) {
                second.close();
            } else {
                first.close();
            }
            callbackServer.stop(0);
            Files.deleteIfExists(dbPath);
        }
    }

    private ConfigurableApplicationContext start(Map<String, Object> properties) {
        SpringApplication application = new SpringApplication(WechatPaySimApplication.class);
        String[] args = properties.entrySet().stream()
                .map(entry -> "--" + entry.getKey() + "=" + entry.getValue())
                .toArray(String[]::new);
        return application.run(args);
    }

    private void sdkPrepay(int port, String outTradeNo, String notifyUrl) throws Exception {
        com.wechat.pay.java.core.RSAPublicKeyConfig config =
                new com.wechat.pay.java.core.RSAPublicKeyConfig.Builder()
                        .merchantId("1900000001")
                        .privateKeyFromPath("fixtures/dev/merchant_private_key.pem")
                        .merchantSerialNumber("5A1B2C3D4E5F60718293A4B5C6D7E8F901234567")
                        .publicKeyFromPath("fixtures/dev/wechatpay_public_key.pem")
                        .publicKeyId("PUB_KEY_ID_00000000000000000000000000000001")
                        .apiV3Key("0123456789abcdef0123456789abcdef")
                        .build();
        OkHttpClient okHttpClient = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    HttpUrl rewritten = chain.request().url().newBuilder()
                            .scheme("http").host("127.0.0.1").port(port).build();
                    return chain.proceed(chain.request().newBuilder().url(rewritten).build());
                }).build();
        com.wechat.pay.java.core.http.AbstractHttpClient httpClient =
                new com.wechat.pay.java.core.http.DefaultHttpClientBuilder()
                        .config(config).okHttpClient(okHttpClient).build();
        com.wechat.pay.java.service.payments.jsapi.JsapiService service =
                new com.wechat.pay.java.service.payments.jsapi.JsapiService.Builder()
                        .config(config).httpClient(httpClient).build();
        com.wechat.pay.java.service.payments.jsapi.model.PrepayRequest request =
                new com.wechat.pay.java.service.payments.jsapi.model.PrepayRequest();
        request.setAppid("wx0000000000000001");
        request.setMchid("1900000001");
        request.setDescription("重启恢复");
        request.setOutTradeNo(outTradeNo);
        request.setNotifyUrl(notifyUrl);
        com.wechat.pay.java.service.payments.jsapi.model.Amount amount =
                new com.wechat.pay.java.service.payments.jsapi.model.Amount();
        amount.setTotal(100);
        amount.setCurrency("CNY");
        request.setAmount(amount);
        com.wechat.pay.java.service.payments.jsapi.model.Payer payer =
                new com.wechat.pay.java.service.payments.jsapi.model.Payer();
        payer.setOpenid("openid-restart");
        request.setPayer(payer);
        service.prepay(request);
    }

    private HttpResponse<String> send(String base, String method, String path, String body) throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("X-Sim-Project", "demo");
        headers.put("X-Sim-Token", "sim_demo_token_7f3c9a2e5b1d4c60");
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path))
                .timeout(Duration.ofSeconds(5));
        headers.forEach(builder::header);
        if ("GET".equals(method)) {
            builder.GET();
        } else {
            builder.method(method, HttpRequest.BodyPublishers.ofString(body == null ? "" : body,
                    StandardCharsets.UTF_8));
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
}
