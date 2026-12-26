package com.wechatpaysim.domain.dto;

import com.wechatpaysim.domain.entity.Project;

public record ProjectCreated(Project project, String projectToken) {
}
