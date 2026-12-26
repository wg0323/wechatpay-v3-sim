package com.wechatpaysim.domain.service.impl;

import com.wechatpaysim.domain.dto.ProjectCreated;
import com.wechatpaysim.domain.entity.Project;
import com.wechatpaysim.domain.service.AuditService;
import com.wechatpaysim.domain.service.ProjectService;
import com.wechatpaysim.exception.ApiException;
import com.wechatpaysim.store.repository.NotifyRepository;
import com.wechatpaysim.store.repository.OrderRepository;
import com.wechatpaysim.store.repository.ProjectRepository;
import com.wechatpaysim.store.repository.RefundRepository;
import com.wechatpaysim.store.repository.RuleRepository;
import com.wechatpaysim.util.HashUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectServiceImpl implements ProjectService {

    private static final Pattern PROJECT_KEY_PATTERN = Pattern.compile("[A-Za-z0-9_-]{2,32}");

    private final ProjectRepository projectRepository;
    private final OrderRepository orderRepository;
    private final RefundRepository refundRepository;
    private final NotifyRepository notifyRepository;
    private final RuleRepository ruleRepository;
    private final AuditService auditService;

    @Override
    public synchronized ProjectCreated createProject(String projectKey) {
        if (projectKey == null || !PROJECT_KEY_PATTERN.matcher(projectKey).matches()) {
            throw new ApiException(400, "INVALID_PROJECT_KEY", "projectKey 需为 2-32 位字母、数字、下划线或短横线");
        }
        if (projectRepository.findByKey(projectKey).isPresent()) {
            throw new ApiException(409, "PROJECT_EXISTS", "项目已存在: " + projectKey);
        }
        String token = generateToken();
        long now = System.currentTimeMillis();
        Project project = new Project();
        project.setId(HashUtils.randomHex(16));
        project.setProjectKey(projectKey);
        project.setProjectTokenHash(HashUtils.sha256Hex(token));
        project.setCreateTime(now);
        project.setUpdateTime(now);
        projectRepository.insert(project);
        log.info("创建项目 projectKey={}", projectKey);
        return new ProjectCreated(project, token);
    }

    @Override
    public synchronized String rotateToken(String projectKey) {
        Project project = projectRepository.findByKey(projectKey)
                .orElseThrow(() -> new ApiException(404, "PROJECT_NOT_FOUND", "项目不存在: " + projectKey));
        String token = generateToken();
        projectRepository.updateTokenHash(project.getId(), HashUtils.sha256Hex(token), System.currentTimeMillis());
        log.info("轮换项目令牌 projectKey={}", projectKey);
        return token;
    }

    @Override
    public Optional<Project> authenticate(String projectKey, String token) {
        if (projectKey == null || token == null || projectKey.isBlank() || token.isBlank()) {
            return Optional.empty();
        }
        return projectRepository.findByKey(projectKey)
                .filter(project -> project.getProjectTokenHash().equals(HashUtils.sha256Hex(token)));
    }

    @Override
    public Project requireByKey(String projectKey) {
        return projectRepository.findByKey(projectKey)
                .orElseThrow(() -> new ApiException(404, "PROJECT_NOT_FOUND", "项目不存在: " + projectKey));
    }

    @Override
    @Transactional
    public void resetProject(String projectId) {
        notifyRepository.deleteByProjectId(projectId);
        refundRepository.deleteByProjectId(projectId);
        orderRepository.deleteByProjectId(projectId);
        ruleRepository.deleteByProjectId(projectId);
        Map<String, Object> detail = Map.of("resetAt", System.currentTimeMillis());
        auditService.record(projectId, "RESET_PROJECT", projectId, detail);
        log.info("重置项目数据 projectId={}", projectId);
    }

    @Override
    public int countProjects() {
        return projectRepository.count();
    }

    private String generateToken() {
        return "sim_" + HashUtils.randomHex(24);
    }
}
