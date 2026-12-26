package com.wechatpaysim.domain.entity;

import lombok.Data;

/**
 * 通知投递任务。
 */
@Data
public class NotifyTask {
    private String id;
    private String notificationId;
    private String projectId;
    private String mchId;
    private String bizType;
    private String outTradeNo;
    private String outRefundNo;
    private String notifyUrl;
    private String eventType;
    private String resourceStatus;
    private String status;
    private String tamper;
    private int maxAttempts;
    private int attempts;
    private long nextRunAt;
    private String ruleSnapshot;
    private String duplicateOf;
    private long createTime;
    private long updateTime;
}
