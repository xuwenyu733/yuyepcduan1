package cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail;

import cn.iocoder.yudao.framework.common.exception.CommonException;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.fish.controller.admin.zkfishoperationlog.ZkFishOperationLogController;
import cn.iocoder.yudao.module.fish.controller.admin.zkfishoperationlog.to.ListToAnalysisTool;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkfishoperationlog.ZkFishOperationLogDO;
import cn.iocoder.yudao.module.fish.service.zkfishoperationlog.ZkFishOperationLogService;
import cn.iocoder.yudao.module.fish.service.zkpondfishdetail.ZkPondFishDetailService;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.vo.ZkPondFishDetailCreateReqVO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpond.ZkPondDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfish.ZkPondFishDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfishdetail.ZkPondFishDetailDO;
import cn.iocoder.yudao.module.fish.dal.mysql.zkpondfish.ZkPondFishMapper;
import cn.iocoder.yudao.module.fish.service.zkpond.ZkPondService;
import cn.iocoder.yudao.module.fish.service.zkpondfish.ZkPondFishServiceImpl;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DeathWriteTest {
    private final ZkPondFishMapper stocks = mock(ZkPondFishMapper.class);
    private final ZkPondService ponds = mock(ZkPondService.class);
    private final ZkPondFishServiceImpl service = new ZkPondFishServiceImpl();

    DeathWriteTest() {
        ReflectionTestUtils.setField(service, "zkPondFishMapper", stocks);
        ReflectionTestUtils.setField(service, "zkPondService", ponds);
    }

    private static ZkPondFishDO stock(Long pond) {
        var row = new ZkPondFishDO();
        row.setPondId(pond);
        row.setDeptId(121L);
        row.setBatchNumber("B1");
        row.setFishNum(221L);
        row.setDeadFishNum(10L);
        row.setPushFishNum(231L);
        return row;
    }

    @Test void createCorrectDeleteApplyOnlyTheDeltaAndRestoreBatchAndPond() {
        var pond = stock(368L);
        pond.setDetailJson("{\"detailJson\":[{\"productNo\":\"P1\",\"fishSpec\":\"种鱼\",\"fishNum\":221}]}");
        var batch = stock(null);
        when(stocks.selectOne(any())).thenReturn(pond);
        when(stocks.selectList(ArgumentMatchers.<Wrapper<ZkPondFishDO>>any())).thenReturn(List.of(batch));
        var detail = new ZkPondFishDetailDO();
        detail.setPondId(368L);
        detail.setProductNo("P1");
        detail.setBatchNumber("B1");
        service.updateDead(detail, -1L);
        assertEquals(220L, pond.getFishNum());
        assertEquals(11L, batch.getDeadFishNum());
        service.updateDead(detail, -2L);
        service.updateDead(detail, 0L);
        assertEquals(218L, batch.getFishNum());
        assertTrue(pond.getDetailJson().contains("\"fishNum\":218"));
        service.updateDead(detail, 3L);
        for (var row : List.of(pond, batch)) {
            assertEquals(221L, row.getFishNum());
            assertEquals(10L, row.getDeadFishNum());
            assertEquals(231L, row.getPushFishNum());
        }
        assertTrue(pond.getDetailJson().contains("\"fishNum\":221"));
        assertTrue(pond.getDetailJson().contains("种鱼"));
        var updates = ArgumentCaptor.forClass(ZkPondDO.class);
        verify(ponds, times(3)).updateById(updates.capture());
        assertEquals(List.of(220L, 218L, 221L), updates.getAllValues().stream().map(ZkPondDO::getFishNum).toList());
    }

    @Test void unallocatedOrMixedDeathsNeverCreateOrArbitrarilyDebitAnotherBatch() {
        var pond = stock(368L);
        when(stocks.selectOne(any())).thenReturn(pond);
        var detail = new ZkPondFishDetailDO();
        detail.setPondId(368L);
        service.updateDead(detail, -1L);
        detail.setBatchNumber("B1,B2");
        service.updateDead(detail, -2L);
        assertEquals(218L, pond.getFishNum());
        verify(stocks, never()).selectList(ArgumentMatchers.<Wrapper<ZkPondFishDO>>any());
        verify(stocks, times(2)).updateById(pond);
    }

    @Test void outOfRangeDeathOrReversalDoesNotPartiallyChangeStock() {
        var pond = stock(368L);
        when(stocks.selectOne(any())).thenReturn(pond);
        var detail = new ZkPondFishDetailDO();
        detail.setPondId(368L);
        assertThrows(CommonException.class, () -> service.updateDead(detail, -222L));
        assertThrows(CommonException.class, () -> service.updateDead(detail, 11L));
        assertEquals(221L, pond.getFishNum());
        assertEquals(10L, pond.getDeadFishNum());
        verifyNoInteractions(ponds);
    }

    @Test void restoresTextSpecAndProductFromTheActualStocking() {
        var request = new ZkPondFishDetailCreateReqVO();
        request.setFishSpec("52");
        request.setProductNo("wrong");
        request.setFishTypes("4");
        var source = new ZkPondFishDetailDO();
        source.setBatchNumber("B1");
        source.setFishSpec("种鱼");
        source.setFishTypes("3");
        source.setProductNo("P1");
        ZkPondFishDetailController.applyDeathSource(request, source);
        assertEquals("种鱼", request.getFishSpec());
        assertEquals("B1", request.getBatchNumber());
        assertEquals("3", request.getFishTypes());
        assertEquals("P1", request.getProductNo());
        source.setFishSpec("80g");
        request.setFishSpec("82");
        ZkPondFishDetailController.applyDeathSource(request, source);
        assertEquals("82", request.getFishSpec());
    }

    @Test void lastDeathRemovesOnlyItsOldAggregateAndKeepsTheZeroDeathPondRow() {
        var controller = new ZkPondFishDetailController();
        var logs = mock(ZkFishOperationLogService.class);
        var details = mock(ZkPondFishDetailService.class);
        ReflectionTestUtils.setField(controller, "zkFishOperationLogService", logs);
        ReflectionTestUtils.setField(controller, "zkPondFishDetailService", details);
        var removed = new ZkPondFishDetailDO();
        removed.setTenantId(1L);
        removed.setDeptId(121L);
        removed.setCreateTime(java.time.LocalDateTime.of(2026, 12, 29, 11, 0));
        removed.setBatchNumber("B1");
        removed.setWorkshopId(22L);
        removed.setPondNum("S6");
        var batch = aggregate("-2.1");
        var workshop = aggregate("-2.2");
        var system = aggregate("-2.3");
        var pond = aggregate("-2.4");
        var other = aggregate("-2.1");
        other.setDeptId(108L);
        when(logs.getByLogDay("2026-12-29")).thenReturn(List.of(batch, workshop, system, pond, other));
        var survivor = new ZkPondFishDetailDO();
        survivor.setTenantId(1L);
        survivor.setDeptId(121L);
        survivor.setWorkshopId(22L);
        survivor.setPondNum("S4");
        survivor.setBatchNumber("B2");
        when(details.list(any())).thenReturn(List.of(survivor));
        controller.invalidateRemovedDeath(removed);
        verify(logs).customUpdateBatch(List.of(batch, system));
        verify(details).customUpdate(survivor);
        assertTrue(batch.getDeleted());
        assertTrue(system.getDeleted());
        assertNotEquals(true, pond.getDeleted());
        assertNotEquals(true, other.getDeleted());
        assertNotEquals(true, workshop.getDeleted());
        assertEquals("0", survivor.getStatisticsType());
    }

    private static ZkFishOperationLogDO aggregate(String type) {
        var row = new ZkFishOperationLogDO();
        row.setLogType(type);
        row.setTenantId(1L);
        row.setDeptId(121L);
        row.setBatchNumber("B1");
        row.setWorkshopId(22L);
        row.setPondNum("S6");
        return row;
    }

    @Test void failedSecondaryStatisticsCannotTurnCommittedDeathIntoARetry() {
        var controller = new ZkPondFishDetailController();
        var stats = mock(ZkFishOperationLogController.class);
        var fallback = mock(ListToAnalysisTool.class);
        ReflectionTestUtils.setField(controller, "zkFishOperationLogController", stats);
        ReflectionTestUtils.setField(controller, "deathAnalysis", fallback);
        when(stats.genLog()).thenThrow(new IllegalStateException("secondary"));
        doThrow(new IllegalStateException("retry")).when(fallback).reconcilePondDeathLogs();
        var committed = CommonResult.success(9L);
        controller.refreshDeathStatistics(368L, committed);
        assertTrue(committed.isSuccess());
        assertEquals(9L, committed.getData());
        assertNotNull(committed.getOther().get("statisticsWarning"));
    }
}
