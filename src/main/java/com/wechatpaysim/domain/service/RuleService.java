package com.wechatpaysim.domain.service;

import com.wechatpaysim.domain.entity.RuleConfig;

public interface RuleService {

    RuleConfig resolveRule(String projectId, String mchId, String outTradeNo);

    RuleConfig parse(String json);

    RuleConfig saveRule(String projectId, String mchId, String prefix, RuleConfig config);

    int deleteRule(String projectId, String mchId, String prefix);

    int deleteRulesByMerchant(String projectId, String mchId);

    void deleteAllRules(String projectId);
}
