package com.wechatpaysim.control.controller;

import com.wechatpaysim.control.dto.FinishRefundRequest;
import com.wechatpaysim.control.dto.ResendRequest;
import com.wechatpaysim.control.dto.RuleUpdateRequest;
import com.wechatpaysim.control.filter.ControlAuthFilter;
import com.wechatpaysim.control.support.ControlViews;
import com.wechatpaysim.domain.entity.NotifyAttempt;
import com.wechatpaysim.domain.entity.NotifyTask;
import com.wechatpaysim.domain.entity.PayTransaction;
import com.wechatpaysim.domain.entity.Project;
import com.wechatpaysim.domain.entity.Refund;
import com.wechatpaysim.domain.entity.RuleConfig;
import com.wechatpaysim.domain.service.AuditService;
import com.wechatpaysim.domain.service.MerchantService;
import com.wechatpaysim.domain.service.OrderService;
import com.wechatpaysim.domain.service.ProjectService;
import com.wechatpaysim.domain.service.RefundService;
import com.wechatpaysim.domain.service.RuleService;
import com.wechatpaysim.exception.ApiException;
import com.wechatpaysim.notify.service.NotifyService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/__sim")
@RequiredArgsConstructor
public class ControlController {

    private final OrderService orderService;
    private final RefundService refundService;
    private final NotifyService notifyService;
    private final RuleService ruleService;
    private final MerchantService merchantService;
    private final ProjectService projectService;
    private final AuditService auditService;

    @GetMapping("/orders")
    public List<Map<String, Object>> listOrders(HttpServletRequest request) {
        Project project = project(request);
        List<Map<String, Object>> result = new ArrayList<>();
        for (PayTransaction tx : orderService.listByProject(project.getId())) {
            result.add(ControlViews.order(tx));
        }
        return result;
    }

    @GetMapping("/orders/{outTradeNo}")
    public Map<String, Object> getOrder(HttpServletRequest request,
                                       @PathVariable("outTradeNo") String outTradeNo,
                                       @RequestParam(value = "mchId", required = false) String mchId) {
        Project project = project(request);
        PayTransaction tx = orderService.getProjectOrder(project.getId(), outTradeNo, mchId);
        Map<String, Object> view = ControlViews.order(tx);
        view.put("callbacks", callbacksView(project.getId(), outTradeNo));
        return view;
    }

    @PostMapping("/orders/{outTradeNo}/pay")
    public Map<String, Object> payOrder(HttpServletRequest request,
                                       @PathVariable("outTradeNo") String outTradeNo,
                                       @RequestParam(value = "mchId", required = false) String mchId) {
        Project project = project(request);
        return ControlViews.order(orderService.manualPay(project.getId(), outTradeNo, mchId));
    }

    @PostMapping("/orders/{outTradeNo}/fail")
    public Map<String, Object> failOrder(HttpServletRequest request,
                                         @PathVariable("outTradeNo") String outTradeNo,
                                         @RequestParam(value = "mchId", required = false) String mchId) {
        Project project = project(request);
        return ControlViews.order(orderService.manualFail(project.getId(), outTradeNo, mchId));
    }

    @PostMapping("/orders/{outTradeNo}/close")
    public Map<String, Object> closeOrder(HttpServletRequest request,
                                          @PathVariable("outTradeNo") String outTradeNo,
                                          @RequestParam(value = "mchId", required = false) String mchId) {
        Project project = project(request);
        return ControlViews.order(orderService.manualClose(project.getId(), outTradeNo, mchId));
    }

