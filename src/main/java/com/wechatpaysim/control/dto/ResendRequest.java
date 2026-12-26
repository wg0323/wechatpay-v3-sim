package com.wechatpaysim.control.dto;

import lombok.Data;

@Data
public class ResendRequest {
    private String tamper;
    private Integer duplicateTimes;
}
