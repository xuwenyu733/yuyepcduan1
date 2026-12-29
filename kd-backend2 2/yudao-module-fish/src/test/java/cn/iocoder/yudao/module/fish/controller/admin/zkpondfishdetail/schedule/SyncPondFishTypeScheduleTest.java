package cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.schedule;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SyncPondFishTypeScheduleTest {
    private JdbcTemplate sql;
    private SyncPondFishTypeSchedule task;
    private final LocalDate today = LocalDate.now();
    private final RedissonClient redis = mock(RedissonClient.class);
    private final RLock lock = mock(RLock.class);

    @BeforeEach
    void setUp() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        sql = new JdbcTemplate(ds);
        sql.execute("CREATE TABLE zk_pond(id bigint PRIMARY KEY,tenant_id bigint,dept_id bigint,batch_number varchar,fish_num bigint,deleted int)");
        sql.execute("""
                CREATE TABLE zk_pond_fish_detail(
                    id bigint AUTO_INCREMENT PRIMARY KEY,tenant_id bigint DEFAULT 1,pond_id bigint,target_pond_id bigint,
                    add_type varchar(3),fish_num bigint,fish_types varchar,batch_number varchar,fish_spec varchar,
                    target_fish_spec varchar,deleted int DEFAULT 0,create_time timestamp)
                """);
        sql.execute("""
                CREATE TABLE zk_pond_fish_type(
                    tenant_id bigint,dept_id bigint,pond_id bigint,batch_number varchar,fish_type varchar,fish_spec varchar,
                    fish_num bigint,static_year int,static_month int,static_day int,deleted int DEFAULT 0)
                """);
        when(redis.getLock(anyString())).thenReturn(lock);
        when(lock.tryLock()).thenReturn(true);
        task = new SyncPondFishTypeSchedule(redis, ds, new TransactionTemplate(new DataSourceTransactionManager(ds)));
    }

    private void move(int pond, String op, int number, String type, String batch, String spec) {
        sql.update("""
                INSERT INTO zk_pond_fish_detail(pond_id,add_type,fish_num,fish_types,batch_number,fish_spec,create_time)
                VALUES(?,?,?,?,?,?,?)
                """, pond, op, number, type, batch, spec, today.minusDays(1).atStartOfDay());
    }

    private void snapshot(int tenant, int pond, int count, LocalDate day) {
        sql.update("""
                INSERT INTO zk_pond_fish_type(tenant_id,pond_id,fish_num,static_year,static_month,static_day)
                VALUES(?,?,?,?,?,?)
                """, tenant, pond, count, day.getYear(), day.getMonthValue(), day.getDayOfMonth());
    }

    @Test
    void repeatsTheBroodstockReplayWithoutRevivingDeletedRowsOrAttachingUnknownMetadata() {
        // 不提供主档数量，确保测试覆盖实际回放逻辑。
        sql.execute("INSERT INTO zk_pond VALUES(368,1,121,NULL,NULL,0),(369,1,121,NULL,0,0)");
        snapshot(1, 368, 60, today);
        snapshot(1, 369, 5, today);
        snapshot(2, 368, 13, today);
        snapshot(1, 368, 1, today.minusDays(8));
        move(368, "1", 40, "4", "OLD", "种鱼");
        move(368, "-2", 10, "4", "OLD", "种鱼");
        sql.execute("UPDATE zk_pond_fish_detail SET deleted=1");
        move(368, "1", 40, null, null, "种鱼");
        move(368, "-2", 3, null, null, "种鱼");
        move(368, "2", 191, null, null, "种鱼");
        move(368, "-2", 7, null, null, "种鱼");
        move(368, "1", 8, "3", "FUTURE", "80");
        sql.update("UPDATE zk_pond_fish_detail SET create_time=? WHERE batch_number='FUTURE'", LocalDateTime.now().plusDays(1));
        move(368, "1", 10, "3", "FOREIGN", "80");
        sql.execute("UPDATE zk_pond_fish_detail SET tenant_id=2 WHERE batch_number='FOREIGN'");

        for (int i = 0; i < 2; i++) task.refreshToday(1L, List.of(368L));
        assertEquals(4, sql.queryForObject("SELECT COUNT(*) FROM zk_pond_fish_type", Integer.class));
        assertEquals(221L, sql.queryForObject("""
                SELECT fish_num FROM zk_pond_fish_type WHERE pond_id=368 AND tenant_id=1 AND dept_id=121
                AND batch_number IS NULL AND fish_type IS NULL AND fish_spec='种鱼'
                """, Long.class));
        assertEquals(13L, sql.queryForObject("SELECT fish_num FROM zk_pond_fish_type WHERE tenant_id=2", Long.class));
    }

    @Test
    void keepsDifferentBatchesSeparateButTreatsSpecChangesInTheSameBatchAsGrowth() {
        sql.execute("INSERT INTO zk_pond VALUES(1,1,121,NULL,NULL,0),(2,1,121,'B,A',7730,0)");
        move(1, "1", 100, "4", "A", "50g");
        move(1, "1", 50, "4", "B", "50g");
        move(1, "-2", 5, "4", "A", "55.6");
        move(1, "-4", 4, "4", "A", "55.6");
        move(1, "-1", 1, "4", "B", "50g");
        move(2, "1", 6000, "3", "A", "52");
        move(2, "1", 4000, "3", "B", "52");
        task.refreshToday(1L, List.of(1L, 2L));
        assertEquals(3, sql.queryForObject("SELECT COUNT(*) FROM zk_pond_fish_type", Integer.class));
        assertEquals(91L, sql.queryForObject("SELECT fish_num FROM zk_pond_fish_type WHERE batch_number='A' AND fish_spec='55.6'", Long.class));
        assertEquals(49L, sql.queryForObject("SELECT fish_num FROM zk_pond_fish_type WHERE batch_number='B'", Long.class));
        assertEquals(7730L, sql.queryForObject("""
                SELECT fish_num FROM zk_pond_fish_type WHERE pond_id=2 AND fish_type='3' AND batch_number='B,A' AND fish_spec='52'
                """, Long.class));
    }

    @Test
    void replaysARestrictedTransferFromBothSidesAndHandlesSelfSplitsOnce() {
        sql.execute("INSERT INTO zk_pond VALUES(1,1,121,'A',NULL,0),(2,1,121,'A',NULL,0)");
        move(1, "1", 100, "3", "A", "80");
        move(1, "-3", 30, "3", "A", "80");
        sql.execute("UPDATE zk_pond_fish_detail SET target_pond_id=2,target_fish_spec='90' WHERE fish_num=30");
        move(1, "-3", 70, "3", "A", "80");
        sql.execute("UPDATE zk_pond_fish_detail SET target_pond_id=1,target_fish_spec='85' WHERE fish_num=70");
        task.refreshToday(1L, List.of(1L));
        task.refreshToday(1L, List.of(2L));
        assertEquals(70L, sql.queryForObject("SELECT fish_num FROM zk_pond_fish_type WHERE pond_id=1 AND fish_spec='85'", Long.class));
        assertEquals(30L, sql.queryForObject("SELECT fish_num FROM zk_pond_fish_type WHERE pond_id=2 AND fish_spec='90'", Long.class));
    }

    @Test
    void scheduledRunKeepsSevenDaysWithinTheCurrentTenant() {
        sql.execute("INSERT INTO zk_pond VALUES(1,1,121,'A',95,0)");
        move(1, "1", 100, "4", "A", "50");
        snapshot(1, 1, 1, today.minusDays(7));
        snapshot(1, 1, 2, today.minusDays(6));
        snapshot(2, 1, 3, today.minusDays(8));
        TenantContextHolder.setTenantId(1L);
        try {
            task.scheduleMethod();
            assertThrows(IllegalArgumentException.class, () -> task.refreshToday(2L, List.of(1L)));
        } finally {
            TenantContextHolder.clear();
        }
        verify(lock).unlock();
        assertEquals(List.of(2L, 3L, 95L), sql.queryForList("SELECT fish_num FROM zk_pond_fish_type ORDER BY fish_num", Long.class));
    }

    @Test
    void failedInsertRollsBackTheDeletionOfTheOldSnapshot() {
        sql.execute("INSERT INTO zk_pond VALUES(1,1,121,'A',100,0)");
        snapshot(1, 1, 20, today);
        move(1, "1", 100, "4", "A", "50");
        sql.execute("ALTER TABLE zk_pond_fish_type ADD CHECK (fish_num < 100)");
        assertThrows(DataIntegrityViolationException.class, () -> task.refreshToday(1L, List.of(1L)));
        assertEquals(20L, sql.queryForObject("SELECT fish_num FROM zk_pond_fish_type", Long.class));
    }
}