    @GetMapping("/refunds")
    public List<Map<String, Object>> listRefunds(HttpServletRequest request) {
        Project project = project(request);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Refund refund : refundService.listByProject(project.getId())) {
            result.add(ControlViews.refund(refund));
        }
        return result;
    }

    @PostMapping("/refunds/{outRefundNo}/finish")
    public Map<String, Object> finishRefund(HttpServletRequest request,
                                            @PathVariable("outRefundNo") String outRefundNo,
                                            @RequestParam(value = "mchId", required = false) String mchId,
                                            @RequestBody FinishRefundRequest body) {
        Project project = project(request);
        Refund refund = refundService.finish(project.getId(), outRefundNo,
                body == null ? null : body.getStatus(), mchId);
        return ControlViews.refund(refund);
    }

    @GetMapping("/callbacks")
    public Map<String, Object> callbacks(HttpServletRequest request,
                                         @RequestParam(value = "outTradeNo", required = false) String outTradeNo) {
        Project project = project(request);
        if (outTradeNo == null || outTradeNo.isBlank()) {
            throw new ApiException(400, "MISSING_PARAM", "查询参数 outTradeNo 不能为空");
        }
        List<Map<String, Object>> tasks = new ArrayList<>();
        for (NotifyTask task : notifyService.listTasks(project.getId(), outTradeNo)) {
            tasks.add(ControlViews.task(task));
        }
        List<Map<String, Object>> attempts = new ArrayList<>();
        for (NotifyAttempt attempt : notifyService.listAttempts(project.getId(), outTradeNo)) {
            attempts.add(ControlViews.attempt(attempt));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("outTradeNo", outTradeNo);
        result.put("tasks", tasks);
        result.put("attempts", attempts);
        return result;
    }

    @PostMapping("/callbacks/{callbackId}/resend")
    public Map<String, Object> resend(HttpServletRequest request,
                                      @PathVariable("callbackId") String callbackId,
                                      @RequestBody(required = false) ResendRequest body) {
        Project project = project(request);
        NotifyTask task = notifyService.resend(project.getId(), callbackId,
                body == null ? null : body.getTamper(), body == null ? null : body.getDuplicateTimes());
        return ControlViews.task(task);
    }

    @PutMapping("/rules")
    public Map<String, Object> putRule(HttpServletRequest request, @RequestBody RuleUpdateRequest body) {
        Project project = project(request);
        if (body == null || body.getMchId() == null || body.getMchId().isBlank()) {
            throw new ApiException(400, "MISSING_PARAM", "mchId 不能为空");
        }
        merchantService.requireMerchantInProject(project.getId(), body.getMchId());
        RuleConfig config = new RuleConfig();
        if (body.getAutoPay() != null) {
            config.setAutoPay(body.getAutoPay());
        }
        if (body.getPayDelayMs() != null) {
            config.setPayDelayMs(body.getPayDelayMs());
        }
        if (body.getCloseAfterMs() != null) {
            config.setCloseAfterMs(body.getCloseAfterMs());
        }
        if (body.getRefundDefaultStatus() != null) {
            config.setRefundDefaultStatus(body.getRefundDefaultStatus());
        }
        if (body.getNotify() != null) {
            config.setNotify(body.getNotify());
        }
        String prefix = body.getPrefix() == null ? "" : body.getPrefix();
        RuleConfig saved = ruleService.saveRule(project.getId(), body.getMchId(), prefix, config);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("mchId", body.getMchId());
        detail.put("prefix", prefix);
        detail.put("rule", saved);
        auditService.record(project.getId(), "PUT_RULE", body.getMchId() + ":" + prefix, detail);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mchId", body.getMchId());
        result.put("prefix", prefix);
        result.put("autoPay", saved.getAutoPay());
        result.put("payDelayMs", saved.getPayDelayMs());
        result.put("closeAfterMs", saved.getCloseAfterMs());
        result.put("refundDefaultStatus", saved.getRefundDefaultStatus());
        result.put("notify", saved.getNotify());
        return result;
    }

    @DeleteMapping("/rules")
    public Map<String, Object> deleteRules(HttpServletRequest request,
                                           @RequestParam(value = "mchId", required = false) String mchId,
                                           @RequestParam(value = "prefix", required = false) String prefix) {
        Project project = project(request);
        if (mchId == null || mchId.isBlank()) {
            ruleService.deleteAllRules(project.getId());
            auditService.record(project.getId(), "DELETE_RULES", "all", Map.of("scope", "project"));
            return Map.of("deleted", true);
        }
        merchantService.requireMerchantInProject(project.getId(), mchId);
        int count;
        if (prefix == null) {
            count = ruleService.deleteRulesByMerchant(project.getId(), mchId);
        } else {
            count = ruleService.deleteRule(project.getId(), mchId, prefix);
        }
        auditService.record(project.getId(), "DELETE_RULES", mchId + ":" + (prefix == null ? "*" : prefix),
                Map.of("mchId", mchId, "prefix", prefix == null ? "*" : prefix, "count", count));
        return Map.of("deleted", true, "count", count);
    }

    @PostMapping("/reset")
    public Map<String, Object> reset(HttpServletRequest request) {
        Project project = project(request);
        projectService.resetProject(project.getId());
        return Map.of("reset", true, "projectKey", project.getProjectKey());
    }

    private Project project(HttpServletRequest request) {
        return (Project) request.getAttribute(ControlAuthFilter.ATTR_PROJECT);
    }

    private Map<String, Object> callbacksView(String projectId, String outTradeNo) {
        List<NotifyTask> tasks = notifyService.listTasks(projectId, outTradeNo);
        List<NotifyAttempt> attempts = notifyService.listAttempts(projectId, outTradeNo);
        List<Map<String, Object>> taskViews = new ArrayList<>();
        for (NotifyTask task : tasks) {
            Map<String, Object> taskView = ControlViews.task(task);
            List<Map<String, Object>> taskAttempts = new ArrayList<>();
            for (NotifyAttempt attempt : attempts) {
                if (attempt.getTaskId().equals(task.getId())) {
                    taskAttempts.add(ControlViews.attempt(attempt));
                }
            }
            taskView.put("attempts", taskAttempts);
            taskViews.add(taskView);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tasks", taskViews);
        return result;
    }
}
