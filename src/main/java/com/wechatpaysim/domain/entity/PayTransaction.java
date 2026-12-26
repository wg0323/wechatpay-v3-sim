package com.wechatpaysim.domain.entity;

import lombok.Data;

/**
 * 支付交易。
 */
@Data
public class PayTransaction {
    private String id;
    private String projectId;
    private String mchId;
    private String appId;
    private String outTradeNo;
    private String transactionId;
    private String tradeType;
    private String description;
    private String attach;
    private String notifyUrl;
    private int amountTotal;
    private Integer payerTotal;
    private String currency;
    private String payerOpenid;
    private String tradeState;
    private String prepayId;
    private String successTime;
    private String ruleSnapshot;
    private Long autoPayDueAt;
    private Long closeDueAt;
    private long createTime;
    private long updateTime;
}
