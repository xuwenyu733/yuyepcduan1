package cn.iocoder.yudao.module.fish.service.zkpondfishdetail;

import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.vo.ZkPondFishDetailPageReqVO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkfishoperationlog.ZkFishOperationLogDO;
import cn.iocoder.yudao.module.fish.dal.mysql.zkfishoperationlog.ZkFishOperationLogMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class DeathQueryTest {
    @Test
    void singleBatchMatchesExactComponentsOfMixedDeathRowsOnly() {
        var request = new ZkPondFishDetailPageReqVO();
        request.setAddType("-2");
        request.setBatchNumber(" CGRK2026120802 ");
        var query = ZkPondFishDetailServiceImpl.detailQuery(request);
        assertTrue(query.getSqlSegment().contains("FIND_IN_SET"));
        assertTrue(query.getParamNameValuePairs().containsValue("CGRK2026120802"));
        request.setAddType("1");
        assertFalse(ZkPondFishDetailServiceImpl.detailQuery(request).getSqlSegment().contains("FIND_IN_SET"));
    }

    @Test
    void filtersBySystemEvenWhenFeedingMasterOmitsItsCode() {
        var request = new ZkPondFishDetailPageReqVO();
        request.setAddType("-2");
        request.setPondSystemId(28L);
        request.setCreateTime(new LocalDateTime[]{
                LocalDateTime.parse("2026-12-01T00:00:00"), LocalDateTime.parse("2026-12-25T23:59:59")});
        var query = ZkPondFishDetailServiceImpl.detailQuery(request);
        String sql = query.getSqlSegment();
        assertTrue(sql.contains("zp.pond_system_id ="));
        assertTrue(sql.contains("zpfd.create_time BETWEEN"));
        assertTrue(sql.contains("zp.deleted =") && sql.contains("zpfd.deleted ="));
        assertTrue(query.getParamNameValuePairs().containsValue(28L));
    }

    @Test
    void supportsLegacyPondCodesAndDoesNotRequireStaleCodesWithIds() {
        var request = new ZkPondFishDetailPageReqVO();
        request.setPondNum("system");
        request.setPondDetailNum("previous");
        var legacy = ZkPondFishDetailServiceImpl.detailQuery(request).getSqlSegment();
        assertTrue(legacy.contains("zpfd.pond_num =") && legacy.contains("zpfd.pond_detail_num ="));
        request.setPondId(355L);
        request.setPondSystemId(28L);
        var resolved = ZkPondFishDetailServiceImpl.detailQuery(request).getSqlSegment();
        assertTrue(resolved.contains("zpfd.pond_id ="));
        assertFalse(resolved.contains("zpfd.pond_num =") || resolved.contains("zpfd.pond_detail_num ="));
    }

    @Test
    void matchesBackfilledDailyRecordsByLogDayAndExcludesDeletedRows() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), ZkFishOperationLogDO.class);
        LocalDateTime[] dates = {LocalDateTime.parse("2026-12-01T00:00:00"), LocalDateTime.parse("2026-12-25T23:59:59")};
        var query = ZkFishOperationLogMapper.activeLogQuery("-2.4", dates);
        var sql = query.getSqlSegment();
        assertTrue(sql.contains("log_day BETWEEN") && sql.contains("deleted ="));
        assertFalse(sql.contains("create_time"));
        var params = query.getParamNameValuePairs().values();
        assertTrue(params.contains(false) && params.contains("2026-12-01") && params.contains("2026-12-25"));
        assertFalse(ZkFishOperationLogMapper.activeLogQuery("-2.4", null).getSqlSegment().contains("log_day"));
        assertTrue(ZkFishOperationLogMapper.activeLogQuery("-2.1", dates).getSqlSegment().contains("create_time"));
    }
}
