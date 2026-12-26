package com.wechatpaysim.domain.entity;

import lombok.Data;

/**
 * 场景规则配置，创建订单或退款时快照到单据。
 */
@Data
public class RuleConfig {
    private String autoPay = "manual";
    private long payDelayMs = 0L;
    private long closeAfterMs = 0L;
    private String refundDefaultStatus = "PROCESSING";
    private NotifyRuleConfig notify = new NotifyRuleConfig();

    @Data
    public static class NotifyRuleConfig {
        private long delayMs = 0L;
        private int maxAttempts = 0;
        private int duplicateTimes = 0;
        private boolean drop = false;
        private String tamper = "none";
    }
}
