package com.wechatpaysim.notify.scheduler;

import com.wechatpaysim.domain.service.OrderService;
import com.wechatpaysim.notify.service.NotifyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class SimScheduler {

    private final OrderService orderService;
    private final NotifyService notifyService;

    @Scheduled(fixedDelayString = "${sim.scheduler.poll-interval-ms:200}")
    public void poll() {
        try {
            orderService.processDueActions();
        } catch (Exception e) {
            log.warn("处理订单定时动作失败", e);
        }
        try {
            notifyService.dispatchDueTasks();
        } catch (Exception e) {
            log.warn("派发通知任务失败", e);
        }
    }
}
