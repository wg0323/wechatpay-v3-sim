package com.wechatpaysim.protocol.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class PrepayRequest {
    private String appid;
    private String mchid;
    private String description;
    @JsonProperty("out_trade_no")
    private String outTradeNo;
    @JsonProperty("time_expire")
    private String timeExpire;
    private String attach;
    @JsonProperty("notify_url")
    private String notifyUrl;
    private Amount amount;
    private Payer payer;

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Amount {
        private Integer total;
        private String currency;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Payer {
        private String openid;
    }
}
