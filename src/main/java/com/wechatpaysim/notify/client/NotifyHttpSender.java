package com.wechatpaysim.notify.client;

import com.wechatpaysim.config.SimProperties;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Dns;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
public class NotifyHttpSender {

    private final OkHttpClient baseClient;

    public NotifyHttpSender(SimProperties properties) {
        int timeoutMs = properties.getNotify().getTimeoutMs();
        this.baseClient = new OkHttpClient.Builder()
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .build();
    }

    public NotifyHttpResult send(String url, Map<String, String> headers, String body,
                                 List<InetAddress> pinnedAddresses) {
        long start = System.currentTimeMillis();
        Dns pinnedDns = hostname -> pinnedAddresses;
        OkHttpClient client = baseClient.newBuilder().dns(pinnedDns).build();
        Request.Builder builder = new Request.Builder().url(url);
        headers.forEach(builder::header);
        RequestBody requestBody = RequestBody.create(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Request request = builder.post(requestBody).build();
        try (Response response = client.newCall(request).execute()) {
            ResponseBody responseBody = response.body();
            String text = responseBody == null ? null : responseBody.string();
            if (text != null && text.length() > 4000) {
                text = text.substring(0, 4000);
            }
            return new NotifyHttpResult(response.code(), text, System.currentTimeMillis() - start, null);
        } catch (IOException | RuntimeException e) {
            log.debug("通知投递请求异常 url={} error={}", url, e.getMessage());
            return new NotifyHttpResult(null, null, System.currentTimeMillis() - start, e.getMessage());
        }
    }
}
