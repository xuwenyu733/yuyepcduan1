package cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.schedule;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Slf4j
@Component
@EnableScheduling
public class SyncPondFishTypeSchedule {

    private static final String LOCK_KEY = "redis:lock:SyncPondFishTypeSchedule";

    private final RedissonClient redissonClient;
    private final NamedParameterJdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public SyncPondFishTypeSchedule(RedissonClient redissonClient, DataSource dataSource,
                                    TransactionTemplate transactions) {
        this.redissonClient = redissonClient;
        this.jdbc = new NamedParameterJdbcTemplate(dataSource);
        this.transactions = transactions;
    }

    @Scheduled(cron = "0 0 0/3 * * ?")
    public void scheduleMethod() {
        RLock lock = redissonClient.getLock(LOCK_KEY);
        if (!lock.tryLock()) {
            log.warn("SyncPondFishTypeSchedule 抢锁失败");
            return;
        }
        try {
            refresh(TenantContextHolder.getRequiredTenantId(), null);
        } catch (Exception ex) {
            log.error("[SyncPondFishTypeSchedule][执行异常]", ex);
        } finally {
            lock.unlock();
        }
    }

    /** 局部对账与定时任务使用同一口径。空集合不扩大范围，也不清理历史。 */
    public void refreshToday(long tenantId, Collection<Long> pondIds) {
        Objects.requireNonNull(pondIds, "必须指定鱼池");
        if (!pondIds.isEmpty()) {
            refresh(tenantId, Set.copyOf(pondIds));
        }
    }

    private void refresh(long tenantId, Set<Long> pondIds) {
        Long contextTenant = TenantContextHolder.getTenantId();
        if (tenantId <= 0 || (contextTenant != null && contextTenant != tenantId)) {
            throw new IllegalArgumentException("无效的统计租户");
        }
        transactions.executeWithoutResult(status -> replaceToday(tenantId, pondIds));
    }

    private void replaceToday(long tenantId, Set<Long> pondIds) {
        MapSqlParameterSource params = new MapSqlParameterSource("tenant", tenantId);
        Map<Long, Pond> ponds = new LinkedHashMap<>();
        // 同一池的定时重算和局部刷新串行执行，避免并发产生两套当日快照。
        jdbc.query("""
                SELECT id, dept_id, batch_number, fish_num FROM zk_pond
                WHERE tenant_id=:tenant AND deleted=0
                """ + (pondIds == null ? "" : " AND id IN (:ids)") + " ORDER BY id FOR UPDATE",
                params.addValue("ids", pondIds), (RowCallbackHandler) rs -> {
                    long id = rs.getLong("id");
                    ponds.put(id, new Pond(id, rs.getObject("dept_id", Long.class),
                            clean(rs.getString("batch_number")), rs.getObject("fish_num", Long.class)));
                });
        if (ponds.isEmpty()) return;

        LocalDateTime now = LocalDateTime.now();
        LocalDate day = now.toLocalDate();
        params.addValue("ids", ponds.keySet()).addValue("now", now)
                .addValue("year", day.getYear()).addValue("month", day.getMonthValue()).addValue("day", day.getDayOfMonth());
        jdbc.query("""
                SELECT d.pond_id,d.target_pond_id,d.add_type,d.fish_types,d.batch_number,d.fish_spec,
                       d.target_fish_spec,d.fish_num
                FROM zk_pond_fish_detail d
                JOIN zk_pond src ON src.id=d.pond_id AND src.tenant_id=d.tenant_id
                WHERE d.tenant_id=:tenant AND d.deleted=0 AND d.create_time <= :now
                  AND (d.pond_id IN (:ids) OR (d.add_type='-3' AND d.target_pond_id IN (:ids)))
                ORDER BY d.create_time,d.id
                """, params, (RowCallbackHandler) rs -> {
                    Pond source = ponds.get(rs.getLong("pond_id"));
                    Pond target = ponds.get(rs.getObject("target_pond_id", Long.class));
                    Lot lot = new Lot(clean(rs.getString("batch_number")), clean(rs.getString("fish_types")));
                    String spec = clean(rs.getString("fish_spec"));
                    long count = rs.getLong("fish_num");
                    switch (Objects.toString(rs.getString("add_type"), "")) {
                        case "1", "2" -> { // 投放、补苗或盘点调增
                            if (source != null) source.move(lot, spec, count, false);
                        }
                        case "-1", "-2", "-4" -> { // 销售、死亡或盘点调减
                            if (source != null) source.move(lot, spec, -count, false);
                        }
                        case "-3" -> {
                            if (source != null && source != target) source.move(lot, spec, -count, false);
                            if (target != null) {
                                String targetSpec = clean(rs.getString("target_fish_spec"));
                                // 同池分池行记录该批保留尾数，不能再次累加。
                                target.move(lot, targetSpec != null ? targetSpec : spec, count, source == target);
                            }
                        }
                    }
                });

        List<Object[]> rows = new ArrayList<>();
        ponds.values().forEach(pond -> pond.append(rows, tenantId, day));
        jdbc.update("""
                DELETE FROM zk_pond_fish_type WHERE tenant_id=:tenant AND deleted=0 AND pond_id IN (:ids)
                  AND static_year=:year AND static_month=:month AND static_day=:day
                """, params);
        if (pondIds == null) {
            LocalDate cutoff = day.minusDays(7);
            jdbc.update("""
                    DELETE FROM zk_pond_fish_type WHERE tenant_id=:tenant AND deleted=0
                      AND static_year * 10000 + static_month * 100 + static_day <= :cutoff
                    """, params.addValue("cutoff", cutoff.getYear() * 10000 + cutoff.getMonthValue() * 100 + cutoff.getDayOfMonth()));
        }
        for (int i = 0; i < rows.size(); i += 1000) {
            jdbc.getJdbcTemplate().batchUpdate("""
                    INSERT INTO zk_pond_fish_type
                    (tenant_id,dept_id,pond_id,batch_number,fish_type,fish_spec,fish_num,static_year,static_month,static_day)
                    VALUES (?,?,?,?,?,?,?,?,?,?)
                    """, rows.subList(i, Math.min(i + 1000, rows.size())));
        }
    }

