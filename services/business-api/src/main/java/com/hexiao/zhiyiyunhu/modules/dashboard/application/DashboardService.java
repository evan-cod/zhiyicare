package com.hexiao.zhiyiyunhu.modules.dashboard.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hexiao.zhiyiyunhu.modules.dashboard.dto.DashboardDtos.BedUsage;
import com.hexiao.zhiyiyunhu.modules.dashboard.dto.DashboardDtos.DashboardCharts;
import com.hexiao.zhiyiyunhu.modules.dashboard.dto.DashboardDtos.Overview;
import com.hexiao.zhiyiyunhu.modules.dashboard.dto.DashboardDtos.SystemOverview;
import com.hexiao.zhiyiyunhu.modules.dashboard.dto.DashboardDtos.TrendPoint;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.platform.redis.ScopedCache;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/** 工作台只缓存聚合结果。授权快照同时用于缓存分区和查询，避免分配切换时范围错位。 */
@Service
public class DashboardService {
    private final NamedParameterJdbcTemplate jdbc;
    private final ScopedCache cache;
    private final Clock clock;
    private final ResidentAccessApi access;

    public DashboardService(NamedParameterJdbcTemplate jdbc, ScopedCache cache, Clock clock, ResidentAccessApi access) {
        this.jdbc = jdbc;
        this.cache = cache;
        this.clock = clock.withZone(ZoneId.of("Asia/Shanghai"));
        this.access = access;
    }

    public SystemOverview system(CurrentUserView actor) {
        if (!actor.isAdmin() || !actor.hasPermission("system:manage")) {
            throw BusinessException.forbidden("无权查看系统概览");
        }
        // 管理员统计不关联入住关系、护理和报告表。
        return jdbc.queryForObject("""
                SELECT (SELECT COUNT(*) FROM sys_user WHERE status='ACTIVE') users_count,
                       (SELECT COUNT(*) FROM bed WHERE status='ENABLED') beds,
                       (SELECT COUNT(*) FROM building) buildings,
                       (SELECT COUNT(*) FROM knowledge_document WHERE status='PUBLISHED'
                           AND active_version_id IS NOT NULL) documents
                """, Map.of(), (r, i) -> new SystemOverview(r.getLong("users_count"), r.getLong("beds"),
                r.getLong("buildings"), r.getLong("documents"), OffsetDateTime.now(clock).toString()));
    }

    public Overview overview(CurrentUserView actor) {
        Scope scope = scope(actor);
        return cache.get(scope.key() + ":overview", new TypeReference<>() {}, () -> loadOverview(scope));
    }

    public DashboardCharts charts(CurrentUserView actor, int days) {
        Scope scope = scope(actor);
        int window = Math.max(1, Math.min(days, 31));
        return cache.get(scope.key() + ":charts:" + window, new TypeReference<>() {}, () -> loadCharts(scope, window));
    }

    private Overview loadOverview(Scope scope) {
        var args = scope.parameters();
        long residents = count("SELECT COUNT(*) FROM resident WHERE status<>'ARCHIVED'" + scope.filter("id"), args);
        long active = count("SELECT COUNT(*) FROM active_residency WHERE 1=1" + scope.filter("resident_id"), args);
        long beds = scope.all ? count("SELECT COUNT(*) FROM bed WHERE status='ENABLED'", args) : 0;
        long caregivers = scope.all ? count("""
                SELECT COUNT(DISTINCT ur.user_id) FROM sys_user_role ur JOIN sys_role r ON r.id=ur.role_id
                JOIN sys_user u ON u.id=ur.user_id WHERE r.code='CAREGIVER' AND u.status='ACTIVE'
                """, args) : 0;
        long overdue = count("""
                SELECT COUNT(*) FROM care_task WHERE status IN ('PENDING','IN_PROGRESS') AND window_end<=:now
                """ + scope.taskFilter(), args);
        Long reviews = scope.review ? count("""
                SELECT COUNT(*) FROM ai_report WHERE execution_status='SUCCEEDED' AND review_status='PENDING'
                """, args) : null;
        return jdbc.queryForObject("""
                SELECT COUNT(*) total, SUM(status='PENDING') pending, SUM(status='IN_PROGRESS') running,
                       SUM(status='COMPLETED') completed, SUM(status='CANCELLED') cancelled
                FROM care_task WHERE window_start>=:start AND window_start<:end
                """ + scope.taskFilter(), args, (r, i) -> new Overview(scope.all ? "ALL" : "ASSIGNED",
                scope.now.toString(), residents, active, beds, scope.all ? active : 0,
                scope.all ? Math.max(0, beds - active) : 0, r.getLong("total"), r.getLong("pending"),
                r.getLong("running"), r.getLong("completed"), r.getLong("cancelled"), caregivers, overdue, reviews));
    }

