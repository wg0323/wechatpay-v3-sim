package com.wechatpaysim.protocol.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wechatpaysim.crypto.RsaUtils;
import com.wechatpaysim.domain.entity.Merchant;
import com.wechatpaysim.util.HashUtils;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class ProtocolResponder {

    private static final MediaType JSON_UTF8 = MediaType.parseMediaType("application/json;charset=utf-8");

    private final ObjectMapper objectMapper;

    public ResponseEntity<byte[]> ok(Merchant merchant, Object body) {
        return build(merchant, 200, body);
    }

    public ResponseEntity<byte[]> noContent(Merchant merchant) {
        return build(merchant, 204, new byte[0]);
    }

    public ResponseEntity<byte[]> error(Merchant merchant, int status, String code, String message, Object detail) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        if (detail != null) {
            body.put("detail", detail);
        }
        return build(merchant, status, body);
    }

    public void writeError(HttpServletResponse response, Merchant merchant, int status, String code,
                           String message, Object detail) throws IOException {
        ResponseEntity<byte[]> entity = error(merchant, status, code, message, detail);
        response.setStatus(status);
        entity.getHeaders().forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
        byte[] body = entity.getBody();
        if (body != null) {
            response.getOutputStream().write(body);
        }
        response.flushBuffer();
    }

    private ResponseEntity<byte[]> build(Merchant merchant, int status, Object body) {
        byte[] bytes;
        try {
            bytes = body instanceof byte[] raw ? raw : objectMapper.writeValueAsBytes(body);
        } catch (JsonProcessingException e) {
            log.error("协议响应序列化失败", e);
            bytes = "{\"code\":\"SYSTEM_ERROR\",\"message\":\"系统异常\"}".getBytes(StandardCharsets.UTF_8);
            status = 500;
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(JSON_UTF8);
        headers.set("Request-ID", HashUtils.randomHex(16));
        if (merchant != null) {
            String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
            String nonce = HashUtils.randomHex(16);
            String content = timestamp + "\n" + nonce + "\n" + new String(bytes, StandardCharsets.UTF_8) + "\n";
            PrivateKey privateKey = RsaUtils.parsePrivateKey(merchant.getPlatformPrivateKey());
            headers.set("Wechatpay-Signature", RsaUtils.sign(content, privateKey));
            headers.set("Wechatpay-Timestamp", timestamp);
            headers.set("Wechatpay-Nonce", nonce);
            headers.set("Wechatpay-Serial", merchant.getPlatformPublicKeyId());
            headers.set("Wechatpay-Signature-Type", "WECHATPAY2-SHA256-RSA2048");
        }
        return ResponseEntity.status(status).headers(headers).body(bytes);
    }
}
