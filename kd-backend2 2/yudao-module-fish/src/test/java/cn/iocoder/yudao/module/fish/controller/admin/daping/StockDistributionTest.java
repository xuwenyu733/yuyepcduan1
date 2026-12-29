package cn.iocoder.yudao.module.fish.controller.admin.daping;

import cn.iocoder.yudao.framework.common.biz.system.permission.dto.DeptDataPermissionRespDTO;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseInItemDO;
import cn.iocoder.yudao.module.fish.controller.admin.daping.fishbatch.FishDetail2Node;
import cn.iocoder.yudao.module.fish.controller.admin.daping.fishbatch.FishNode;
import cn.iocoder.yudao.module.fish.controller.admin.daping.fishbatch.FishNodeDetail;
import cn.iocoder.yudao.module.fish.controller.admin.daping.fishbatch.SplitForIn;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkfishoperationlog.ZkFishOperationLogDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpond.ZkPondDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfishdetail.ZkPondFishDetailDO;
import cn.iocoder.yudao.module.fish.dal.mysql.daping.DaPingMapper;
import cn.iocoder.yudao.module.fish.service.zkpond.ZkPondService;
import cn.iocoder.yudao.module.fish.utils.DeptScopeSupport;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import cn.iocoder.yudao.module.system.service.dept.DeptService;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StockDistributionTest {
    @AfterEach void clearLogin() {
        SecurityContextHolder.clearContext();
        TenantContextHolder.clear();
    }

    @Test void siteAdminCannotSeeOtherSitesEvenWhenAnOldClientSendsTheWrongId() {
        var controller = new DaPingController();
        var permissions = mock(PermissionApi.class);
        var departments = mock(DeptService.class);
        var support = mock(DeptScopeSupport.class);
        ReflectionTestUtils.setField(controller, "alarmPermissions", permissions);
        ReflectionTestUtils.setField(controller, "alarmDepartments", departments);
        ReflectionTestUtils.setField(controller, "deptScopeSupport", support);
        assertEquals(DeptScopeSupport.DENIED_DEPT_IDS, controller.stockDepartments(null));

        LoginUser user = new LoginUser();
        user.setId(180L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        DeptDataPermissionRespDTO grant = new DeptDataPermissionRespDTO();
        grant.setDeptIds(Set.of(121L));
        when(permissions.hasAnyRoles(180L, "ke_admin")).thenReturn(true);
        when(permissions.getDeptDataPermission(180L)).thenReturn(grant);
        when(departments.getChildDeptIdListFromCache(121L)).thenReturn(Set.of(150L));
        for (Long requested : new Long[]{null, 1L, 108L, 121L}) {
            assertEquals(List.of(121L), controller.stockDepartments(requested));
        }
        grant.setDeptIds(Set.of(121L, 150L));
        assertEquals(Set.of(121L, 150L), Set.copyOf(controller.stockDepartments(121L)));
        assertEquals(List.of(150L), controller.stockDepartments(150L));
        grant.setAll(true);
        when(support.resolveDeptIds(null)).thenReturn(null);
        assertNull(controller.stockDepartments(null));
    }

    @Test void ignoresDeletedTransfersAndSnapshotsAndRequiresBothEndsOfASplitToBeVisible() throws Exception {
        var ds = new UnpooledDataSource("org.h2.Driver", "jdbc:h2:mem:stock;MODE=MySQL", "sa", "");
        var config = new Configuration(new Environment("test", new JdbcTransactionFactory(), ds));
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(DaPingMapper.class);
        try (var session = new SqlSessionFactoryBuilder().build(config).openSession();
             var sql = session.getConnection().createStatement()) {
            sql.execute("CREATE TABLE zk_pond(id bigint, tenant_id bigint, dept_id bigint, deleted int)");
            sql.execute("INSERT INTO zk_pond VALUES (1,1,121,0),(2,1,121,0),(3,1,108,0),(4,1,121,1),(5,2,121,0)");
            sql.execute("""
                    CREATE TABLE zk_pond_fish_detail(id bigint, tenant_id bigint, dept_id bigint, deleted int,
                        pond_id bigint, target_pond_id bigint, add_type varchar(4), create_time timestamp)
                    """);
            sql.execute("""
                    INSERT INTO zk_pond_fish_detail VALUES
                        (11,1,NULL,0,1,NULL,'1',NULL), (12,1,121,1,1,NULL,'1',NULL),
                        (13,1,121,0,1,2,'-3',NULL), (14,1,121,0,1,3,'-3',NULL),
                        (15,1,121,0,4,NULL,'1',NULL), (16,2,121,0,5,NULL,'1',NULL),
                        (17,1,108,0,3,NULL,'1',NULL), (18,1,121,1,1,2,'-3',NULL)
                    """);
            var mapper = session.getMapper(DaPingMapper.class);
            assertEquals(List.of(11L, 13L), mapper.selectStockMovements(1L, List.of(121L)).stream()
                    .map(ZkPondFishDetailDO::getId).toList());
            assertEquals(List.of(11L, 13L, 14L, 17L), mapper.selectStockMovements(1L, null).stream()
                    .map(ZkPondFishDetailDO::getId).toList());

            sql.execute("""
                    INSERT INTO zk_pond_fish_detail VALUES
                        (19,1,121,0,1,NULL,'2','2001-01-01'),(20,1,121,0,1,NULL,'1','2999-01-01')
                    """);
            session.clearCache(); // JDBC 直接插入后使 MyBatis 一级缓存失效
            assertEquals(Set.of(11L, 13L, 19L), Set.copyOf(mapper.selectStockMovements(1L, List.of(121L))
                    .stream().map(ZkPondFishDetailDO::getId).toList()));
            sql.execute("CREATE TABLE erp_purchase_in(id bigint, tenant_id bigint, dept_id bigint, deleted int)");
            sql.execute("INSERT INTO erp_purchase_in VALUES (1,1,121,0), (2,2,121,0), (3,1,108,0), (4,1,121,1)");
            sql.execute("""
                    CREATE TABLE erp_purchase_in_items(id bigint, in_id bigint, tenant_id bigint, dept_id bigint, deleted int,
                        relation_order_no varchar(32), product_no varchar(32), product_name varchar(32),
                        supplier_name varchar(32), standard varchar(32), count decimal, create_time timestamp)
                    """);
            sql.execute("""
                    INSERT INTO erp_purchase_in_items(id,in_id,tenant_id,dept_id,deleted,relation_order_no) VALUES
                      (1,1,1,NULL,0,'A'), (2,2,2,121,0,'A'), (3,3,1,121,0,'A'), (4,4,1,121,0,'A'),
                      (5,1,1,121,1,'B'), (6,1,1,121,0,'C'), (7,1,1,108,0,'A')
                    """);
            assertEquals(List.of(1L), mapper.selectStockPurchases(1L, List.of(121L), Set.of("A","B"))
                    .stream().map(ErpPurchaseInItemDO::getId).toList());

            sql.execute("""
                    CREATE TABLE zk_fish_operation_log(id bigint, tenant_id bigint, pond_id bigint, deleted int,
                        log_type varchar(8), log_day varchar(10), curr_fish_num bigint)
                    """);
            sql.execute("""
                    INSERT INTO zk_fish_operation_log VALUES
                        (1,1,1,0,'-2.4','2001-01-01',10), (2,1,1,0,'-2.4','2001-01-01',20),
                        (3,1,1,1,'-2.4','2001-01-02',30), (4,1,1,0,'-2.3','2001-01-03',40),
                        (5,1,1,0,'-2.4','2999-01-01',50)
                    """);
            assertEquals(List.of(20L), mapper.selectLatestStockLogs(1L, Set.of(1L)).stream()
                    .map(ZkFishOperationLogDO::getCurrFishNum).toList());
        }
    }

    @Test void firstVisitUsesLiveCountsEvenBeforeTheFirstStatisticsRun() {
        TenantContextHolder.setTenantId(1L);
        var builder = new FishDetail2Node();
        var ponds = mock(ZkPondService.class);
        var mapper = mock(DaPingMapper.class);
        ReflectionTestUtils.setField(builder, "zkPondService", ponds);
        ReflectionTestUtils.setField(builder, "daPingMapper", mapper);
        var ids = Set.of(364L, 365L, 368L);
        when(ponds.getZkPondList(ids)).thenReturn(List.of(
                new ZkPondDO(364L, 7730L), new ZkPondDO(365L, 8832L), new ZkPondDO(368L, 221L)));
        when(mapper.selectLatestStockLogs(1L, ids)).thenReturn(List.of());
        var nodes = List.of(new FishNode("A", BigDecimal.valueOf(6000), "52").setPondId(364L),
                new FishNode("B", BigDecimal.valueOf(10000), "52").setPondId(365L),
                new FishNode("B", BigDecimal.valueOf(40), "种鱼").setPondId(368L));
        nodes.forEach(node -> node.setWorkshopName("车间").setPondScale(BigDecimal.valueOf(50)));
        builder.normalEnhancer4Nodes(nodes);
        assertEquals(List.of(7730L, 8832L, 221L), nodes.stream()
                .map(node -> node.getRealTimeStoragePool().longValueExact()).toList());
        assertEquals("种鱼", nodes.get(2).getFishSpec());
    }

    @Test void zeroWeightDoesNotOverwriteTextSpecification() {
        var node = new FishNode("A", BigDecimal.valueOf(40), "种鱼")
                .build_fishNodeDetailList(new FishNodeDetail());
        var log = new ZkFishOperationLogDO();
        log.setCurrFishNum(221L);
        log.setFishSpec("0.00");
        node.build_operationLog(log);
        assertEquals("种鱼", node.getFishSpec());
        assertEquals(BigDecimal.valueOf(221), node.getRealTimeStoragePool());
        log.setFishSpec("55.6");
        assertEquals("55.6", node.build_operationLog(log).getFishSpec());
    }

    @Test void preservesTransferSpecTextWhenNoWeightIsRecorded() {
        var detail = new ZkPondFishDetailDO();
        detail.setFishSpec("种鱼");
        detail.setFishNum(40L);
        detail.setSevenDayMortalityRate(null);
        detail.setCreateTime(java.time.LocalDateTime.of(2026, 12, 5, 12, 0));
        var node = new FishDetail2Node().detailList2Node(List.of(detail), "push");
        var transfer = node.getFishNodeDetailList().get(0).getTransferPoList().get(0);
        assertEquals("种鱼", transfer.getTransferFishSpecText());
        assertNull(transfer.getTransferSevenDayMortalityRatePer());
    }

    @Test void separatesPendingAndMixedPondsWithoutDuplicatingInventory() {
        TenantContextHolder.setTenantId(1L);
        var builder = new FishDetail2Node();
        var ponds = mock(ZkPondService.class);
        var mapper = mock(DaPingMapper.class);
        ReflectionTestUtils.setField(builder, "zkPondService", ponds);
        ReflectionTestUtils.setField(builder, "daPingMapper", mapper);
        ReflectionTestUtils.setField(builder, "splitForIn", new SplitForIn());
        when(ponds.getZkPondList(anySet())).thenReturn(List.of(
                new ZkPondDO(355L, 8556L), new ZkPondDO(356L, 13417L), new ZkPondDO(357L, 10979L),
                new ZkPondDO(364L, 7730L), new ZkPondDO(365L, 8832L), new ZkPondDO(368L, 221L)));
        var rows = List.of(stockInput(355, "0302", 9061), stockInput(356, "0303", 13834),
                stockInput(357, "0303", 11143), stockInput(364, "0305", 6000),
                stockInput(364, "0802", 4000), stockInput(365, "0802", 10000),
                stockInput(368, null, 40), stockInput(368, null, 191).setAddType("2"));
        var items = List.of("0302", "0303", "0305", "0802").stream()
                .map(no -> ErpPurchaseInItemDO.builder().relationOrderNo(no).standard("80g")
                        .count(BigDecimal.TEN).build())
                .peek(item -> item.setCreateTime(java.time.LocalDateTime.of(2026, 12, 8, 0, 0))).toList();
        var trees = builder.buildStockTrees(rows, items);
        assertEquals(5, trees.size());
        assertEquals(6L, trees.stream().flatMap(t -> t.selectSonNodes().stream()).count());
        assertEquals(49735L, trees.stream().mapToLong(t -> t.getRoot().getRealTimeStoragePool().longValueExact()).sum());
        assertEquals(8832L, trees.get(2).getRoot().getRealTimeStoragePool().longValueExact());
        var mixed = trees.get(3).getRoot();
        assertEquals(FishNode.SourceKind.MIXED, mixed.getSourceKind());
        assertEquals(List.of("0305","0802"), mixed.getSourceBatchNumbers());
        assertNull(mixed.getOriginBatchNumber());
        assertEquals(7730L, mixed.getRealTimeStoragePool().longValueExact());
        var pending = trees.get(4);
        assertEquals(FishNode.SourceKind.PENDING, pending.getRoot().getSourceKind());
        assertTrue(pending.getRoot().getSourceBatchNumbers().isEmpty());
        assertNull(pending.getRoot().getBatchNumber());
        assertEquals(221L, pending.getRoot().getRealTimeStoragePool().longValueExact());
        var pond = pending.selectSonNodes().get(0);
        assertEquals("种鱼", pond.getFishSpec());
        var transfers = pond.getFishNodeDetailList().get(0).getTransferPoList();
        assertEquals(2, transfers.size());
        assertEquals("2", transfers.get(1).getAddType());
        assertEquals(191L, transfers.get(1).getTransferFishNum());
        assertEquals(1, builder.buildStockTrees(rows.subList(6,8), List.of()).size());
    }

    private ZkPondFishDetailDO stockInput(long pond, String batch, long quantity) {
        var d = new ZkPondFishDetailDO().setAddType("1").setPondId(pond).setBatchNumber(batch)
                .setFishNum(quantity).setFishSpec(batch == null ? "种鱼" : "52");
        d.setCreateTime(java.time.LocalDateTime.of(2026, 12, 5, 12, 0));
        return d;
    }
}
