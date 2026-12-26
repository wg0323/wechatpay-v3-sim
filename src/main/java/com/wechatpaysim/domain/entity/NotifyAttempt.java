package com.wechatpaysim.domain.entity;

import lombok.Data;

/**
 * 通知投递尝试明细。
 */
@Data
public class NotifyAttempt {
    private String id;
    private String taskId;
    private String projectId;
    private int attemptNo;
    private String url;
    private String requestHeaders;
    private String requestBody;
    private Integer httpStatus;
    private String responseBody;
    private long durationMs;
    private String errorMessage;
    private long createTime;
}
