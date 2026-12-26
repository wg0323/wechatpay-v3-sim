package com.wechatpaysim.control.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wechatpaysim.config.SimProperties;
import com.wechatpaysim.domain.entity.Project;
import com.wechatpaysim.domain.service.ProjectService;
import com.wechatpaysim.util.RequestPathUtils;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Component
@RequiredArgsConstructor
public class ControlAuthFilter extends OncePerRequestFilter {

    public static final String ATTR_PROJECT = "sim.control.project";

    private static final String HEALTH_PATH = "/__sim/health";
    private static final String ADMIN_PREFIX = "/__sim/admin/";

    private final SimProperties properties;
    private final ProjectService projectService;
    private final ObjectMapper objectMapper;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = decodedPath(request);
        return !(path.equals("/__sim") || path.startsWith("/__sim/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String path = decodedPath(request);
        if (HEALTH_PATH.equals(path)) {
            filterChain.doFilter(request, response);
            return;
        }
        if (path.startsWith(ADMIN_PREFIX)) {
            if (!checkAdmin(request, response)) {
                return;
            }
            filterChain.doFilter(request, response);
            return;
        }
        if (!authenticateProject(request, response)) {
            return;
        }
        filterChain.doFilter(request, response);
    }

    private String decodedPath(HttpServletRequest request) {
        return RequestPathUtils.normalizedPath(request);
    }

    private boolean checkAdmin(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String adminToken = properties.getAdminToken();
        if (adminToken == null || adminToken.isBlank()) {
            writeError(response, 503, "ADMIN_DISABLED", "未配置 SIM_ADMIN_TOKEN，管理员接口不可用");
            return false;
        }
        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.equals("Bearer " + adminToken)) {
            writeError(response, 401, "UNAUTHORIZED", "管理员令牌缺失或错误");
            return false;
        }
        return true;
    }

    private boolean authenticateProject(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String projectKey = request.getHeader("X-Sim-Project");
        String token = request.getHeader("X-Sim-Token");
        Optional<Project> project = projectService.authenticate(projectKey, token);
        if (project.isEmpty()) {
            writeError(response, 401, "UNAUTHORIZED", "项目令牌缺失或错误");
            return false;
        }
        request.setAttribute(ATTR_PROJECT, project.get());
        return true;
    }

    private void writeError(HttpServletResponse response, int status, String code, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(objectMapper.writeValueAsString(Map.of("error", code, "message", message)));
        response.flushBuffer();
    }
}
