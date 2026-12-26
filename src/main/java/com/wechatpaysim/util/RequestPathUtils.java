package com.wechatpaysim.util;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * 计算与 Spring MVC 路由一致的安全判定路径：百分号解码、去掉矩阵参数、清理重复斜杠与点段。
 */
public final class RequestPathUtils {

    private static final Pattern MATRIX_PARAMS = Pattern.compile(";[^/]*");

    private RequestPathUtils() {
    }

    public static String normalizedPath(HttpServletRequest request) {
        String raw = request.getRequestURI();
        String decoded;
        try {
            decoded = UriUtils.decode(raw, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return raw;
        }
        String withoutMatrix = MATRIX_PARAMS.matcher(decoded).replaceAll("");
        return StringUtils.cleanPath(withoutMatrix);
    }
}
