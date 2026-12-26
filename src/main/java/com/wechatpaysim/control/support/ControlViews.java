package com.wechatpaysim.control.support;

import com.wechatpaysim.domain.entity.Merchant;
import com.wechatpaysim.domain.entity.NotifyAttempt;
import com.wechatpaysim.domain.entity.NotifyTask;
import com.wechatpaysim.domain.entity.PayTransaction;
import com.wechatpaysim.domain.entity.Refund;
import com.wechatpaysim.util.TimeUtils;

import java.util.LinkedHashMap;
import java.util.Map;

public final class ControlViews {

    private ControlViews() {
    }

    public static Map<String, Object> merchantFixture(Merchant merchant) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("appId", merchant.getAppId());
        view.put("mchId", merchant.getMchId());
        view.put("merchantSerialNo", merchant.getMerchantSerialNo());
        view.put("wechatpayPublicKeyId", merchant.getPlatformPublicKeyId());
        view.put("apiV3Key", merchant.getApiV3Key());
        view.put("merchantPrivateKey", merchant.getMerchantPrivateKey());
        view.put("merchantPublicKey", merchant.getMerchantPublicKey());
        view.put("wechatpayPublicKey", merchant.getPlatformPublicKey());
        return view;
    }

    public static Map<String, Object> order(PayTransaction tx) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("outTradeNo", tx.getOutTradeNo());
        view.put("mchId", tx.getMchId());
        view.put("appId", tx.getAppId());
        view.put("tradeType", tx.getTradeType());
        view.put("description", tx.getDescription());
        view.put("attach", tx.getAttach());
        view.put("notifyUrl", tx.getNotifyUrl());
        view.put("amountTotal", tx.getAmountTotal());
        view.put("payerTotal", tx.getPayerTotal());
        view.put("currency", tx.getCurrency());
        view.put("payerOpenid", tx.getPayerOpenid());
        view.put("tradeState", tx.getTradeState());
        view.put("prepayId", tx.getPrepayId());
        view.put("transactionId", tx.getTransactionId());
        view.put("successTime", tx.getSuccessTime());
        view.put("createTime", TimeUtils.format(tx.getCreateTime()));
        view.put("updateTime", TimeUtils.format(tx.getUpdateTime()));
        return view;
    }

    public static Map<String, Object> refund(Refund refund) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("outTradeNo", refund.getOutTradeNo());
        view.put("outRefundNo", refund.getOutRefundNo());
        view.put("refundId", refund.getRefundId());
        view.put("transactionId", refund.getTransactionId());
        view.put("mchId", refund.getMchId());
        view.put("status", refund.getStatus());
        view.put("reason", refund.getReason());
        view.put("notifyUrl", refund.getNotifyUrl());
        view.put("amountRefund", refund.getAmountRefund());
        view.put("amountTotal", refund.getAmountTotal());
        view.put("amountPayerTotal", refund.getAmountPayerTotal());
        view.put("amountPayerRefund", refund.getAmountPayerRefund());
        view.put("currency", refund.getCurrency());
        view.put("successTime", refund.getSuccessTime());
        view.put("createTime", TimeUtils.format(refund.getCreateTime()));
        view.put("updateTime", TimeUtils.format(refund.getUpdateTime()));
        return view;
    }

    public static Map<String, Object> task(NotifyTask task) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("callbackId", task.getId());
        view.put("notificationId", task.getNotificationId());
        view.put("bizType", task.getBizType());
        view.put("outTradeNo", task.getOutTradeNo());
        view.put("outRefundNo", task.getOutRefundNo());
        view.put("url", task.getNotifyUrl());
        view.put("eventType", task.getEventType());
        view.put("status", task.getStatus());
        view.put("tamper", task.getTamper());
        view.put("attempts", task.getAttempts());
        view.put("maxAttempts", task.getMaxAttempts());
        view.put("nextRunAt", task.getNextRunAt());
        view.put("duplicateOf", task.getDuplicateOf());
        view.put("createTime", TimeUtils.format(task.getCreateTime()));
        return view;
    }

    public static Map<String, Object> attempt(NotifyAttempt attempt) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", attempt.getId());
        view.put("callbackId", attempt.getTaskId());
        view.put("attemptNo", attempt.getAttemptNo());
        view.put("url", attempt.getUrl());
        view.put("httpStatus", attempt.getHttpStatus());
        view.put("durationMs", attempt.getDurationMs());
        view.put("errorMessage", attempt.getErrorMessage());
        view.put("requestHeaders", attempt.getRequestHeaders());
        view.put("requestBody", attempt.getRequestBody());
        view.put("responseBody", attempt.getResponseBody());
        view.put("createTime", TimeUtils.format(attempt.getCreateTime()));
        return view;
    }
}
