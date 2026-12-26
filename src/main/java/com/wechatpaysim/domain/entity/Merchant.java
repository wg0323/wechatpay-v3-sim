package com.wechatpaysim.domain.entity;

import lombok.Data;

/**
 * 商户及其密钥材料，一个商户号全局唯一归属一个项目。
 */
@Data
public class Merchant {
    private String id;
    private String projectId;
    private String appId;
    private String mchId;
    private String merchantSerialNo;
    private String merchantPrivateKey;
    private String merchantPublicKey;
    private String apiV3Key;
    private String platformPublicKeyId;
    private String platformPrivateKey;
    private String platformPublicKey;
    private long createTime;
    private long updateTime;
}
