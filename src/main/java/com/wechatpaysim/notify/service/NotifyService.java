package com.wechatpaysim.notify.service;

import com.wechatpaysim.domain.entity.NotifyAttempt;
import com.wechatpaysim.domain.entity.NotifyTask;
import com.wechatpaysim.domain.entity.PayTransaction;
import com.wechatpaysim.domain.entity.Refund;

import java.util.List;

public interface NotifyService {

    void enqueuePayNotification(PayTransaction transaction);

    void enqueueRefundNotification(Refund refund);

    List<NotifyTask> listTasks(String projectId, String outTradeNo);

    List<NotifyAttempt> listAttempts(String projectId, String outTradeNo);

    NotifyTask resend(String projectId, String callbackId, String tamper, Integer duplicateTimes);

    void dispatchDueTasks();

    void recoverOnStartup();
}
