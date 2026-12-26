package com.wechatpaysim.control.dto;

import lombok.Data;

@Data
public class CreateMerchantRequest {
    private String appId;
    private String mchId;
}
