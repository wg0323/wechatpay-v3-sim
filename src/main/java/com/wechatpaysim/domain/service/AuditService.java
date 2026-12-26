package com.wechatpaysim.domain.service;

public interface AuditService {

    /**
     * 记录人工操作审计，detail 为可序列化为 JSON 的对象。
     */
    void record(String projectId, String operation, String target, Object detail);
}
