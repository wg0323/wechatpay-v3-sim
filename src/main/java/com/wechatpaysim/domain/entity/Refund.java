package com.wechatpaysim.domain.entity;

import lombok.Data;

/**
 * 退款单。
 */
@Data
public class Refund {
    private String id;
    private String projectId;
    private String mchId;
    private String outTradeNo;
    private String transactionId;
    private String outRefundNo;
    private String refundId;
    private String reason;
    private String notifyUrl;
    private int amountRefund;
    private int amountTotal;
    private int amountPayerTotal;
    private int amountPayerRefund;
    private String currency;
    private String status;
    private String successTime;
    private String ruleSnapshot;
    private long createTime;
    private long updateTime;
}
