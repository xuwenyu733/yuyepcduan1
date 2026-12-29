package cn.iocoder.yudao.module.fish.controller.admin.zkfishoperationlog.to;

import cn.iocoder.yudao.module.fish.dal.dataobject.zkfishoperationlog.ZkFishOperationLogDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpond.ZkPondDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfishdetail.ZkPondFishDetailDO;
import cn.iocoder.yudao.module.fish.dal.mysql.zkfishoperationlog.ZkFishOperationLogMapper;
import cn.iocoder.yudao.module.fish.service.zkfishoperationlog.ZkFishOperationLogService;
import cn.iocoder.yudao.module.fish.service.zkpond.ZkPondService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static cn.iocoder.yudao.module.fish.controller.admin.zkfishoperationlog.to.ListToAnalysisTool.PondMetadata;
import static cn.iocoder.yudao.module.fish.controller.admin.zkfishoperationlog.to.ListToAnalysisTool.resolveMetadata;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PondLogMetadataTest {
    @Test
    void laterStockingDoesNotInflateEarlierDailyCounts() {
        var pond = Map.<String, Object>of("pf_push_num", 231L);
        var events = new java.util.TreeMap<>(Map.of("2026-12-05", 40L, "2026-12-19", 191L));
        assertEquals(0L, ListToAnalysisTool.resolvePushNum(pond, events, "2026-12-04"));
        assertEquals(40L, ListToAnalysisTool.resolvePushNum(pond, events, "2026-12-05"));
        assertEquals(40L, ListToAnalysisTool.resolvePushNum(pond, events, "2026-12-18"));
        assertEquals(231L, ListToAnalysisTool.resolvePushNum(pond, events, "2026-12-19"));
        assertEquals(231L, ListToAnalysisTool.resolvePushNum(pond, events, "2026-12-29"));
        assertEquals(231L, ListToAnalysisTool.resolvePushNum(pond, null, "2026-12-29"));
        events.remove("2026-12-05");
        assertEquals(231L, ListToAnalysisTool.resolvePushNum(pond, events, "2026-12-29"));
    }

    private static final Map<String, Object> DETAIL = Map.of(
            "single_batch", "B1", "single_types", "4", "single_spec", "种鱼", "single_stock", 221);

    @Test
    void restoresTextSpecOnADayWithoutDeaths() {
        var row = Map.<String, Object>of("fish_spec", "0.00");
        assertEquals(new PondMetadata("B1", "4", "种鱼"), resolveMetadata(row, Map.of(), DETAIL, 221));
    }

    @Test
    void restoresSameDaySpecWhenStockingAndMortalityProduceTwoClosingCounts() {
        var row = Map.<String, Object>of("log_day", "2026-12-05", "fish_spec", "0.00", "batch_number", "B1");
        var detail = Map.<String, Object>of("d_day", "2026-12-05", "dead_num", 2,
                "single_batch", "B1", "single_types", "4", "single_spec", "种鱼");
        assertEquals(new PondMetadata("B1", "4", "种鱼"), resolveMetadata(row, Map.of(), detail, 38));
        assertEquals(new PondMetadata(null, null, null),
                resolveMetadata(Map.of("log_day", "2026-12-06"), Map.of(), detail, 38));
    }

    @Test
    void preservesRecordedValuesAndRejectsMismatchedBatches() {
        var recorded = Map.<String, Object>of("batch_number", "B1", "fish_types", "4", "fish_spec", "62.5");
        assertEquals(new PondMetadata("B1", "4", "62.5"), resolveMetadata(recorded, Map.of(), DETAIL, 221));
        assertEquals(new PondMetadata("B2", null, null),
                resolveMetadata(Map.of(), Map.of("pf_batch", "B2"), DETAIL, 221));
        assertEquals(new PondMetadata("B1", "3", null),
                resolveMetadata(Map.of("batch_number", "B1", "fish_types", "3"), Map.of(), DETAIL, 221));
    }

    @Test
    void doesNotCarryMetadataAcrossAStockChangeOrAnAmbiguousTransfer() {
        var empty = new PondMetadata(null, null, null);
        assertEquals(empty, resolveMetadata(Map.of(), Map.of(), DETAIL, 0));
        assertEquals(empty, resolveMetadata(Map.of(), Map.of(), DETAIL, 222));
        assertEquals(empty, resolveMetadata(Map.of(), Map.of(), null, 221));
        assertEquals(empty, resolveMetadata(Map.of(), Map.of(),
                Map.of("single_batch", "B1,B2", "single_stock", 221), 221));
    }

    @Test
    void preservesOnlyTheKnownTextSpecForStockWithoutAPurchaseSource() {
        var detail = Map.<String, Object>of("single_spec", "种鱼", "single_stock", 221);
        var today = Map.<String, Object>of("fish_spec", "0.00");
        assertEquals(new PondMetadata(null, null, "种鱼"), resolveMetadata(today, Map.of(), detail, 221));
        assertEquals(new PondMetadata(null, null, "0.00"), resolveMetadata(today, Map.of(), detail, 222));
        assertEquals(new PondMetadata(null, null, null),
                resolveMetadata(Map.of(), Map.of(), Map.of("single_spec", "52", "single_stock", 221), 221));
    }

    @Test
    void generatedPondDeathsHaveTheirSystemIdBeforeSaving() {
        var tool = new ListToAnalysisTool();
        var ponds = mock(ZkPondService.class);
        ReflectionTestUtils.setField(tool, "zkPondService", ponds);
        ReflectionTestUtils.setField(tool, "zkFishOperationLogService", mock(ZkFishOperationLogService.class));
        var pond = new ZkPondDO();
        pond.setId(368L);
        pond.setPondSystemId(34L);
        when(ponds.getZkPondList(Set.of(368L))).thenReturn(List.of(pond));
        var detail = new ZkPondFishDetailDO();
        detail.setPondId(368L);
        detail.setFishNum(3L);
        detail.setFishSpec("种鱼");
        detail.setCreateTime(LocalDateTime.of(2026, 12, 25, 13, 30));
        var daily = tool.execute(List.of(detail)).stream().filter(r -> "-2.4".equals(r.getLogType())).findFirst().orElseThrow();
        assertEquals(34L, daily.getPondSystemId());
        assertEquals(3L, daily.getDayFishNum());
        assertEquals("种鱼", daily.getFishSpec());
    }

    @Test
    void singleBatchFilterUsesBoundTokensForMixedPonds() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), ZkFishOperationLogDO.class);
        var query = ZkFishOperationLogMapper.activeLogQuery("-2.4", null, "B1");
        assertTrue(query.getSqlSegment().contains("FIND_IN_SET("));
        assertTrue(query.getParamNameValuePairs().containsValue("B1"));
        var other = ZkFishOperationLogMapper.activeLogQuery("-2.1", null, "B1");
        assertTrue(other.getSqlSegment().contains("batch_number ="));
    }

    @Test
    void lateHistoricalRowsDoNotReplaceTodayAndCostsIgnoreDeletedOrUnidentifiedStock() throws Exception {
        var ds = new UnpooledDataSource("org.h2.Driver", "jdbc:h2:mem:pond_logs;MODE=MySQL;DATABASE_TO_LOWER=TRUE", "sa", "");
        var config = new Configuration(new Environment("test", new JdbcTransactionFactory(), ds));
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(ZkFishOperationLogMapper.class);
        try (var session = new SqlSessionFactoryBuilder().build(config).openSession();
             var sql = session.getConnection().createStatement()) {
            var mapper = session.getMapper(ZkFishOperationLogMapper.class);
            sql.execute("""
                    CREATE TABLE zk_fish_operation_log(id bigint, tenant_id bigint, deleted int, pond_id bigint,
                        log_day date, log_type varchar(8))
                    """);
            sql.execute("""
                    INSERT INTO zk_fish_operation_log VALUES
                        (1,1,0,368,CURRENT_DATE,'-2.4'), (2,1,0,368,CURRENT_DATE,'-2.4'),
                        (3,1,0,368,'2001-01-01','-2.4'), (4,1,1,368,CURRENT_DATE,'-2.4'),
                        (5,1,0,368,'2999-01-01','-2.4'), (6,1,0,368,CURRENT_DATE,'-2.3')
                    """);
            var rows = mapper.getByLogType(new QueryWrapper<ZkFishOperationLogDO>().eq("log_type", "-2.4"));
            assertEquals(List.of(2L), rows.stream().map(ZkFishOperationLogDO::getId).toList());
            sql.execute("""
                    CREATE TABLE zk_pond_fish_detail(tenant_id bigint, deleted int, pond_id bigint, target_pond_id bigint,
                        add_type varchar(4), product_no varchar(16), batch_number varchar(16), fish_num bigint)
                    """);
            sql.execute("CREATE TABLE erp_product(tenant_id bigint, deleted int, product_no varchar(16), purchase_price decimal)");
            sql.execute("INSERT INTO erp_product VALUES (1,0,'P1',2), (2,0,'P1',100), (1,1,'P1',10), (1,0,'',20)");
            sql.execute("""
                    INSERT INTO zk_pond_fish_detail VALUES
                        (1,0,365,NULL,'1','P1','A',100), (1,1,365,NULL,'1','P1','A',100),
                        (1,0,368,NULL,'1',NULL,NULL,40), (1,0,368,NULL,'1','',NULL,40),
                        (1,1,365,368,'-3','P1','A',5)
                    """);
            var costs = mapper.staticCost();
            assertEquals(1, costs.size());
            assertEquals(200L, ((Number) costs.get(0).get("fish_cost")).longValue());
            var nulls = new HashMap<String, Object>();
            nulls.put("fish_cost", null);
            nulls.put("fish_price", null);
            var log = new ZkFishOperationLogDO();
            log.setBiologyCost(BigDecimal.TEN);
            assertEquals(BigDecimal.TEN, log.build_map(nulls).getBiologyCost());
        }
    }
}
