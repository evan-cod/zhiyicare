package com.hexiao.zhiyiyunhu.modules.dashboard.dto;

import java.util.List;

public final class DashboardDtos {

    private DashboardDtos() {
    }

    public record Overview(String scope, String dataAsOf,
                           long totalResidents, long activeResidents, long totalBeds, long occupiedBeds,
                           long freeBeds, long todayTotalTasks, long todayPendingTasks,
                           long todayInProgressTasks, long todayCompletedTasks, long todayCancelledTasks,
                           long caregiversCount, long overdueTasks, Long pendingReviews) {
    }

    public record SystemOverview(long activeUsers, long enabledBeds, long buildings,
                                 long publishedDocuments, String dataAsOf) {
    }

    public record TrendPoint(String date, long total, long completed) {
    }

    public record BedUsage(long buildingId, String buildingName, long total, long occupied) {
    }

    public record DashboardCharts(List<TrendPoint> taskTrend, List<BedUsage> bedUsage) {
    }
}
