package com.wechatpaysim.domain.entity;

import lombok.Data;

/**
 * 项目（租户边界）。
 */
@Data
public class Project {
    private String id;
    private String projectKey;
    private String projectTokenHash;
    private long createTime;
    private long updateTime;
}