    private static String clean(String value) {
        return value == null || value.isBlank() || "null".equalsIgnoreCase(value.trim()) ? null : value.trim();
    }

    private record Lot(String batch, String type) {}
    private record Balance(long count, String spec) {}

    // 规格随生长发生变化，不是库存标识。各池独立回放，避免按规格拆开后只保留正数。
    private static class Pond {
        final long id;
        final Long dept;
        final String batch;
        final Long stock;
        final Map<Lot, Balance> balances = new LinkedHashMap<>();

        Pond(long id, Long dept, String batch, Long stock) {
            this.id = id;
            this.dept = dept;
            this.batch = batch;
            this.stock = stock;
        }

        void move(Lot lot, String spec, long delta, boolean reset) {
            Balance prior = balances.get(lot);
            long count = reset || prior == null ? delta : Math.addExact(prior.count(), delta);
            if (prior != null && (spec == null || spec.matches("0+(\\.0+)?"))) spec = prior.spec();
            balances.put(lot, new Balance(count, spec));
        }

        void append(List<Object[]> rows, long tenantId, LocalDate day) {
            if (balances.isEmpty()) return;
            long net = balances.values().stream().mapToLong(Balance::count).sum();
            long total = stock != null ? stock : net;
            if (total <= 0) return;
            boolean mixed = batch != null && (batch.contains(",") || batch.contains("，"));
            boolean reconciled = total == net && balances.values().stream().noneMatch(b -> b.count() < 0);
            if (!mixed && reconciled) {
                balances.forEach((lot, balance) -> {
                    if (balance.count() > 0) rows.add(row(tenantId, day, lot, balance));
                });
                return;
            }

            // 混池或明细不完整时，主档只证明全池存量。保留共同属性，不猜测每个批次的份额。
            List<Lot> positive = balances.keySet().stream().filter(lot -> balances.get(lot).count() > 0).toList();
            List<String> types = positive.stream().map(Lot::type).distinct().toList();
            List<String> specs = positive.stream().map(lot -> balances.get(lot).spec()).distinct().toList();
            Lot group = new Lot(batch, types.size() == 1 ? types.get(0) : null);
            rows.add(row(tenantId, day, group, new Balance(total, specs.size() == 1 ? specs.get(0) : null)));
        }

        private Object[] row(long tenantId, LocalDate day, Lot lot, Balance balance) {
            return new Object[]{tenantId, dept, id, lot.batch(), lot.type(), balance.spec(), balance.count(),
                    day.getYear(), day.getMonthValue(), day.getDayOfMonth()};
        }
    }
}
