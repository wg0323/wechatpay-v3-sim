package com.wechatpaysim.protocol.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class RefundRequest {
    @JsonProperty("out_trade_no")
    private String outTradeNo;
    @JsonProperty("transaction_id")
    private String transactionId;
    @JsonProperty("out_refund_no")
    private String outRefundNo;
    private String reason;
    @JsonProperty("notify_url")
    private String notifyUrl;
    private Amount amount;

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Amount {
        private Integer refund;
        private Integer total;
        private String currency;
    }
}
