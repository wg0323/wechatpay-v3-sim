package com.wechatpaysim.domain.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wechatpaysim.domain.entity.RuleConfig;
import com.wechatpaysim.domain.entity.SimRule;
import com.wechatpaysim.domain.service.RuleService;
import com.wechatpaysim.exception.ApiException;
import com.wechatpaysim.store.repository.RuleRepository;
import com.wechatpaysim.util.HashUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class RuleServiceImpl implements RuleService {

    private static final Set<String> AUTO_PAY_VALUES = Set.of("manual", "immediate", "never");
    private static final Set<String> REFUND_STATUS_VALUES = Set.of("PROCESSING", "SUCCESS", "ABNORMAL", "CLOSED");
    private static final Set<String> TAMPER_VALUES = Set.of("none", "signature", "body", "amount");

    private final RuleRepository ruleRepository;
    private final ObjectMapper objectMapper;

    @Override
    public RuleConfig resolveRule(String projectId, String mchId, String outTradeNo) {
        List<SimRule> rules = ruleRepository.findByProjectAndMerchant(projectId, mchId);
        for (SimRule rule : rules) {
            if (outTradeNo != null && outTradeNo.startsWith(rule.getPrefix())) {
                return parse(rule.getConfigJson());
            }
        }
        return new RuleConfig();
    }

    @Override
    public RuleConfig parse(String json) {
        try {
            return objectMapper.readValue(json, RuleConfig.class);
        } catch (JsonProcessingException e) {
            log.warn("规则快照解析失败，使用默认规则", e);
            return new RuleConfig();
        }
    }

    @Override
    public RuleConfig saveRule(String projectId, String mchId, String prefix, RuleConfig config) {
        RuleConfig normalized = normalizeAndValidate(config);
        String prefixValue = prefix == null ? "" : prefix;
        String json;
        try {
            json = objectMapper.writeValueAsString(normalized);
        } catch (JsonProcessingException e) {
            throw new ApiException(400, "INVALID_RULE", "规则序列化失败");
        }
        long now = System.currentTimeMillis();
        ruleRepository.upsert(HashUtils.randomHex(16), projectId, mchId, prefixValue, json, now, now);
        return normalized;
    }

    @Override
    public int deleteRule(String projectId, String mchId, String prefix) {
        return ruleRepository.delete(projectId, mchId, prefix == null ? "" : prefix);
    }

    @Override
    public int deleteRulesByMerchant(String projectId, String mchId) {
        return ruleRepository.deleteByMerchant(projectId, mchId);
    }

    @Override
    public void deleteAllRules(String projectId) {
        ruleRepository.deleteByProjectId(projectId);
    }

    private RuleConfig normalizeAndValidate(RuleConfig config) {
        if (config == null) {
            throw new ApiException(400, "INVALID_RULE", "规则不能为空");
        }
        RuleConfig normalized = new RuleConfig();
        String autoPay = config.getAutoPay() == null ? "manual" : config.getAutoPay();
        if (!AUTO_PAY_VALUES.contains(autoPay)) {
            throw new ApiException(400, "INVALID_RULE", "autoPay 取值非法: " + autoPay);
        }
        normalized.setAutoPay(autoPay);
        if (config.getPayDelayMs() < 0 || config.getCloseAfterMs() < 0) {
            throw new ApiException(400, "INVALID_RULE", "payDelayMs 与 closeAfterMs 不能为负数");
        }
        normalized.setPayDelayMs(config.getPayDelayMs());
        normalized.setCloseAfterMs(config.getCloseAfterMs());
        String refundStatus = config.getRefundDefaultStatus() == null
                ? "PROCESSING" : config.getRefundDefaultStatus();
        if (!REFUND_STATUS_VALUES.contains(refundStatus)) {
            throw new ApiException(400, "INVALID_RULE", "refundDefaultStatus 取值非法: " + refundStatus);
        }
        normalized.setRefundDefaultStatus(refundStatus);

        RuleConfig.NotifyRuleConfig notify = config.getNotify() == null
                ? new RuleConfig.NotifyRuleConfig() : config.getNotify();
        if (notify.getDelayMs() < 0 || notify.getMaxAttempts() < 0 || notify.getDuplicateTimes() < 0) {
            throw new ApiException(400, "INVALID_RULE", "notify 的 delayMs、maxAttempts、duplicateTimes 不能为负数");
        }
        String tamper = notify.getTamper() == null ? "none" : notify.getTamper();
        if (!TAMPER_VALUES.contains(tamper)) {
            throw new ApiException(400, "INVALID_RULE", "notify.tamper 取值非法: " + tamper);
        }
        RuleConfig.NotifyRuleConfig normalizedNotify = new RuleConfig.NotifyRuleConfig();
        normalizedNotify.setDelayMs(notify.getDelayMs());
        normalizedNotify.setMaxAttempts(notify.getMaxAttempts());
        normalizedNotify.setDuplicateTimes(notify.getDuplicateTimes());
        normalizedNotify.setDrop(notify.isDrop());
        normalizedNotify.setTamper(tamper);
        normalized.setNotify(normalizedNotify);
        return normalized;
    }
}
