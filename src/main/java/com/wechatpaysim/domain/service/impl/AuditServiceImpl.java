package com.wechatpaysim.domain.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wechatpaysim.domain.entity.AuditEvent;
import com.wechatpaysim.domain.service.AuditService;
import com.wechatpaysim.store.repository.AuditRepository;
import com.wechatpaysim.util.HashUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditServiceImpl implements AuditService {

    private final AuditRepository auditRepository;
    private final ObjectMapper objectMapper;

    @Override
    public void record(String projectId, String operation, String target, Object detail) {
        AuditEvent event = new AuditEvent();
        event.setId(HashUtils.randomHex(16));
        event.setProjectId(projectId);
        event.setOperation(operation);
        event.setTarget(target);
        event.setDetail(toJson(detail));
        event.setCreateTime(System.currentTimeMillis());
        auditRepository.insert(event);
    }

    private String toJson(Object detail) {
        if (detail == null) {
            return null;
        }
        if (detail instanceof String str) {
            return str;
        }
        try {
            return objectMapper.writeValueAsString(detail);
        } catch (JsonProcessingException e) {
            log.warn("审计详情序列化失败", e);
            return "{}";
        }
    }
}
