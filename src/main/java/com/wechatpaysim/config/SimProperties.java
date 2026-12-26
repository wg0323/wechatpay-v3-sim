package com.wechatpaysim.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 仿真网关配置项，对应 application.yml 中的 sim.*。
 */
@Data
@ConfigurationProperties(prefix = "sim")
public class SimProperties {

    private Storage storage = new Storage();
    private String keyMode = "PUBLIC_KEY";
    private String adminToken = "";
    private Auth auth = new Auth();
    private String demoFixtureDir = "fixtures/dev";
    private DemoMerchant demoMerchant = new DemoMerchant();
    private Notify notify = new Notify();
    private Scheduler scheduler = new Scheduler();

    @Data
    public static class Storage {
        private String dbPath = "data/wechatpay-sim.db";
        private int busyTimeoutMs = 5000;
        private int poolSize = 5;
    }

    @Data
    public static class Auth {
        private int timestampToleranceSeconds = 300;
        private int nonceCacheSeconds = 300;
    }

    @Data
    public static class DemoMerchant {
        private String projectKey = "demo";
        private String projectToken = "sim_demo_token_7f3c9a2e5b1d4c60";
        private String appId = "wx0000000000000001";
        private String mchId = "1900000001";
        private String merchantSerialNo = "5A1B2C3D4E5F60718293A4B5C6D7E8F901234567";
        private String pubKeyId = "PUB_KEY_ID_00000000000000000000000000000001";
        private String apiV3Key = "0123456789abcdef0123456789abcdef";
    }

    @Data
    public static class Notify {
        private List<String> allowedCidrs = new ArrayList<>(List.of(
                "127.0.0.0/8", "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16"));
        private List<String> allowHosts = new ArrayList<>(List.of("host.docker.internal"));
        private List<Integer> allowedPorts = new ArrayList<>(List.of(80, 443, 8080));
        private int maxAttempts = 5;
        private List<Long> retryIntervalsMs = new ArrayList<>(List.of(1000L, 2000L, 5000L, 10000L));
        private int timeoutMs = 5000;
        private int workerThreads = 4;
    }

    @Data
    public static class Scheduler {
        private long pollIntervalMs = 200;
    }
}
