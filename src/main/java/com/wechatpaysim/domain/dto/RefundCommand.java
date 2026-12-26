package com.wechatpaysim.domain.dto;

public record RefundCommand(
        String mchId,
        String outTradeNo,
        String transactionId,
        String outRefundNo,
        String reason,
        String notifyUrl,
        Integer amountRefund,
        Integer amountTotal,
        String currency) {
}
