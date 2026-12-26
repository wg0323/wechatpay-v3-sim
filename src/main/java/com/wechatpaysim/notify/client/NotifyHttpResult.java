package com.wechatpaysim.notify.client;

public record NotifyHttpResult(Integer status, String body, long durationMs, String errorMessage) {

    public boolean isSuccess() {
        return errorMessage == null && status != null && (status == 200 || status == 204);
    }
}
