package com.wechatpaysim.domain.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wechatpaysim.domain.dto.RefundCommand;
import com.wechatpaysim.domain.entity.Merchant;
import com.wechatpaysim.domain.entity.PayTransaction;
import com.wechatpaysim.domain.entity.Refund;
import com.wechatpaysim.domain.entity.RuleConfig;
import com.wechatpaysim.domain.service.AuditService;
import com.wechatpaysim.domain.service.RefundService;
import com.wechatpaysim.domain.service.RuleService;
import com.wechatpaysim.exception.ApiException;
import com.wechatpaysim.notify.service.NotifyService;
import com.wechatpaysim.protocol.exception.ProtocolException;
import com.wechatpaysim.store.repository.OrderRepository;
import com.wechatpaysim.store.repository.RefundRepository;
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
import java.util.Set;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class RefundServiceImpl implements RefundService {

    private static final String STATE_PROCESSING = "PROCESSING";
    private static final String STATE_SUCCESS = "SUCCESS";
    private static final String CURRENCY_CNY = "CNY";
    private static final Set<String> FINISH_STATUS = Set.of("SUCCESS", "ABNORMAL", "CLOSED");
    private static final Pattern OUT_REFUND_NO_PATTERN = Pattern.compile("[A-Za-z0-9_\\-|*@]{1,64}");

    private final RefundRepository refundRepository;
    private final OrderRepository orderRepository;
    private final RuleService ruleService;
    private final NotifyService notifyService;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;
    private final Object refundLock = new Object();

    @Override
    @Transactional
    public Refund createRefund(Merchant merchant, RefundCommand command) {
        synchronized (refundLock) {
            return createRefundInternal(merchant, command);
        }
    }

    private Refund createRefundInternal(Merchant merchant, RefundCommand command) {
        validate(merchant, command);
        String currency = normalizeCurrency(command.currency());
        PayTransaction order = resolveOrder(merchant, command);
        if (!"SUCCESS".equals(order.getTradeState())) {
            throw new ProtocolException(400, "INVALID_REQUEST", "订单未支付成功，不能申请退款");
        }
        if (!Objects.equals(command.outTradeNo(), order.getOutTradeNo())
                && command.outTradeNo() != null) {
            throw new ProtocolException(400, "PARAM_ERROR", "out_trade_no 与 transaction_id 不匹配");
        }
        if (command.amountTotal() != order.getAmountTotal()) {
            throw new ProtocolException(400, "PARAM_ERROR", "amount.total 与原订单金额不一致");
        }

        Refund existing = refundRepository
                .findByMchIdAndOutRefundNo(merchant.getMchId(), command.outRefundNo()).orElse(null);
        if (existing != null) {
            boolean same = Objects.equals(existing.getOutTradeNo(), order.getOutTradeNo())
                    && existing.getAmountRefund() == command.amountRefund()
                    && existing.getAmountTotal() == command.amountTotal()
                    && Objects.equals(existing.getCurrency(), currency)
                    && Objects.equals(existing.getReason(), command.reason())
                    && Objects.equals(existing.getNotifyUrl(), normalize(command.notifyUrl()));
            if (!same) {
                throw new ProtocolException(400, "INVALID_REQUEST", "退款单号重复且参数不一致");
            }
            return existing;
        }

        int occupied = refundRepository.sumOccupiedRefundAmount(merchant.getMchId(), order.getOutTradeNo());
        if (occupied + command.amountRefund() > order.getAmountTotal()) {
            throw new ProtocolException(400, "INVALID_REQUEST", "退款金额超过可退金额");
        }

        long now = System.currentTimeMillis();
        RuleConfig rule = ruleService.resolveRule(merchant.getProjectId(), merchant.getMchId(),
                order.getOutTradeNo());
        String initialStatus = rule.getRefundDefaultStatus();
        Refund refund = new Refund();
        refund.setId(HashUtils.randomHex(16));
        refund.setProjectId(merchant.getProjectId());
        refund.setMchId(merchant.getMchId());
        refund.setOutTradeNo(order.getOutTradeNo());
        refund.setTransactionId(order.getTransactionId());
        refund.setOutRefundNo(command.outRefundNo());
        refund.setRefundId("50" + HashUtils.randomDigits(30));
        refund.setReason(command.reason());
        refund.setNotifyUrl(normalize(command.notifyUrl()));
        refund.setAmountRefund(command.amountRefund());
        refund.setAmountTotal(command.amountTotal());
        int payerTotal = order.getPayerTotal() == null ? order.getAmountTotal() : order.getPayerTotal();
        refund.setAmountPayerTotal(payerTotal);
        refund.setAmountPayerRefund(command.amountRefund());
        refund.setCurrency(currency);
        refund.setStatus(initialStatus);
        refund.setSuccessTime(STATE_SUCCESS.equals(initialStatus) ? TimeUtils.format(now) : null);
        refund.setRuleSnapshot(writeJson(rule));
        refund.setCreateTime(now);
        refund.setUpdateTime(now);
        refundRepository.insert(refund);
        log.info("创建退款单 mchId={} outRefundNo={} status={} amount={}", merchant.getMchId(),
                refund.getOutRefundNo(), initialStatus, refund.getAmountRefund());
        if (!STATE_PROCESSING.equals(initialStatus) && refund.getNotifyUrl() != null) {
            notifyService.enqueueRefundNotification(refund);
        }
        return refund;
    }

    @Override
    public Refund queryByOutRefundNo(Merchant merchant, String outRefundNo) {
        return refundRepository.findByMchIdAndOutRefundNo(merchant.getMchId(), outRefundNo)
                .orElseThrow(() -> new ProtocolException(404, "RESOURCE_NOT_EXISTS", "退款单不存在"));
    }

    @Override
    public List<Refund> listByProject(String projectId) {
        return refundRepository.findByProjectId(projectId);
    }

    @Override
    @Transactional
    public Refund finish(String projectId, String outRefundNo, String status, String mchId) {
        if (status == null || !FINISH_STATUS.contains(status)) {
            throw new ApiException(400, "INVALID_STATUS", "status 仅支持 SUCCESS、ABNORMAL、CLOSED");
        }
        Refund refund = resolveProjectRefund(projectId, outRefundNo, mchId);
        if (!STATE_PROCESSING.equals(refund.getStatus())) {
            throw new ApiException(409, "INVALID_STATE", "退款已处于终态: " + refund.getStatus());
        }
        long now = System.currentTimeMillis();
        String successTime = STATE_SUCCESS.equals(status) ? TimeUtils.format(now) : null;
        if (refundRepository.finish(refund.getId(), status, successTime, now) != 1) {
            throw new ApiException(409, "INVALID_STATE", "退款状态已变化，请重试");
        }
        auditService.record(projectId, "REFUND_FINISH", outRefundNo,
                Map.of("outRefundNo", outRefundNo, "status", status));
        Refund updated = refundRepository.findByMchIdAndOutRefundNo(refund.getMchId(), outRefundNo).orElseThrow();
        if (updated.getNotifyUrl() != null) {
            notifyService.enqueueRefundNotification(updated);
        }
        return updated;
    }

    private Refund resolveProjectRefund(String projectId, String outRefundNo, String mchId) {
        if (mchId != null && !mchId.isBlank()) {
            return refundRepository.findByProjectIdAndMchIdAndOutRefundNo(projectId, mchId, outRefundNo)
                    .orElseThrow(() -> new ApiException(404, "REFUND_NOT_FOUND", "退款单不存在: " + outRefundNo));
        }
        List<Refund> matches = refundRepository.findByProjectIdAndOutRefundNo(projectId, outRefundNo);
        if (matches.isEmpty()) {
            throw new ApiException(404, "REFUND_NOT_FOUND", "退款单不存在: " + outRefundNo);
        }
        if (matches.size() > 1) {
            throw new ApiException(409, "AMBIGUOUS_REFUND",
                    "该项目存在多个商户使用相同 out_refund_no，请通过 mchId 参数指定");
        }
        return matches.get(0);
    }

    private PayTransaction resolveOrder(Merchant merchant, RefundCommand command) {
        if (command.transactionId() != null && !command.transactionId().isBlank()) {
            return orderRepository.findByMchIdAndTransactionId(merchant.getMchId(), command.transactionId())
                    .orElseThrow(() -> new ProtocolException(404, "RESOURCE_NOT_EXISTS", "订单不存在"));
        }
        return orderRepository.findByMchIdAndOutTradeNo(merchant.getMchId(), command.outTradeNo())
                .orElseThrow(() -> new ProtocolException(404, "RESOURCE_NOT_EXISTS", "订单不存在"));
    }

    private void validate(Merchant merchant, RefundCommand command) {
        if (command == null) {
            throw new ProtocolException(400, "PARAM_ERROR", "请求体不能为空");
        }
        if (!merchant.getMchId().equals(command.mchId())) {
            throw new ProtocolException(400, "PARAM_ERROR", "mchid 与请求签名商户号不一致");
        }
        boolean noOutTradeNo = command.outTradeNo() == null || command.outTradeNo().isBlank();
        boolean noTransactionId = command.transactionId() == null || command.transactionId().isBlank();
        if (noOutTradeNo && noTransactionId) {
            throw new ProtocolException(400, "PARAM_ERROR", "out_trade_no 与 transaction_id 不能同时为空");
        }
        if (command.outRefundNo() == null || !OUT_REFUND_NO_PATTERN.matcher(command.outRefundNo()).matches()) {
            throw new ProtocolException(400, "PARAM_ERROR", "out_refund_no 格式非法");
        }
        if (command.amountRefund() == null || command.amountRefund() <= 0) {
            throw new ProtocolException(400, "PARAM_ERROR", "amount.refund 必须为正整数（分）");
        }
        if (command.amountTotal() == null || command.amountTotal() <= 0) {
            throw new ProtocolException(400, "PARAM_ERROR", "amount.total 必须为正整数（分）");
        }
        if (!isBlank(command.currency()) && !CURRENCY_CNY.equals(command.currency())) {
            throw new ProtocolException(400, "PARAM_ERROR", "amount.currency 仅支持 CNY");
        }
        String notifyUrl = normalize(command.notifyUrl());
        if (notifyUrl != null && !isValidHttpUrl(notifyUrl)) {
            throw new ProtocolException(400, "PARAM_ERROR", "notify_url 必须为合法的 http/https 地址");
        }
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private String normalizeCurrency(String currency) {
        return currency == null || currency.isBlank() ? CURRENCY_CNY : currency;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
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

    private String writeJson(RuleConfig rule) {
        try {
            return objectMapper.writeValueAsString(rule);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("规则序列化失败", e);
        }
    }
}
