package com.wechatpaysim.protocol.filter;

import com.wechatpaysim.config.SimProperties;
import com.wechatpaysim.crypto.RsaUtils;
import com.wechatpaysim.domain.entity.Merchant;
import com.wechatpaysim.domain.service.MerchantService;
import com.wechatpaysim.protocol.exception.ProtocolException;
import com.wechatpaysim.protocol.security.NonceCache;
import com.wechatpaysim.protocol.support.CachedBodyHttpServletRequest;
import com.wechatpaysim.protocol.support.ProtocolResponder;
import com.wechatpaysim.util.RequestPathUtils;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
@RequiredArgsConstructor
public class ProtocolAuthFilter extends OncePerRequestFilter {

    public static final String ATTR_MERCHANT = "sim.protocol.merchant";
    public static final String ATTR_BODY = "sim.protocol.body";

    private static final String AUTH_SCHEME = "WECHATPAY2-SHA256-RSA2048 ";
    private static final Pattern AUTH_PARAM_PATTERN = Pattern.compile("(\\w+)=\"([^\"]*)\"");
    private static final String SERIAL_HEADER = "Wechatpay-Serial";

    private final MerchantService merchantService;
    private final SimProperties properties;
    private final NonceCache nonceCache;
    private final ProtocolResponder responder;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = RequestPathUtils.normalizedPath(request);
        return !(path.equals("/v3") || path.startsWith("/v3/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        CachedBodyHttpServletRequest cachedRequest = new CachedBodyHttpServletRequest(request);
        Merchant merchant = (Merchant) cachedRequest.getAttribute(ATTR_MERCHANT);
        try {
            merchant = authenticate(cachedRequest);
            cachedRequest.setAttribute(ATTR_BODY, cachedRequest.getBody());
            filterChain.doFilter(cachedRequest, response);
        } catch (Exception e) {
            Merchant errorMerchant = merchant != null ? merchant
                    : (Merchant) cachedRequest.getAttribute(ATTR_MERCHANT);
            if (response.isCommitted()) {
                log.warn("协议面响应已提交，无法写入错误响应", e);
                return;
            }
            ProtocolException protocolException = findCause(e, ProtocolException.class);
            if (protocolException != null) {
                responder.writeError(response, errorMerchant, protocolException.getStatus(),
                        protocolException.getCode(), protocolException.getMessage(), protocolException.getDetail());
                return;
            }
            if (findCause(e, NoResourceFoundException.class) != null) {
                responder.writeError(response, errorMerchant, 404, "INVALID_REQUEST", "接口不存在", null);
                return;
            }
            if (findCause(e, HttpRequestMethodNotSupportedException.class) != null) {
                responder.writeError(response, errorMerchant, 405, "INVALID_REQUEST", "请求方法不支持", null);
                return;
            }
            log.error("协议面请求处理异常 {} {}", request.getMethod(), request.getRequestURI(), e);
            responder.writeError(response, errorMerchant, 500, "SYSTEM_ERROR", "系统异常，请稍后重试", null);
        }
    }

    private <T extends Throwable> T findCause(Throwable throwable, Class<T> type) {
        Throwable current = throwable;
        while (current != null) {
            if (type.isInstance(current)) {
                return type.cast(current);
            }
            current = current.getCause();
        }
        return null;
    }

    private Merchant authenticate(HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith(AUTH_SCHEME)) {
            throw new ProtocolException(401, "SIGN_ERROR", "缺少或非法的 Authorization 头");
        }
        Map<String, String> params = parseAuthParams(authorization.substring(AUTH_SCHEME.length()));
        String mchid = params.get("mchid");
        String nonce = params.get("nonce_str");
        String signature = params.get("signature");
        String timestamp = params.get("timestamp");
        String serialNo = params.get("serial_no");
        if (isBlank(mchid) || isBlank(nonce) || isBlank(signature) || isBlank(timestamp) || isBlank(serialNo)) {
            throw new ProtocolException(401, "SIGN_ERROR", "Authorization 参数不完整");
        }
        Merchant merchant = merchantService.findByMchId(mchid)
                .orElseThrow(() -> new ProtocolException(401, "SIGN_ERROR", "商户号未登记或签名错误"));
        request.setAttribute(ATTR_MERCHANT, merchant);
        if (!merchant.getMerchantSerialNo().equals(serialNo)) {
            throw new ProtocolException(401, "SIGN_ERROR", "商户证书序列号不匹配");
        }
        long requestTimestamp;
        try {
            requestTimestamp = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            throw new ProtocolException(401, "SIGN_ERROR", "时间戳格式错误");
        }
        int tolerance = properties.getAuth().getTimestampToleranceSeconds();
        if (tolerance > 0) {
            long nowSeconds = System.currentTimeMillis() / 1000;
            if (Math.abs(nowSeconds - requestTimestamp) > tolerance) {
                throw new ProtocolException(401, "SIGN_ERROR", "时间戳已过期");
            }
        }
        if (!nonceCache.tryUse(mchid + ":" + nonce)) {
            throw new ProtocolException(401, "SIGN_ERROR", "请求随机串重复");
        }
        String body = new String(((CachedBodyHttpServletRequest) request).getBody(), StandardCharsets.UTF_8);
        String url = request.getRequestURI();
        if (request.getQueryString() != null && !request.getQueryString().isEmpty()) {
            url = url + "?" + request.getQueryString();
        }
        String message = request.getMethod() + "\n" + url + "\n" + timestamp + "\n" + nonce + "\n" + body + "\n";
        PublicKey publicKey = RsaUtils.parsePublicKey(merchant.getMerchantPublicKey());
        if (!RsaUtils.verify(message, signature, publicKey)) {
            throw new ProtocolException(401, "SIGN_ERROR", "签名验证失败");
        }
        String wechatpaySerial = request.getHeader(SERIAL_HEADER);
        if (!merchant.getPlatformPublicKeyId().equals(wechatpaySerial)) {
            throw new ProtocolException(400, "PARAM_ERROR", "平台证书序列号 Wechatpay-Serial 错误");
        }
        return merchant;
    }

    private Map<String, String> parseAuthParams(String text) {
        Map<String, String> params = new HashMap<>();
        Matcher matcher = AUTH_PARAM_PATTERN.matcher(text);
        while (matcher.find()) {
            params.put(matcher.group(1), matcher.group(2));
        }
        return params;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
