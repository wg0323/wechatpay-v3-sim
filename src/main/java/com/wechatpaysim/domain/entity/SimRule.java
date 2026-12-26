package com.wechatpaysim.domain.entity;

import lombok.Data;

/**
 * 场景规则记录。
 */
@Data
public class SimRule {
    private String id;
    private String projectId;
    private String mchId;
    private String prefix;
    private String configJson;
    private long createTime;
    private long updateTime;
}
