package com.hexiao.zhiyiyunhu.modules.dashboard.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hexiao.zhiyiyunhu.modules.dashboard.dto.DashboardDtos.BedUsage;
import com.hexiao.zhiyiyunhu.modules.dashboard.dto.DashboardDtos.DashboardCharts;
import com.hexiao.zhiyiyunhu.modules.dashboard.dto.DashboardDtos.Overview;
import com.hexiao.zhiyiyunhu.modules.dashboard.dto.DashboardDtos.TrendPoint;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.platform.redis.ScopedCache;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 首页统计。
 * - 只返回聚合数字，不缓存敏感明细。
 * - 缓存键包含角色与数据范围，护理员的范围摘要取自分配合集。
 * - 返回 dataAsOf 标明统计时点，前端据此判断新鲜度。
 */
@Service
public class DashboardService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final JdbcTemplate jdbc;
    private final ScopedCache cache;
    private final Clock clock;

    public DashboardService(JdbcTemplate jdbc, ScopedCache cache, Clock clock) {
        this.jdbc = jdbc;
        this.cache = cache;
        this.clock = clock;
    }

    public Overview overview(CurrentUserView actor) {
        String key = "zyyh:dashboard:" + scopeHash(actor) + ":overview";
        return cache.get(key, new TypeReference<>() {
        }, () -> loadOverview(actor));
    }

    public DashboardCharts charts(CurrentUserView actor, int days) {
        String key = "zyyh:dashboard:" + scopeHash(actor) + ":charts:" + days;
        return cache.get(key, new TypeReference<>() {
        }, () -> loadCharts(actor, days));
    }

    private Overview loadOverview(CurrentUserView actor) {
        LocalDate today = LocalDate.now(clock);
        LocalDateTime dayStart = today.atStartOfDay();
        LocalDateTime dayEnd = today.plusDays(1).atStartOfDay();
        // 主管看全机构业务；管理员没有护理数据权限，只看系统运行与床位资源；护理员看分配范围
        boolean allScope = actor.isSupervisor();
        boolean systemScope = actor.isAdmin() && !actor.isSupervisor();
        String scope = allScope ? "ALL" : systemScope ? "SYSTEM" : "ASSIGNED";

        long totalResidents = allScope
                ? q("SELECT COUNT(*) FROM resident WHERE status <> 'ARCHIVED'")
                : systemScope ? 0
                : q("SELECT COUNT(DISTINCT ra.resident_id) FROM resident_assignment ra JOIN resident r ON r.id=ra.resident_id "
                    + "WHERE ra.caregiver_id=? AND ra.status='ACTIVE' AND r.status<>'ARCHIVED'", actor.id());
        long activeResidents = allScope
                ? q("SELECT COUNT(*) FROM active_residency")
                : systemScope ? 0
                : q("SELECT COUNT(DISTINCT ar.resident_id) FROM active_residency ar JOIN resident_assignment ra "
                    + "ON ra.resident_id=ar.resident_id AND ra.caregiver_id=? AND ra.status='ACTIVE'", actor.id());
        long totalBeds = q("SELECT COUNT(*) FROM bed WHERE status='ENABLED'");
        long occupiedBeds = q("SELECT COUNT(*) FROM active_residency");
        long freeBeds = Math.max(totalBeds - occupiedBeds, 0);
        long caregivers = q("SELECT COUNT(DISTINCT ur.user_id) FROM sys_user_role ur JOIN sys_role r ON r.id=ur.role_id "
                + "JOIN sys_user u ON u.id=ur.user_id WHERE r.code='CAREGIVER' AND u.status='ACTIVE'");

        String taskScope = allScope ? "1=1" : systemScope ? "1=0" : "assignee_id=" + actor.id();
        long todayTotal = q("SELECT COUNT(*) FROM care_task WHERE window_start>=? AND window_start<? AND " + taskScope,
                dayStart, dayEnd);
        long pending = q("SELECT COUNT(*) FROM care_task WHERE status='PENDING' AND window_start>=? AND window_start<? AND " + taskScope,
                dayStart, dayEnd);
        long inProgress = q("SELECT COUNT(*) FROM care_task WHERE status='IN_PROGRESS' AND window_start>=? AND window_start<? AND " + taskScope,
                dayStart, dayEnd);
        long completed = q("SELECT COUNT(*) FROM care_task WHERE status='COMPLETED' AND window_start>=? AND window_start<? AND " + taskScope,
                dayStart, dayEnd);
        long cancelled = q("SELECT COUNT(*) FROM care_task WHERE status='CANCELLED' AND window_start>=? AND window_start<? AND " + taskScope,
                dayStart, dayEnd);

        return new Overview(scope, LocalDateTime.now(clock).format(TS), totalResidents, activeResidents,
                totalBeds, occupiedBeds, freeBeds, todayTotal, pending, inProgress, completed, cancelled, caregivers);
    }

    private DashboardCharts loadCharts(CurrentUserView actor, int days) {
        int window = Math.max(1, Math.min(days, 31));
        LocalDate today = LocalDate.now(clock);
        LocalDateTime from = today.minusDays(window - 1L).atStartOfDay();
        String taskScope = actor.isSupervisor() ? "1=1"
                : actor.isAdmin() ? "1=0" : "assignee_id=" + actor.id();

        var rows = jdbc.query("SELECT DATE(window_start) d, COUNT(*) total, "
                        + "SUM(CASE WHEN status='COMPLETED' THEN 1 ELSE 0 END) completed "
                        + "FROM care_task WHERE window_start>=? AND " + taskScope + " GROUP BY DATE(window_start)",
                (rs, i) -> new Object[]{rs.getDate("d").toLocalDate(), rs.getLong("total"), rs.getLong("completed")},
                from);
        var byDate = new java.util.HashMap<LocalDate, long[]>();
        for (Object[] row : rows) {
            byDate.put((LocalDate) row[0], new long[]{(Long) row[1], (Long) row[2]});
        }
        List<TrendPoint> trend = new ArrayList<>();
        for (int i = 0; i < window; i++) {
            LocalDate d = today.minusDays(window - 1L - i);
            long[] v = byDate.getOrDefault(d, new long[]{0, 0});
            trend.add(new TrendPoint(d.toString(), v[0], v[1]));
        }

        List<BedUsage> usage = jdbc.query("""
                SELECT b.id, b.name, COUNT(bd.id) total,
                       COUNT(ar.id) occupied
                FROM building b
                LEFT JOIN floor f ON f.building_id = b.id
                LEFT JOIN room r ON r.floor_id = f.id
                LEFT JOIN bed bd ON bd.room_id = r.id AND bd.status='ENABLED'
                LEFT JOIN active_residency ar ON ar.bed_id = bd.id
                GROUP BY b.id, b.name ORDER BY b.sort_order, b.id
                """, (rs, i) -> new BedUsage(rs.getLong("id"), rs.getString("name"),
                rs.getLong("total"), rs.getLong("occupied")));

        return new DashboardCharts(trend, usage);
    }

    /** 数据范围摘要：护理员按其分配老人集合生成稳定哈希，分配变化后自然失效。 */
    private String scopeHash(CurrentUserView actor) {
        if (actor.isSupervisor()) {
            return "supervisor";
        }
        if (actor.isAdmin()) {
            return "admin";
        }
        List<Long> ids = jdbc.queryForList(
                "SELECT resident_id FROM resident_assignment WHERE caregiver_id=? AND status='ACTIVE' ORDER BY resident_id",
                Long.class, actor.id());
        StringBuilder sb = new StringBuilder("cg").append(actor.id()).append(':');
        ids.forEach(id -> sb.append(id).append(','));
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8))).substring(0, 16);
        } catch (Exception e) {
            return "cg" + actor.id();
        }
    }

    private long q(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    /** 业务提交后调用，使统计缓存失效。 */
    public void invalidate() {
        cache.evictPrefix("zyyh:dashboard:");
    }
}
