package com.wechatpaysim.control.controller;

import com.wechatpaysim.control.dto.CreateMerchantRequest;
import com.wechatpaysim.control.dto.CreateProjectRequest;
import com.wechatpaysim.control.filter.ControlAuthFilter;
import com.wechatpaysim.control.support.ControlViews;
import com.wechatpaysim.domain.dto.ProjectCreated;
import com.wechatpaysim.domain.entity.Merchant;
import com.wechatpaysim.domain.entity.Project;
import com.wechatpaysim.domain.service.MerchantService;
import com.wechatpaysim.domain.service.ProjectService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/__sim")
@RequiredArgsConstructor
public class AdminController {

    private final ProjectService projectService;
    private final MerchantService merchantService;

    @PostMapping("/admin/projects")
    public ResponseEntity<Map<String, Object>> createProject(@RequestBody CreateProjectRequest request) {
        ProjectCreated created = projectService.createProject(request == null ? null : request.getProjectKey());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("projectKey", created.project().getProjectKey());
        result.put("projectToken", created.projectToken());
        result.put("projectId", created.project().getId());
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @PostMapping("/admin/projects/{projectKey}/token")
    public Map<String, Object> rotateToken(@PathVariable("projectKey") String projectKey) {
        String token = projectService.rotateToken(projectKey);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("projectKey", projectKey);
        result.put("projectToken", token);
        return result;
    }

    @PostMapping("/admin/projects/{projectKey}/merchants")
    public ResponseEntity<Map<String, Object>> createMerchant(@PathVariable("projectKey") String projectKey,
                                                             @RequestBody CreateMerchantRequest request) {
        Project project = projectService.requireByKey(projectKey);
        Merchant merchant = merchantService.registerMerchant(project.getId(),
                request == null ? null : request.getAppId(), request == null ? null : request.getMchId());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("projectKey", projectKey);
        result.putAll(ControlViews.merchantFixture(merchant));
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @GetMapping("/fixtures")
    public Map<String, Object> fixtures(HttpServletRequest request) {
        Project project = (Project) request.getAttribute(ControlAuthFilter.ATTR_PROJECT);
        List<Map<String, Object>> merchants = new ArrayList<>();
        for (Merchant merchant : merchantService.listByProject(project.getId())) {
            merchants.add(ControlViews.merchantFixture(merchant));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("projectKey", project.getProjectKey());
        result.put("merchants", merchants);
        return result;
    }
}
