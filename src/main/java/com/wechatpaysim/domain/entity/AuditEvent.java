package com.wechatpaysim.domain.entity;

import lombok.Data;

/**
 * 人工操作审计记录。
 */
@Data
public class AuditEvent {
    private String id;
    private String projectId;
    private String operation;
    private String target;
    private String detail;
    private long createTime;
}
