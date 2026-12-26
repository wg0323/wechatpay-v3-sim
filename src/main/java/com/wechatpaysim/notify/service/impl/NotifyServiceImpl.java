package com.wechatpaysim.notify.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wechatpaysim.config.SimProperties;
import com.wechatpaysim.crypto.AesGcmUtils;
import com.wechatpaysim.crypto.RsaUtils;
import com.wechatpaysim.domain.entity.Merchant;
import com.wechatpaysim.domain.entity.NotifyAttempt;
import com.wechatpaysim.domain.entity.NotifyTask;
import com.wechatpaysim.domain.entity.PayTransaction;
import com.wechatpaysim.domain.entity.Refund;
import com.wechatpaysim.domain.entity.RuleConfig;
import com.wechatpaysim.domain.service.AuditService;
import com.wechatpaysim.domain.service.RuleService;
import com.wechatpaysim.exception.ApiException;
import com.wechatpaysim.notify.client.NotifyHttpResult;
import com.wechatpaysim.notify.client.NotifyHttpSender;
import com.wechatpaysim.notify.security.NotifyUrlGuard;
import com.wechatpaysim.notify.security.NotifyUrlRejectedException;
import com.wechatpaysim.notify.service.NotifyService;
import com.wechatpaysim.protocol.support.WechatPayloadBuilder;
import com.wechatpaysim.store.repository.MerchantRepository;
import com.wechatpaysim.store.repository.NotifyRepository;
import com.wechatpaysim.store.repository.OrderRepository;
import com.wechatpaysim.store.repository.RefundRepository;
import com.wechatpaysim.util.HashUtils;
import com.wechatpaysim.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.net.InetAddress;
import java.security.PrivateKey;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotifyServiceImpl implements NotifyService {

    private static final String BIZ_PAY = "PAY";
    private static final String BIZ_REFUND = "REFUND";
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_SENDING = "SENDING";
    private static final String STATUS_SUCCESS = "SUCCESS";
    private static final String STATUS_EXHAUSTED = "EXHAUSTED";
    private static final String STATUS_FAILED = "FAILED";
    private static final Set<String> TAMPER_VALUES = Set.of("none", "signature", "body", "amount");

    private final NotifyRepository notifyRepository;
    private final OrderRepository orderRepository;
    private final RefundRepository refundRepository;
    private final MerchantRepository merchantRepository;
    private final RuleService ruleService;
    private final AuditService auditService;
    private final NotifyUrlGuard notifyUrlGuard;
    private final NotifyHttpSender notifyHttpSender;
    private final SimProperties properties;
    private final ObjectMapper objectMapper;
    private final ThreadPoolExecutor notifyExecutor;

    @Override
    public void enqueuePayNotification(PayTransaction transaction) {
        RuleConfig rule = ruleService.parse(transaction.getRuleSnapshot());
        RuleConfig.NotifyRuleConfig notifyRule = rule.getNotify();
        if (notifyRule.isDrop()) {
            log.info("规则 drop=true，跳过支付通知 outTradeNo={}", transaction.getOutTradeNo());
            return;
        }
        createTask(transaction.getProjectId(), transaction.getMchId(), BIZ_PAY, transaction.getOutTradeNo(),
                null, transaction.getNotifyUrl(), "TRANSACTION.SUCCESS", null, notifyRule, null, null);
    }

    @Override
    public void enqueueRefundNotification(Refund refund) {
        if (refund.getNotifyUrl() == null || refund.getNotifyUrl().isBlank()) {
            return;
        }
        RuleConfig rule = ruleService.parse(refund.getRuleSnapshot());
        RuleConfig.NotifyRuleConfig notifyRule = rule.getNotify();
        if (notifyRule.isDrop()) {
            log.info("规则 drop=true，跳过退款通知 outRefundNo={}", refund.getOutRefundNo());
            return;
        }
        createTask(refund.getProjectId(), refund.getMchId(), BIZ_REFUND, refund.getOutTradeNo(),
                refund.getOutRefundNo(), refund.getNotifyUrl(), "REFUND." + refund.getStatus(), refund.getStatus(),
                notifyRule, null, null);
    }

    private void createTask(String projectId, String mchId, String bizType, String outTradeNo,
                            String outRefundNo, String notifyUrl, String eventType, String resourceStatus,
                            RuleConfig.NotifyRuleConfig notifyRule, String tamperOverride, String duplicateOf) {
        long now = System.currentTimeMillis();
        NotifyTask task = new NotifyTask();
        task.setId(HashUtils.randomHex(16));
        task.setNotificationId(HashUtils.randomHex(16));
        task.setProjectId(projectId);
        task.setMchId(mchId);
        task.setBizType(bizType);
        task.setOutTradeNo(outTradeNo);
        task.setOutRefundNo(outRefundNo);
        task.setNotifyUrl(notifyUrl);
        task.setEventType(eventType);
        task.setResourceStatus(resourceStatus);
        task.setStatus(STATUS_PENDING);
        task.setTamper(tamperOverride == null ? notifyRule.getTamper() : tamperOverride);
        task.setMaxAttempts(notifyRule.getMaxAttempts() > 0
                ? notifyRule.getMaxAttempts() : properties.getNotify().getMaxAttempts());
        task.setAttempts(0);
        task.setNextRunAt(now + notifyRule.getDelayMs());
        task.setRuleSnapshot(writeJson(notifyRule));
        task.setDuplicateOf(duplicateOf);
        task.setCreateTime(now);
        task.setUpdateTime(now);
        notifyRepository.insertTask(task);
        log.info("创建通知任务 taskId={} bizType={} event={} outTradeNo={}", task.getId(), bizType, eventType,
                outTradeNo);
    }

    @Override
    public List<NotifyTask> listTasks(String projectId, String outTradeNo) {
        return notifyRepository.findTasksByProjectAndTrade(projectId, outTradeNo);
    }

    @Override
    public List<NotifyAttempt> listAttempts(String projectId, String outTradeNo) {
        return notifyRepository.findAttemptsByProjectAndTrade(projectId, outTradeNo);
    }

    @Override
    public NotifyTask resend(String projectId, String callbackId, String tamper, Integer duplicateTimes) {
        NotifyTask source = notifyRepository.findTaskById(callbackId)
                .filter(task -> task.getProjectId().equals(projectId))
                .orElseThrow(() -> new ApiException(404, "CALLBACK_NOT_FOUND", "回调任务不存在: " + callbackId));
        if (tamper != null && !TAMPER_VALUES.contains(tamper)) {
            throw new ApiException(400, "INVALID_TAMPER", "tamper 仅支持 none、signature、body、amount");
        }
        if (duplicateTimes != null && duplicateTimes < 0) {
            throw new ApiException(400, "INVALID_DUPLICATE_TIMES", "duplicateTimes 不能为负数");
        }
        String finalTamper = tamper == null ? source.getTamper() : tamper;
        long now = System.currentTimeMillis();
        NotifyTask created = copyTask(source, finalTamper, source.getId(), now);
        created.setId(HashUtils.randomHex(16));
        created.setStatus(STATUS_PENDING);
        created.setAttempts(0);
        created.setNextRunAt(now);
        created.setCreateTime(now);
        created.setUpdateTime(now);
        notifyRepository.insertTask(created);
        int duplicates = duplicateTimes == null ? 0 : duplicateTimes;
        for (int i = 0; i < duplicates; i++) {
            NotifyTask duplicate = copyTask(source, finalTamper, source.getId(), now);
            duplicate.setId(HashUtils.randomHex(16));
            duplicate.setNotificationId(source.getNotificationId());
            duplicate.setStatus(STATUS_PENDING);
            duplicate.setAttempts(0);
            duplicate.setNextRunAt(now);
            duplicate.setCreateTime(now);
            duplicate.setUpdateTime(now);
            notifyRepository.insertTask(duplicate);
        }
        auditService.record(projectId, "RESEND_CALLBACK", callbackId, Map.of(
                "callbackId", callbackId, "newTaskId", created.getId(),
                "tamper", String.valueOf(finalTamper), "duplicateTimes", duplicates));
        return created;
    }

    private NotifyTask copyTask(NotifyTask source, String tamperOverride, String duplicateOf, long now) {
        NotifyTask task = new NotifyTask();
        task.setNotificationId(source.getNotificationId());
        task.setProjectId(source.getProjectId());
        task.setMchId(source.getMchId());
        task.setBizType(source.getBizType());
        task.setOutTradeNo(source.getOutTradeNo());
        task.setOutRefundNo(source.getOutRefundNo());
        task.setNotifyUrl(source.getNotifyUrl());
        task.setEventType(source.getEventType());
        task.setResourceStatus(source.getResourceStatus());
        task.setTamper(tamperOverride == null ? source.getTamper() : tamperOverride);
        task.setMaxAttempts(source.getMaxAttempts());
        task.setRuleSnapshot(source.getRuleSnapshot());
        task.setDuplicateOf(duplicateOf);
        return task;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Override
    public void recoverOnStartup() {
        notifyRepository.resetSendingTasks(System.currentTimeMillis());
        log.info("通知任务启动恢复完成");
    }

    @Override
    public void dispatchDueTasks() {
        List<NotifyTask> dueTasks = notifyRepository.findDueTasks(System.currentTimeMillis(), 20);
        for (NotifyTask task : dueTasks) {
            long now = System.currentTimeMillis();
            if (!notifyRepository.claimTask(task.getId(), now)) {
                continue;
            }
            task.setStatus(STATUS_SENDING);
            task.setUpdateTime(now);
            try {
                notifyExecutor.execute(() -> deliverWithGuard(task));
            } catch (RejectedExecutionException e) {
                log.warn("通知线程池已满，恢复任务为待投递 taskId={}", task.getId());
                notifyRepository.updateTaskState(task.getId(), STATUS_PENDING, task.getAttempts(),
                        now + 200, now);
            }
        }
    }

    private void deliverWithGuard(NotifyTask task) {
        try {
            deliver(task);
        } catch (Exception e) {
            log.error("通知投递处理异常 taskId={}", task.getId(), e);
            long now = System.currentTimeMillis();
            notifyRepository.updateTaskState(task.getId(), STATUS_PENDING, task.getAttempts() + 1,
                    now + retryInterval(task.getAttempts() + 1), now);
        }
    }

    private void deliver(NotifyTask task) {
        long start = System.currentTimeMillis();
        int attemptNo = task.getAttempts() + 1;
        List<InetAddress> pinnedAddresses;
        try {
            pinnedAddresses = notifyUrlGuard.validate(task.getNotifyUrl());
        } catch (NotifyUrlRejectedException e) {
            log.warn("回调地址被拒绝 taskId={} url={} reason={}", task.getId(), task.getNotifyUrl(), e.getMessage());
            recordAttempt(task, attemptNo, "{}", "", null, null, 0, e.getMessage(), start);
            notifyRepository.updateTaskState(task.getId(), STATUS_FAILED, attemptNo, start, start);
            return;
        }

        Merchant merchant = merchantRepository.findByMchId(task.getMchId()).orElse(null);
        if (merchant == null) {
            recordAttempt(task, attemptNo, "{}", "", null, null, 0, "商户不存在", start);
            notifyRepository.updateTaskState(task.getId(), STATUS_FAILED, attemptNo, start, start);
            return;
        }

        String body;
        try {
            body = buildNotificationBody(task, merchant);
        } catch (Exception e) {
            log.warn("构造通知报文失败 taskId={} error={}", task.getId(), e.getMessage());
            recordAttempt(task, attemptNo, "{}", "", null, null, 0, "构造通知报文失败: " + e.getMessage(), start);
            notifyRepository.updateTaskState(task.getId(), STATUS_FAILED, attemptNo, start, start);
            return;
        }

        String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
        String nonce = HashUtils.randomHex(16);
        String signContent = timestamp + "\n" + nonce + "\n" + body + "\n";
        PrivateKey platformPrivateKey = RsaUtils.parsePrivateKey(merchant.getPlatformPrivateKey());
        String signature = RsaUtils.sign(signContent, platformPrivateKey);
        String sentBody = body;
        if ("signature".equals(task.getTamper())) {
            signature = corruptSignature(signature);
        } else if ("body".equals(task.getTamper())) {
            sentBody = body + " ";
        }

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json; charset=utf-8");
        headers.put("Accept", "application/json");
        headers.put("Wechatpay-Timestamp", timestamp);
        headers.put("Wechatpay-Nonce", nonce);
        headers.put("Wechatpay-Signature", signature);
        headers.put("Wechatpay-Serial", merchant.getPlatformPublicKeyId());
        headers.put("Wechatpay-Signature-Type", "WECHATPAY2-SHA256-RSA2048");
        headers.put("Request-ID", HashUtils.randomHex(16));

        NotifyHttpResult result = notifyHttpSender.send(task.getNotifyUrl(), headers, sentBody, pinnedAddresses);
        long now = System.currentTimeMillis();
        recordAttempt(task, attemptNo, writeJson(headers), sentBody, result.status(), result.body(),
                result.durationMs(), result.errorMessage(), start);

        if (result.isSuccess()) {
            notifyRepository.updateTaskState(task.getId(), STATUS_SUCCESS, attemptNo, now, now);
            log.info("通知投递成功 taskId={} attempt={} httpStatus={}", task.getId(), attemptNo, result.status());
            spawnDuplicates(task, now);
        } else if (attemptNo >= task.getMaxAttempts()) {
            notifyRepository.updateTaskState(task.getId(), STATUS_EXHAUSTED, attemptNo, now, now);
            log.warn("通知投递重试耗尽 taskId={} attempts={}", task.getId(), attemptNo);
        } else {
            long nextRun = now + retryInterval(attemptNo);
            notifyRepository.updateTaskState(task.getId(), STATUS_PENDING, attemptNo, nextRun, now);
            log.info("通知投递失败将重试 taskId={} attempt={} error={}", task.getId(), attemptNo,
                    result.errorMessage() == null ? "httpStatus=" + result.status() : result.errorMessage());
        }
    }

    private String buildNotificationBody(NotifyTask task, Merchant merchant) throws JsonProcessingException {
        Map<String, Object> resource;
        String associatedData;
        String summary;
        if (BIZ_PAY.equals(task.getBizType())) {
            PayTransaction tx = orderRepository.findByMchIdAndOutTradeNo(task.getMchId(), task.getOutTradeNo())
                    .orElseThrow(() -> new IllegalStateException("订单不存在"));
            resource = WechatPayloadBuilder.transactionResponse(tx);
            associatedData = "transaction";
            summary = "支付成功";
            if ("amount".equals(task.getTamper())) {
                Map<String, Object> amount = new LinkedHashMap<>();
                amount.put("total", tx.getAmountTotal() + 1);
                amount.put("payer_total", tx.getAmountTotal() + 1);
                amount.put("currency", tx.getCurrency());
                amount.put("payer_currency", tx.getCurrency());
                resource.put("amount", amount);
            }
        } else {
            Refund refund = refundRepository.findByMchIdAndOutRefundNo(task.getMchId(), task.getOutRefundNo())
                    .orElseThrow(() -> new IllegalStateException("退款单不存在"));
            String status = task.getResourceStatus() == null ? refund.getStatus() : task.getResourceStatus();
            resource = buildRefundNotificationResource(refund, status, task.getTamper());
            associatedData = "refund";
            summary = "退款结果通知";
        }
        String plaintext = objectMapper.writeValueAsString(resource);
        String nonce = HashUtils.randomAlphanumeric(12);
        String ciphertext = AesGcmUtils.encrypt(merchant.getApiV3Key(), associatedData, nonce, plaintext);
        Map<String, Object> resourceObject = new LinkedHashMap<>();
        resourceObject.put("original_type", associatedData);
        resourceObject.put("algorithm", "AEAD_AES_256_GCM");
        resourceObject.put("ciphertext", ciphertext);
        resourceObject.put("associated_data", associatedData);
        resourceObject.put("nonce", nonce);
        Map<String, Object> outer = new LinkedHashMap<>();
        outer.put("id", task.getNotificationId());
        outer.put("create_time", TimeUtils.nowText());
        outer.put("resource_type", "encrypt-resource");
        outer.put("event_type", task.getEventType());
        outer.put("summary", summary);
        outer.put("resource", resourceObject);
        return objectMapper.writeValueAsString(outer);
    }

    private Map<String, Object> buildRefundNotificationResource(Refund refund, String status, String tamper) {
        Map<String, Object> resource = new LinkedHashMap<>();
        resource.put("mchid", refund.getMchId());
        resource.put("out_trade_no", refund.getOutTradeNo());
        resource.put("transaction_id", refund.getTransactionId());
        resource.put("out_refund_no", refund.getOutRefundNo());
        resource.put("refund_id", refund.getRefundId());
        resource.put("refund_status", status);
        if ("SUCCESS".equals(status) && refund.getSuccessTime() != null) {
            resource.put("success_time", refund.getSuccessTime());
        }
        resource.put("user_received_account", "支付用户零钱");
        int refundAmount = refund.getAmountRefund();
        int payerRefund = refund.getAmountPayerRefund();
        if ("amount".equals(tamper)) {
            refundAmount = refundAmount + 1;
            payerRefund = payerRefund + 1;
        }
        Map<String, Object> amount = new LinkedHashMap<>();
        amount.put("total", refund.getAmountTotal());
        amount.put("refund", refundAmount);
        amount.put("payer_total", refund.getAmountPayerTotal());
        amount.put("payer_refund", payerRefund);
        resource.put("amount", amount);
        return resource;
    }

    private void spawnDuplicates(NotifyTask task, long now) {
        RuleConfig.NotifyRuleConfig notifyRule = parseNotifyRule(task.getRuleSnapshot());
        int times = notifyRule.getDuplicateTimes();
        if (times <= 0 || task.getDuplicateOf() != null || notifyRepository.existsDuplicateTask(task.getId())) {
            return;
        }
        for (int i = 0; i < times; i++) {
            NotifyTask duplicate = copyTask(task, "none", task.getId(), now);
            duplicate.setId(HashUtils.randomHex(16));
            duplicate.setNotificationId(task.getNotificationId());
            duplicate.setStatus(STATUS_PENDING);
            duplicate.setAttempts(0);
            duplicate.setNextRunAt(now);
            duplicate.setCreateTime(now);
            duplicate.setUpdateTime(now);
            notifyRepository.insertTask(duplicate);
        }
        log.info("已生成重复通知 taskId={} duplicates={}", task.getId(), times);
    }

    private RuleConfig.NotifyRuleConfig parseNotifyRule(String json) {
        try {
            RuleConfig.NotifyRuleConfig rule = objectMapper.readValue(json, RuleConfig.NotifyRuleConfig.class);
            if (rule.getTamper() == null) {
                rule.setTamper("none");
            }
            return rule;
        } catch (JsonProcessingException e) {
            return new RuleConfig.NotifyRuleConfig();
        }
    }

    private void recordAttempt(NotifyTask task, int attemptNo, String headersJson, String requestBody,
                               Integer httpStatus, String responseBody, long durationMs, String errorMessage,
                               long fallbackStart) {
        NotifyAttempt attempt = new NotifyAttempt();
        attempt.setId(HashUtils.randomHex(16));
        attempt.setTaskId(task.getId());
        attempt.setProjectId(task.getProjectId());
        attempt.setAttemptNo(attemptNo);
        attempt.setUrl(task.getNotifyUrl());
        attempt.setRequestHeaders(headersJson);
        attempt.setRequestBody(requestBody);
        attempt.setHttpStatus(httpStatus);
        attempt.setResponseBody(responseBody);
        attempt.setDurationMs(durationMs);
        attempt.setErrorMessage(errorMessage);
        attempt.setCreateTime(System.currentTimeMillis());
        notifyRepository.insertAttempt(attempt);
    }

    private long retryInterval(int attemptNo) {
        List<Long> intervals = properties.getNotify().getRetryIntervalsMs();
        if (intervals == null || intervals.isEmpty()) {
            return 1000L;
        }
        int index = Math.min(Math.max(attemptNo - 1, 0), intervals.size() - 1);
        return intervals.get(index);
    }

    private String corruptSignature(String signature) {
        byte[] bytes = Base64.getDecoder().decode(signature);
        bytes[bytes.length - 1] = (byte) (bytes[bytes.length - 1] ^ 0x01);
        return Base64.getEncoder().encodeToString(bytes);
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON 序列化失败", e);
        }
    }
}
