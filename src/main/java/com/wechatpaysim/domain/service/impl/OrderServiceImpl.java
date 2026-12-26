package com.wechatpaysim.domain.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wechatpaysim.domain.dto.PrepayCommand;
import com.wechatpaysim.domain.entity.Merchant;
import com.wechatpaysim.domain.entity.PayTransaction;
import com.wechatpaysim.domain.entity.RuleConfig;
import com.wechatpaysim.domain.service.AuditService;
import com.wechatpaysim.domain.service.OrderService;
import com.wechatpaysim.domain.service.RuleService;
import com.wechatpaysim.exception.ApiException;
import com.wechatpaysim.notify.service.NotifyService;
import com.wechatpaysim.protocol.exception.ProtocolException;
import com.wechatpaysim.store.repository.OrderRepository;
import com.wechatpaysim.util.HashUtils;
import com.wechatpaysim.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private static final String STATE_NOTPAY = "NOTPAY";
    private static final String STATE_SUCCESS = "SUCCESS";
    private static final String STATE_CLOSED = "CLOSED";
    private static final String TRADE_TYPE_JSAPI = "JSAPI";
    private static final String AUTO_PAY_IMMEDIATE = "immediate";
    private static final Pattern OUT_TRADE_NO_PATTERN = Pattern.compile("[A-Za-z0-9_\\-|*@]{1,32}");
    private static final String CURRENCY_CNY = "CNY";

    private final OrderRepository orderRepository;
    private final RuleService ruleService;
    private final NotifyService notifyService;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;
    private final Object orderLock = new Object();

    @Override
    @Transactional
    public String prepay(Merchant merchant, PrepayCommand command) {
        synchronized (orderLock) {
            return prepayInternal(merchant, command);
        }
    }

    private String prepayInternal(Merchant merchant, PrepayCommand command) {
        validatePrepay(merchant, command);
        String currency = normalizeCurrency(command.currency());
        String append = command.attach();
        String openid = TRADE_TYPE_JSAPI.equals(command.tradeType()) ? command.payerOpenid() : null;

        PayTransaction existing = orderRepository
                .findByMchIdAndOutTradeNo(merchant.getMchId(), command.outTradeNo()).orElse(null);
        if (existing != null) {
            boolean same = Objects.equals(existing.getTradeType(), command.tradeType())
                    && Objects.equals(existing.getAppId(), command.appId())
                    && Objects.equals(existing.getDescription(), command.description())
                    && Objects.equals(existing.getNotifyUrl(), command.notifyUrl())
                    && existing.getAmountTotal() == command.amountTotal()
                    && Objects.equals(existing.getCurrency(), currency)
                    && Objects.equals(existing.getPayerOpenid(), openid)
                    && Objects.equals(existing.getAttach(), append);
            if (!same) {
                throw new ProtocolException(400, "OUT_TRADE_NO_USED", "商户订单号重复");
            }
            if (STATE_SUCCESS.equals(existing.getTradeState())) {
                throw new ProtocolException(400, "ORDERPAID", "订单已支付");
            }
            if (STATE_CLOSED.equals(existing.getTradeState())) {
                throw new ProtocolException(400, "ORDER_CLOSED", "订单已关闭");
            }
            return existing.getPrepayId();
        }

        long now = System.currentTimeMillis();
        RuleConfig rule = ruleService.resolveRule(merchant.getProjectId(), merchant.getMchId(), command.outTradeNo());
        PayTransaction tx = new PayTransaction();
        tx.setId(HashUtils.randomHex(16));
        tx.setProjectId(merchant.getProjectId());
        tx.setMchId(merchant.getMchId());
        tx.setAppId(command.appId());
        tx.setOutTradeNo(command.outTradeNo());
        tx.setTradeType(command.tradeType());
        tx.setDescription(command.description());
        tx.setAttach(append);
        tx.setNotifyUrl(command.notifyUrl());
        tx.setAmountTotal(command.amountTotal());
        tx.setCurrency(currency);
        tx.setPayerOpenid(openid);
        tx.setTradeState(STATE_NOTPAY);
        tx.setPrepayId("wx" + HashUtils.randomDigits(26));
        tx.setRuleSnapshot(writeJson(rule));
        if (AUTO_PAY_IMMEDIATE.equals(rule.getAutoPay())) {
            tx.setAutoPayDueAt(now + rule.getPayDelayMs());
        }
        if (rule.getCloseAfterMs() > 0) {
            tx.setCloseDueAt(now + rule.getCloseAfterMs());
        }
        tx.setCreateTime(now);
        tx.setUpdateTime(now);
        orderRepository.insert(tx);
        log.info("创建支付订单 mchId={} outTradeNo={} tradeType={}", tx.getMchId(), tx.getOutTradeNo(),
                tx.getTradeType());
        return tx.getPrepayId();
    }

    @Override
    public PayTransaction queryByOutTradeNo(Merchant merchant, String outTradeNo) {
        return orderRepository.findByMchIdAndOutTradeNo(merchant.getMchId(), outTradeNo)
                .orElseThrow(() -> new ProtocolException(404, "ORDER_NOT_EXIST", "订单不存在"));
    }

    @Override
    public PayTransaction queryByTransactionId(Merchant merchant, String transactionId) {
        return orderRepository.findByMchIdAndTransactionId(merchant.getMchId(), transactionId)
                .orElseThrow(() -> new ProtocolException(404, "ORDER_NOT_EXIST", "订单不存在"));
    }

    @Override
    @Transactional
    public void closeByProtocol(Merchant merchant, String outTradeNo, String bodyMchId) {
        if (!merchant.getMchId().equals(bodyMchId)) {
            throw new ProtocolException(400, "PARAM_ERROR", "mchid 与请求签名商户号不一致");
        }
        PayTransaction tx = orderRepository.findByMchIdAndOutTradeNo(merchant.getMchId(), outTradeNo)
                .orElseThrow(() -> new ProtocolException(404, "ORDER_NOT_EXIST", "订单不存在"));
        if (STATE_SUCCESS.equals(tx.getTradeState())) {
            throw new ProtocolException(400, "ORDERPAID", "订单已支付，不能发起关单");
        }
        if (STATE_CLOSED.equals(tx.getTradeState())) {
            throw new ProtocolException(400, "ORDER_CLOSED", "订单已关闭");
        }
        if (orderRepository.markClosed(tx.getId(), System.currentTimeMillis()) != 1) {
            PayTransaction latest = orderRepository.findByMchIdAndOutTradeNo(merchant.getMchId(), outTradeNo)
                    .orElseThrow(() -> new ProtocolException(404, "ORDER_NOT_EXIST", "订单不存在"));
            if (STATE_SUCCESS.equals(latest.getTradeState())) {
                throw new ProtocolException(400, "ORDERPAID", "订单已支付，不能发起关单");
            }
            throw new ProtocolException(400, "ORDER_CLOSED", "订单已关闭");
        }
    }

    @Override
    public List<PayTransaction> listByProject(String projectId) {
        return orderRepository.findByProjectId(projectId);
    }

    @Override
    public PayTransaction getProjectOrder(String projectId, String outTradeNo, String mchId) {
        return resolveProjectOrder(projectId, outTradeNo, mchId);
    }

    private PayTransaction resolveProjectOrder(String projectId, String outTradeNo, String mchId) {
        if (mchId != null && !mchId.isBlank()) {
            return orderRepository.findByProjectIdAndMchIdAndOutTradeNo(projectId, mchId, outTradeNo)
                    .orElseThrow(() -> new ApiException(404, "ORDER_NOT_FOUND", "订单不存在: " + outTradeNo));
        }
        List<PayTransaction> matches = orderRepository.findByProjectIdAndOutTradeNo(projectId, outTradeNo);
        if (matches.isEmpty()) {
            throw new ApiException(404, "ORDER_NOT_FOUND", "订单不存在: " + outTradeNo);
        }
        if (matches.size() > 1) {
            throw new ApiException(409, "AMBIGUOUS_ORDER",
                    "该项目存在多个商户使用相同 out_trade_no，请通过 mchId 参数指定");
        }
        return matches.get(0);
    }

    @Override
    @Transactional
    public PayTransaction manualPay(String projectId, String outTradeNo, String mchId) {
        PayTransaction tx = resolveProjectOrder(projectId, outTradeNo, mchId);
        if (!STATE_NOTPAY.equals(tx.getTradeState())) {
            throw new ApiException(409, "INVALID_STATE", "当前订单状态不能推进为已支付: " + tx.getTradeState());
        }
        if (!doPay(tx)) {
            throw new ApiException(409, "INVALID_STATE", "订单状态已变化，请重试");
        }
        auditService.record(projectId, "MANUAL_PAY", outTradeNo, Map.of("outTradeNo", outTradeNo));
        return orderRepository.findByMchIdAndOutTradeNo(tx.getMchId(), outTradeNo).orElseThrow();
    }

    @Override
    @Transactional
    public PayTransaction manualClose(String projectId, String outTradeNo, String mchId) {
        PayTransaction tx = resolveProjectOrder(projectId, outTradeNo, mchId);
        if (!STATE_NOTPAY.equals(tx.getTradeState())) {
            throw new ApiException(409, "INVALID_STATE", "当前订单状态不能关闭: " + tx.getTradeState());
        }
        if (orderRepository.markClosed(tx.getId(), System.currentTimeMillis()) != 1) {
            throw new ApiException(409, "INVALID_STATE", "订单状态已变化，请重试");
        }
        auditService.record(projectId, "MANUAL_CLOSE", outTradeNo, Map.of("outTradeNo", outTradeNo));
        return orderRepository.findByMchIdAndOutTradeNo(tx.getMchId(), outTradeNo).orElseThrow();
    }

    @Override
    public PayTransaction manualFail(String projectId, String outTradeNo, String mchId) {
        PayTransaction tx = resolveProjectOrder(projectId, outTradeNo, mchId);
        auditService.record(projectId, "MANUAL_FAIL", outTradeNo,
                Map.of("outTradeNo", outTradeNo, "tradeState", tx.getTradeState()));
        return tx;
    }

    @Override
    @Transactional
    public void processDueActions() {
        long now = System.currentTimeMillis();
        for (PayTransaction tx : orderRepository.findDueAutoPay(now)) {
            try {
                if (doPay(tx)) {
                    log.info("规则自动支付成功 outTradeNo={}", tx.getOutTradeNo());
                }
            } catch (Exception e) {
                log.warn("自动支付处理失败 outTradeNo={}", tx.getOutTradeNo(), e);
            }
        }
        long closeNow = System.currentTimeMillis();
        for (PayTransaction tx : orderRepository.findDueClose(closeNow)) {
            try {
                if (orderRepository.markClosed(tx.getId(), System.currentTimeMillis()) == 1) {
                    log.info("规则定时关单成功 outTradeNo={}", tx.getOutTradeNo());
                }
            } catch (Exception e) {
                log.warn("定时关单处理失败 outTradeNo={}", tx.getOutTradeNo(), e);
            }
        }
    }

    private boolean doPay(PayTransaction tx) {
        long now = System.currentTimeMillis();
        String transactionId = "420000" + HashUtils.randomDigits(22);
        String successTime = TimeUtils.format(now);
        if (orderRepository.markPaid(tx.getId(), transactionId, successTime, tx.getAmountTotal(), now) != 1) {
            return false;
        }
        tx.setTradeState(STATE_SUCCESS);
        tx.setTransactionId(transactionId);
        tx.setSuccessTime(successTime);
        tx.setPayerTotal(tx.getAmountTotal());
        tx.setAutoPayDueAt(null);
        tx.setCloseDueAt(null);
        tx.setUpdateTime(now);
        notifyService.enqueuePayNotification(tx);
        return true;
    }

    private void validatePrepay(Merchant merchant, PrepayCommand command) {
        if (command == null) {
            throw paramError("请求体不能为空");
        }
        if (!merchant.getMchId().equals(command.mchId())) {
            throw paramError("mchid 与请求签名商户号不一致");
        }
        if (!merchant.getAppId().equals(command.appId())) {
            throw new ProtocolException(400, "APPID_MCHID_NOT_MATCH", "appid 和 mchid 不匹配");
        }
        if (isBlank(command.description()) || command.description().length() > 127) {
            throw paramError("description 不能为空且不超过 127 个字符");
        }
        if (command.outTradeNo() == null || !OUT_TRADE_NO_PATTERN.matcher(command.outTradeNo()).matches()) {
            throw paramError("out_trade_no 格式非法");
        }
        if (isBlank(command.notifyUrl()) || !isValidHttpUrl(command.notifyUrl())) {
            throw paramError("notify_url 必须为合法的 http/https 地址");
        }
        if (command.amountTotal() == null || command.amountTotal() <= 0) {
            throw paramError("amount.total 必须为正整数（分）");
        }
        if (!isBlank(command.currency()) && !CURRENCY_CNY.equals(command.currency())) {
            throw paramError("amount.currency 仅支持 CNY");
        }
        if (TRADE_TYPE_JSAPI.equals(command.tradeType()) && isBlank(command.payerOpenid())) {
            throw paramError("JSAPI 下单必须传 payer.openid");
        }
        if (!TRADE_TYPE_JSAPI.equals(command.tradeType()) && !"APP".equals(command.tradeType())) {
            throw paramError("不支持的 trade_type");
        }
    }

    private boolean isValidHttpUrl(String url) {
        try {
            URI uri = URI.create(url);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private ProtocolException paramError(String message) {
        return new ProtocolException(400, "PARAM_ERROR", message, Map.of("issue", message));
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String normalizeCurrency(String currency) {
        return isBlank(currency) ? CURRENCY_CNY : currency;
    }

    private String writeJson(RuleConfig rule) {
        try {
            return objectMapper.writeValueAsString(rule);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("规则序列化失败", e);
        }
    }
}
