package com.wechatpaysim.domain.service;

import com.wechatpaysim.domain.dto.ProjectCreated;
import com.wechatpaysim.domain.entity.Project;

import java.util.Optional;

public interface ProjectService {

    ProjectCreated createProject(String projectKey);

    String rotateToken(String projectKey);

    Optional<Project> authenticate(String projectKey, String token);

    Project requireByKey(String projectKey);

    void resetProject(String projectId);

    int countProjects();
}
