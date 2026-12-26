package com.wechatpaysim.domain.dto;

public record PrepayCommand(
        String tradeType,
        String appId,
        String mchId,
        String description,
        String outTradeNo,
        String timeExpire,
        String attach,
        String notifyUrl,
        Integer amountTotal,
        String currency,
        String payerOpenid) {
}
