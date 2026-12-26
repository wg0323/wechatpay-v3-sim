package com.wechatpaysim.protocol.support;

import com.wechatpaysim.domain.entity.PayTransaction;
import com.wechatpaysim.domain.entity.Refund;
import com.wechatpaysim.util.TimeUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 组装微信支付协议对象（查询应答与通知解密后的 resource 共用）。
 */
public final class WechatPayloadBuilder {

    private WechatPayloadBuilder() {
    }

    public static Map<String, Object> transactionResponse(PayTransaction tx) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("appid", tx.getAppId());
        result.put("mchid", tx.getMchId());
        result.put("out_trade_no", tx.getOutTradeNo());
        if (tx.getTransactionId() != null) {
            result.put("transaction_id", tx.getTransactionId());
        }
        result.put("trade_type", tx.getTradeType());
        result.put("trade_state", tx.getTradeState());
        result.put("trade_state_desc", tradeStateDesc(tx.getTradeState()));
        if ("SUCCESS".equals(tx.getTradeState())) {
            result.put("bank_type", "OTHERS");
        }
        if (tx.getAttach() != null) {
            result.put("attach", tx.getAttach());
        }
        if (tx.getSuccessTime() != null) {
            result.put("success_time", tx.getSuccessTime());
        }
        if (tx.getPayerOpenid() != null) {
            Map<String, Object> payer = new LinkedHashMap<>();
            payer.put("openid", tx.getPayerOpenid());
            result.put("payer", payer);
        }
        Map<String, Object> amount = new LinkedHashMap<>();
        amount.put("total", tx.getAmountTotal());
        if (tx.getPayerTotal() != null) {
            amount.put("payer_total", tx.getPayerTotal());
        }
        amount.put("currency", tx.getCurrency());
        if (tx.getPayerTotal() != null) {
            amount.put("payer_currency", tx.getCurrency());
        }
        result.put("amount", amount);
        return result;
    }

    public static Map<String, Object> refundResponse(Refund refund) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("refund_id", refund.getRefundId());
        result.put("out_refund_no", refund.getOutRefundNo());
        result.put("transaction_id", refund.getTransactionId());
        result.put("out_trade_no", refund.getOutTradeNo());
        result.put("channel", "ORIGINAL");
        result.put("user_received_account", "支付用户零钱");
        if (refund.getSuccessTime() != null) {
            result.put("success_time", refund.getSuccessTime());
        }
        result.put("create_time", TimeUtils.format(refund.getCreateTime()));
        result.put("status", refund.getStatus());
        result.put("funds_account", "UNSETTLED");
        Map<String, Object> amount = new LinkedHashMap<>();
        amount.put("total", refund.getAmountTotal());
        amount.put("refund", refund.getAmountRefund());
        amount.put("payer_total", refund.getAmountPayerTotal());
        amount.put("payer_refund", refund.getAmountPayerRefund());
        amount.put("currency", refund.getCurrency());
        result.put("amount", amount);
        return result;
    }

    private static String tradeStateDesc(String tradeState) {
        return switch (tradeState) {
            case "SUCCESS" -> "支付成功";
            case "CLOSED" -> "订单已关闭";
            case "NOTPAY" -> "订单未支付";
            default -> tradeState;
        };
    }
}
