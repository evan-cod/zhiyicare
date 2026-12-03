package com.hexiao.zhiyiyunhu.platform.redis;

import com.hexiao.zhiyiyunhu.modules.dashboard.application.DashboardService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 监听业务事务的提交事件并在提交后失效统计缓存。
 * AFTER_COMMIT 保证回滚的事务不会误删缓存，也不会把未提交数据写进缓存。
 */
@Component
public class CacheInvalidationListener {

    private final DashboardService dashboardService;

    public CacheInvalidationListener(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onInvalidate(CacheInvalidationEvent event) {
        dashboardService.invalidate();
    }
}
