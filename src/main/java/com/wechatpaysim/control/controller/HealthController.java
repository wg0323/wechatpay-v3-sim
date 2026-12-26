package com.wechatpaysim.control.controller;

import com.wechatpaysim.config.SimProperties;
import com.wechatpaysim.domain.service.ProjectService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/__sim")
@RequiredArgsConstructor
public class HealthController {

    private final ProjectService projectService;
    private final SimProperties properties;

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "UP");
        result.put("version", "0.1.0");
        result.put("keyMode", properties.getKeyMode());
        result.put("projects", projectService.countProjects());
        return result;
    }
}
