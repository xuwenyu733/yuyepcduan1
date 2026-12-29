package cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail;

import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.vo.ZkPondFishDetailCreateReqVO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfishdetail.ZkPondFishDetailDO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.ZkPondFishDetailController.*;

class DeathSourceTest {
    @Test void pendingStockDoesNotInheritThePreviousPondsProductOrBatch() {
        var stocking = new ZkPondFishDetailDO();
        stocking.setFishSpec("种鱼");
        stocking.setFishName("种鱼");
        stocking.setRemark("Excel对齐投放；来源待核实");
        assertTrue(pendingStock(stocking));
        var request = new ZkPondFishDetailCreateReqVO();
        request.setProductNo("other");
        request.setFishTypes("4");
        request.setSupplierId(22L);
        request.setRemark("现场记录");
        retainPendingSource(request, stocking);
        assertNull(request.getProductNo());
        assertNull(request.getSupplierId());
        assertNull(request.getBatchNumber());
        assertNull(request.getFishTypes());
        assertEquals("种鱼", request.getFishSpec());
        assertEquals("现场记录 来源待核实", request.getRemark());
        stocking.setBatchNumber("A");
        assertFalse(pendingStock(stocking));
    }

    @Test void rejectsBatchesFromOtherPondsAndPartialMatches() {
        assertTrue(containsBatches("A,B", "B"));
        assertTrue(containsBatches("A，B", "B, A"));
        assertFalse(containsBatches("A,B", "B,C"));
        assertFalse(containsBatches("A12", "A1"));
        assertFalse(containsBatches("A,B", ","));
    }
}
