package com.wechatpaysim.control.dto;

import com.wechatpaysim.domain.entity.RuleConfig;
import lombok.Data;

@Data
public class RuleUpdateRequest {
    private String mchId;
    private String prefix;
    private String autoPay;
    private Long payDelayMs;
    private Long closeAfterMs;
    private String refundDefaultStatus;
    private RuleConfig.NotifyRuleConfig notify;
}