    private DashboardCharts loadCharts(Scope scope, int days) {
        LocalDate from = scope.now.toLocalDate().minusDays(days - 1L);
        var args = scope.parameters().addValue("fromDate", from.atStartOfDay());
        Map<LocalDate, TrendPoint> byDate = new HashMap<>();
        jdbc.query("""
                SELECT DATE(window_start) d, COUNT(*) total, SUM(status='COMPLETED') completed
                FROM care_task WHERE window_start>=:fromDate AND window_start<:end
                """ + scope.taskFilter() + " GROUP BY DATE(window_start)", args, rs -> {
            LocalDate date = rs.getObject("d", LocalDate.class);
            byDate.put(date, new TrendPoint(date.toString(), rs.getLong("total"), rs.getLong("completed")));
        });
        List<TrendPoint> trend = from.datesUntil(from.plusDays(days))
                .map(d -> byDate.getOrDefault(d, new TrendPoint(d.toString(), 0, 0))).toList();
        List<BedUsage> usage = !scope.all ? List.of() : jdbc.query("""
                SELECT b.id, b.name, COUNT(bd.id) total, COUNT(ar.id) occupied
                FROM building b LEFT JOIN floor f ON f.building_id=b.id
                LEFT JOIN room r ON r.floor_id=f.id LEFT JOIN bed bd ON bd.room_id=r.id AND bd.status='ENABLED'
                LEFT JOIN active_residency ar ON ar.bed_id=bd.id
                GROUP BY b.id, b.name ORDER BY b.sort_order, b.id
                """, (rs, i) -> new BedUsage(rs.getLong("id"), rs.getString("name"),
                rs.getLong("total"), rs.getLong("occupied")));
        return new DashboardCharts(trend, usage);
    }

    private long count(String sql, MapSqlParameterSource args) {
        Long result = jdbc.queryForObject(sql, args, Long.class);
        return result == null ? 0 : result;
    }

    private Scope scope(CurrentUserView actor) {
        if (!actor.isSupervisor() && !actor.isCaregiver()) throw BusinessException.forbidden("无护理数据权限");
        List<Long> ids = actor.isSupervisor() ? List.of() : access.scopedResidentIds(actor.id(), false);
        return new Scope(actor.id(), actor.isSupervisor(), actor.isSupervisor() && actor.hasPermission("report:review"),
                ids.stream().distinct().sorted().toList(), OffsetDateTime.now(clock));
    }

    private record Scope(long actor, boolean all, boolean review, List<Long> ids, OffsetDateTime now) {
        String key() {
            String prefix = "zyyh:dashboard:v2:" + now.toLocalDate() + ":";
            if (all) return prefix + "all:" + review;
            try {
                byte[] hash = MessageDigest.getInstance("SHA-256").digest(ids.toString().getBytes(StandardCharsets.UTF_8));
                return prefix + actor + ":" + HexFormat.of().formatHex(hash);
            } catch (NoSuchAlgorithmException ex) {
                throw new IllegalStateException(ex);
            }
        }
        String filter(String column) {
            if (all) return "";
            return ids.isEmpty() ? " AND 1=0" : " AND " + column + " IN (:ids)";
        }
        String taskFilter() {
            return all ? "" : " AND assignee_id=:actor" + filter("resident_id");
        }
        MapSqlParameterSource parameters() {
            return new MapSqlParameterSource("actor", actor).addValue("ids", ids)
                    .addValue("now", now.toLocalDateTime()).addValue("start", now.toLocalDate().atStartOfDay())
                    .addValue("end", now.toLocalDate().plusDays(1).atStartOfDay());
        }
    }

    public void invalidate() {
        cache.evictPrefix("zyyh:dashboard:");
    }
}
