package com.wechatpaysim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.wechat.pay.java.core.RSAPublicKeyConfig;
import com.wechat.pay.java.core.http.AbstractHttpClient;
import com.wechat.pay.java.core.http.DefaultHttpClientBuilder;
import com.wechat.pay.java.core.notification.NotificationParser;
import com.wechat.pay.java.core.notification.RSAPublicKeyNotificationConfig;
import com.wechat.pay.java.core.notification.RequestParam;
import com.wechatpaysim.crypto.RsaUtils;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PrivateKey;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class IntegrationTestSupport {

    protected static final String PROJECT_KEY = "demo";
    protected static final String PROJECT_TOKEN = "sim_demo_token_7f3c9a2e5b1d4c60";
    protected static final String APP_ID = "wx0000000000000001";
    protected static final String MCH_ID = "1900000001";
    protected static final String MERCHANT_SERIAL = "5A1B2C3D4E5F60718293A4B5C6D7E8F901234567";
    protected static final String PUB_KEY_ID = "PUB_KEY_ID_00000000000000000000000000000001";
    protected static final String API_V3_KEY = "0123456789abcdef0123456789abcdef";
    protected static final String ADMIN_TOKEN = "test-admin-token";

    protected static final ObjectMapper MAPPER = new ObjectMapper();
    protected static final List<ReceivedRequest> RECEIVED = new CopyOnWriteArrayList<>();
    protected static final Map<String, AtomicInteger> PATH_COUNTERS = new ConcurrentHashMap<>();
    protected static final HttpServer CALLBACK_SERVER;
    protected static final int CALLBACK_PORT;
    protected static final Path DB_PATH;
    private static final String MERCHANT_PRIVATE_KEY_PEM;
    private static final HttpClient RAW_HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();

    static {
        try {
            DB_PATH = Files.createTempFile("wechatpay-sim-test-", ".db");
            Files.deleteIfExists(DB_PATH);
            MERCHANT_PRIVATE_KEY_PEM = Files.readString(Path.of("fixtures/dev/merchant_private_key.pem"),
                    StandardCharsets.UTF_8);
            CALLBACK_SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            ThreadPoolExecutor executor = new ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS,
                    new LinkedBlockingQueue<>(), runnable -> {
                        Thread thread = new Thread(runnable, "test-callback");
                        thread.setDaemon(true);
                        return thread;
                    });
            CALLBACK_SERVER.setExecutor(executor);
            CALLBACK_SERVER.createContext("/notify", exchange -> {
                byte[] bodyBytes = exchange.getRequestBody().readAllBytes();
                String body = new String(bodyBytes, StandardCharsets.UTF_8);
                Map<String, String> headers = new LinkedHashMap<>();
                exchange.getRequestHeaders().forEach((key, values) -> headers.put(key, values.get(0)));
                String path = exchange.getRequestURI().getPath();
                RECEIVED.add(new ReceivedRequest(path, headers, body));
                int status = 200;
                if (path.contains("/fail") || path.contains("/retry")) {
                    int count = PATH_COUNTERS.computeIfAbsent(path, key -> new AtomicInteger()).incrementAndGet();
                    status = count <= 2 ? 500 : 200;
                } else if (path.contains("/redirect")) {
                    status = 302;
                    exchange.getResponseHeaders().add("Location",
                            "http://127.0.0.1:" + CALLBACK_SERVER.getAddress().getPort() + "/notify/redirect_target");
                }
                byte[] responseBody = status == 200 ? new byte[0] : "fail".getBytes(StandardCharsets.UTF_8);
                if (status == 200 || status == 204) {
                    exchange.sendResponseHeaders(status, -1);
                } else if (status == 302) {
                    exchange.sendResponseHeaders(302, -1);
                } else {
                    exchange.sendResponseHeaders(status, responseBody.length);
                    exchange.getResponseBody().write(responseBody);
                }
                exchange.close();
            });
            CALLBACK_SERVER.start();
            CALLBACK_PORT = CALLBACK_SERVER.getAddress().getPort();
        } catch (IOException e) {
            throw new IllegalStateException("初始化测试回调服务器失败", e);
        }
    }

    @LocalServerPort
    protected int port;

    @Autowired
    protected ObjectMapper objectMapper;

    protected HttpClient rawHttpClient = RAW_HTTP_CLIENT;
    protected String baseUrl;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("sim.storage.db-path", () -> DB_PATH.toString());
        registry.add("sim.notify.allowed-ports", () -> "80,443,8080," + CALLBACK_PORT);
        registry.add("sim.notify.retry-intervals-ms", () -> "100,100,100,100");
        registry.add("sim.notify.timeout-ms", () -> "2000");
        registry.add("sim.notify.max-attempts", () -> "3");
        registry.add("sim.scheduler.poll-interval-ms", () -> "50");
        registry.add("sim.admin-token", () -> ADMIN_TOKEN);
        registry.add("sim.demo-fixture-dir", () -> "fixtures/dev");
    }

    @BeforeEach
    void initBaseUrl() {
        baseUrl = "http://127.0.0.1:" + port;
    }

    protected String callbackUrl(String suffix) {
        return "http://127.0.0.1:" + CALLBACK_PORT + "/notify/" + suffix;
    }

    protected RSAPublicKeyConfig sdkConfig() {
        return new RSAPublicKeyConfig.Builder()
                .merchantId(MCH_ID)
                .privateKeyFromPath("fixtures/dev/merchant_private_key.pem")
                .merchantSerialNumber(MERCHANT_SERIAL)
                .publicKeyFromPath("fixtures/dev/wechatpay_public_key.pem")
                .publicKeyId(PUB_KEY_ID)
                .apiV3Key(API_V3_KEY)
                .build();
    }

    protected AbstractHttpClient sdkHttpClient(RSAPublicKeyConfig config) {
        OkHttpClient okHttpClient = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    HttpUrl rewritten = chain.request().url().newBuilder()
                            .scheme("http").host("127.0.0.1").port(port).build();
                    return chain.proceed(chain.request().newBuilder().url(rewritten).build());
                })
                .build();
        return new DefaultHttpClientBuilder().config(config).okHttpClient(okHttpClient).build();
    }

    protected NotificationParser notificationParser() {
        return new NotificationParser(new RSAPublicKeyNotificationConfig.Builder()
                .publicKeyFromPath("fixtures/dev/wechatpay_public_key.pem")
                .publicKeyId(PUB_KEY_ID)
                .apiV3Key(API_V3_KEY)
                .build());
    }

    protected RequestParam toRequestParam(ReceivedRequest request) {
        return new RequestParam.Builder()
                .serialNumber(request.header("Wechatpay-Serial"))
                .timestamp(request.header("Wechatpay-Timestamp"))
                .nonce(request.header("Wechatpay-Nonce"))
                .signature(request.header("Wechatpay-Signature"))
                .signType(request.header("Wechatpay-Signature-Type"))
                .body(request.body())
                .build();
    }

    protected List<ReceivedRequest> receivedForPath(String path) {
        return RECEIVED.stream().filter(request -> request.path().equals(path)).toList();
    }

    protected void waitUntil(String description, long timeoutMs, BooleanSupplier condition) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("等待被中断: " + description, e);
            }
        }
        throw new AssertionError("等待超时: " + description);
    }

    protected ControlResponse adminRequest(String method, String path, Object body) {
        return request(method, path, body, null, null, "Bearer " + ADMIN_TOKEN);
    }

    protected ControlResponse controlRequest(String method, String path, Object body) {
        return controlRequest(PROJECT_KEY, PROJECT_TOKEN, method, path, body);
    }

    protected ControlResponse controlRequest(String projectKey, String token, String method, String path, Object body) {
        return request(method, path, body, projectKey, token, null);
    }

    private ControlResponse request(String method, String path, Object body, String projectKey, String token,
                                    String authorization) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json");
            if (projectKey != null) {
                builder.header("X-Sim-Project", projectKey).header("X-Sim-Token", token);
            }
            if (authorization != null) {
                builder.header("Authorization", authorization);
            }
            String payload = body == null ? "" : (body instanceof String str ? str : MAPPER.writeValueAsString(body));
            if ("GET".equals(method) || "DELETE".equals(method)) {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                builder.method(method, HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));
            }
            HttpResponse<String> response = rawHttpClient.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new ControlResponse(response.statusCode(), response.body());
        } catch (Exception e) {
            throw new IllegalStateException("控制面请求失败: " + method + " " + path, e);
        }
    }

    protected JsonNode json(String text) {
        try {
            return MAPPER.readTree(text);
        } catch (Exception e) {
            throw new IllegalStateException("JSON 解析失败: " + text, e);
        }
    }

    protected void putRule(String prefix, Map<String, Object> rule) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mchId", MCH_ID);
        body.put("prefix", prefix);
        body.putAll(rule);
        ControlResponse response = controlRequest("PUT", "/__sim/rules", body);
        if (response.status() != 200) {
            throw new AssertionError("设置规则失败: " + response.status() + " " + response.body());
        }
    }

    protected ProtocolResponse sendProtocol(String method, String path, String body) {
        return sendProtocol(method, path, body, System.currentTimeMillis() / 1000, "nonce" + System.nanoTime(),
                MERCHANT_SERIAL, PUB_KEY_ID, true, null);
    }

    protected ProtocolResponse sendProtocol(String method, String path, String body, long timestamp, String nonce,
                                            String serialNo, String wechatpaySerial, boolean includeSerial,
                                            String signatureOverride) {
        try {
            String message = method + "\n" + path + "\n" + timestamp + "\n" + nonce + "\n" + body + "\n";
            PrivateKey privateKey = RsaUtils.parsePrivateKey(MERCHANT_PRIVATE_KEY_PEM);
            String signature = signatureOverride != null ? signatureOverride
                    : RsaUtils.sign(message, privateKey);
            String authorization = "WECHATPAY2-SHA256-RSA2048 mchid=\"" + MCH_ID + "\",nonce_str=\"" + nonce
                    + "\",signature=\"" + signature + "\",timestamp=\"" + timestamp + "\",serial_no=\""
                    + serialNo + "\"";
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(10))
                    .header("Authorization", authorization)
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json");
            if (includeSerial && wechatpaySerial != null) {
                builder.header("Wechatpay-Serial", wechatpaySerial);
            }
            builder.method(method, ("GET".equals(method) ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)));
            HttpResponse<String> response = rawHttpClient.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new ProtocolResponse(response.statusCode(), response.body(), response.headers().map());
        } catch (Exception e) {
            throw new IllegalStateException("协议面请求失败: " + method + " " + path, e);
        }
    }

    protected record ReceivedRequest(String path, Map<String, String> headers, String body) {
        public String header(String name) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey().toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT))) {
                    return entry.getValue();
                }
            }
            return null;
        }
    }

    protected record ControlResponse(int status, String body) {
    }

    protected record ProtocolResponse(int status, String body, Map<String, List<String>> headers) {
        public String header(String name) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(name) && !entry.getValue().isEmpty()) {
                    return entry.getValue().get(0);
                }
            }
            return null;
        }
    }
}
