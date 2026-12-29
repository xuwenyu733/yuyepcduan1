package cn.iocoder.yudao.module.fish.dal.mysql.zkfishoperationlog;

import java.time.LocalDateTime;
import java.util.*;

import cn.iocoder.yudao.module.fish.controller.admin.zkfishoperationlog.to.FishOperationLogTypeEnum;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkfishoperationlog.ZkFishOperationLogDO;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.apache.commons.lang3.StringUtils;
import org.apache.ibatis.annotations.Mapper;
import cn.iocoder.yudao.module.fish.controller.admin.zkfishoperationlog.vo.*;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 鱼苗统计 Mapper
 *
 * @author 系统管理员
 */
@Mapper
public interface ZkFishOperationLogMapper extends BaseMapperX<ZkFishOperationLogDO> {

    // 补算的记录可能在数天后才入库。按池查询和导出都以页面显示的记录日为准。
    static LambdaQueryWrapperX<ZkFishOperationLogDO> activeLogQuery(String logType, LocalDateTime[] range) {
        LambdaQueryWrapperX<ZkFishOperationLogDO> query = new LambdaQueryWrapperX<ZkFishOperationLogDO>()
                .eq(ZkFishOperationLogDO::getDeleted, false);
        if (!FishOperationLogTypeEnum.POND.getLogType().equals(logType)) {
            return query.betweenIfPresent(ZkFishOperationLogDO::getCreateTime, range);
        }
        String start = range != null && range.length > 0 && range[0] != null ? range[0].toLocalDate().toString() : null;
        String end = range != null && range.length > 1 && range[1] != null ? range[1].toLocalDate().toString() : null;
        return query.betweenIfPresent(ZkFishOperationLogDO::getLogDay, start, end);
    }

    static LambdaQueryWrapperX<ZkFishOperationLogDO> activeLogQuery(String logType, LocalDateTime[] range, String batch) {
        LambdaQueryWrapperX<ZkFishOperationLogDO> query = activeLogQuery(logType, range);
        if (StringUtils.isBlank(batch)) return query;
        String token = batch.trim();
        if (FishOperationLogTypeEnum.POND.getLogType().equals(logType) && !StringUtils.containsAny(token, ',', '，')) {
            // 混养池的批号按完整项匹配，不能用 LIKE 将相同前缀的其他批次带入。
            query.apply("FIND_IN_SET({0}, REPLACE(REPLACE(batch_number, '，', ','), ' ', '')) > 0", token);
        } else {
            query.eq(ZkFishOperationLogDO::getBatchNumber, token);
        }
        return query;
    }

    default PageResult<ZkFishOperationLogDO> selectPage(ZkFishOperationLogPageReqVO reqVO) {
        LambdaQueryWrapperX<ZkFishOperationLogDO> queryWrapper = activeLogQuery(reqVO.getLogType(), reqVO.getCreateTime(), reqVO.getBatchNumber())
                .eqIfPresent(ZkFishOperationLogDO::getWorkshopId, reqVO.getWorkshopId())
                .eqIfPresent(ZkFishOperationLogDO::getPondSystemId, reqVO.getPondSystemId())
                .eqIfPresent(ZkFishOperationLogDO::getPondNum, reqVO.getPondNum())
                .eqIfPresent(ZkFishOperationLogDO::getPondId, reqVO.getPondId())
                .likeIfPresent(ZkFishOperationLogDO::getWorkshopName, reqVO.getWorkshopName())
                .likeIfPresent(ZkFishOperationLogDO::getPondSystemName, reqVO.getPondSystemName())
                .likeIfPresent(ZkFishOperationLogDO::getPondName, reqVO.getPondName())
                .eqIfPresent(ZkFishOperationLogDO::getLogDay, reqVO.getLogDay())
                .eqIfPresent(ZkFishOperationLogDO::getProductNo, reqVO.getProductNo())
                .eqIfPresent(ZkFishOperationLogDO::getFishTypes, reqVO.getFishTypes())
                .eqIfPresent(ZkFishOperationLogDO::getFishSpec, reqVO.getFishSpec())
                .eqIfPresent(ZkFishOperationLogDO::getDayFishNum, reqVO.getDayFishNum())
                .eqIfPresent(ZkFishOperationLogDO::getAccumulateFishNum, reqVO.getAccumulateFishNum())
                .eqIfPresent(ZkFishOperationLogDO::getPushFishNum, reqVO.getPushFishNum())
                .eqIfPresent(ZkFishOperationLogDO::getDayRate, reqVO.getDayRate())
                .eqIfPresent(ZkFishOperationLogDO::getAccumulateRate, reqVO.getAccumulateRate())
                .eqIfPresent(ZkFishOperationLogDO::getSurvivalRate, reqVO.getSurvivalRate())
                .eqIfPresent(ZkFishOperationLogDO::getNewDayFishNum, reqVO.getNewDayFishNum())
                .eqIfPresent(ZkFishOperationLogDO::getNewAccumulateFishNum, reqVO.getNewAccumulateFishNum())
                .eqIfPresent(ZkFishOperationLogDO::getNewPushFishNum, reqVO.getNewPushFishNum())
                .eqIfPresent(ZkFishOperationLogDO::getNewDayRate, reqVO.getNewDayRate())
                .eqIfPresent(ZkFishOperationLogDO::getNewAccumulateRate, reqVO.getNewAccumulateRate())
                .eqIfPresent(ZkFishOperationLogDO::getNewSurvivalRate, reqVO.getNewSurvivalRate())
                .eqIfPresent(ZkFishOperationLogDO::getCorrectionBasis, reqVO.getCorrectionBasis())
                .eqIfPresent(ZkFishOperationLogDO::getDifferencesRate, reqVO.getDifferencesRate())
                .eqIfPresent(ZkFishOperationLogDO::getReasonsForDifferences, reqVO.getReasonsForDifferences())
                .eqIfPresent(ZkFishOperationLogDO::getDetailedDescription, reqVO.getDetailedDescription())
                .eqIfPresent(ZkFishOperationLogDO::getDangerRating, reqVO.getDangerRating())
                .eqIfPresent(ZkFishOperationLogDO::getLogType, reqVO.getLogType())
                .eqIfPresent(ZkFishOperationLogDO::getUserId, reqVO.getUserId())
                .likeIfPresent(ZkFishOperationLogDO::getUserName, reqVO.getUserName())
                .eqIfPresent(ZkFishOperationLogDO::getDeptId, reqVO.getDeptId())
                .eqIfPresent(ZkFishOperationLogDO::getFid, reqVO.getFid())
                .orderByDesc(ZkFishOperationLogDO::getLogDay)
                .orderByDesc(ZkFishOperationLogDO::getId);
        if(StringUtils.isNotBlank(reqVO.getFishSpecStr())) {
            if(reqVO.getFishSpecStr().contains("-")) {
                String[] gs = reqVO.getFishSpecStr().replace("g", "").split("-");
                queryWrapper.betweenIfPresent(ZkFishOperationLogDO::getFishSpec, gs[0], gs[1]);
            } else if(reqVO.getFishSpecStr().contains("g以上")) {
                String[] gs = reqVO.getFishSpecStr().split("g");
                queryWrapper.geIfPresent(ZkFishOperationLogDO::getFishSpec, gs[0]);
            }
        } else {
            queryWrapper.eqIfPresent(ZkFishOperationLogDO::getFishSpec, reqVO.getFishSpec());
        }
        // 新需求只需要展示 curr_fish_num > 0 的 情況
        queryWrapper.gt(ZkFishOperationLogDO::getCurrFishNum, 0);
        return selectPage(reqVO, queryWrapper);
    }

    default List<ZkFishOperationLogDO> selectList(ZkFishOperationLogExportReqVO reqVO) {
        return selectList(activeLogQuery(reqVO.getLogType(), reqVO.getCreateTime(), reqVO.getBatchNumber())
                .eqIfPresent(ZkFishOperationLogDO::getWorkshopId, reqVO.getWorkshopId())
                .eqIfPresent(ZkFishOperationLogDO::getPondSystemId, reqVO.getPondSystemId())
                .eqIfPresent(ZkFishOperationLogDO::getPondNum, reqVO.getPondNum())
                .eqIfPresent(ZkFishOperationLogDO::getPondId, reqVO.getPondId())
                .likeIfPresent(ZkFishOperationLogDO::getWorkshopName, reqVO.getWorkshopName())
                .likeIfPresent(ZkFishOperationLogDO::getPondSystemName, reqVO.getPondSystemName())
                .likeIfPresent(ZkFishOperationLogDO::getPondName, reqVO.getPondName())
                .eqIfPresent(ZkFishOperationLogDO::getLogDay, reqVO.getLogDay())
                .eqIfPresent(ZkFishOperationLogDO::getProductNo, reqVO.getProductNo())
                .eqIfPresent(ZkFishOperationLogDO::getFishTypes, reqVO.getFishTypes())
                .eqIfPresent(ZkFishOperationLogDO::getFishSpec, reqVO.getFishSpec())
                .eqIfPresent(ZkFishOperationLogDO::getDayFishNum, reqVO.getDayFishNum())
                .eqIfPresent(ZkFishOperationLogDO::getAccumulateFishNum, reqVO.getAccumulateFishNum())
                .eqIfPresent(ZkFishOperationLogDO::getPushFishNum, reqVO.getPushFishNum())
                .eqIfPresent(ZkFishOperationLogDO::getDayRate, reqVO.getDayRate())
                .eqIfPresent(ZkFishOperationLogDO::getAccumulateRate, reqVO.getAccumulateRate())
                .eqIfPresent(ZkFishOperationLogDO::getSurvivalRate, reqVO.getSurvivalRate())
                .eqIfPresent(ZkFishOperationLogDO::getNewDayFishNum, reqVO.getNewDayFishNum())
                .eqIfPresent(ZkFishOperationLogDO::getNewAccumulateFishNum, reqVO.getNewAccumulateFishNum())
                .eqIfPresent(ZkFishOperationLogDO::getNewPushFishNum, reqVO.getNewPushFishNum())
                .eqIfPresent(ZkFishOperationLogDO::getNewDayRate, reqVO.getNewDayRate())
                .eqIfPresent(ZkFishOperationLogDO::getNewAccumulateRate, reqVO.getNewAccumulateRate())
                .eqIfPresent(ZkFishOperationLogDO::getNewSurvivalRate, reqVO.getNewSurvivalRate())
                .eqIfPresent(ZkFishOperationLogDO::getCorrectionBasis, reqVO.getCorrectionBasis())
                .eqIfPresent(ZkFishOperationLogDO::getDifferencesRate, reqVO.getDifferencesRate())
                .eqIfPresent(ZkFishOperationLogDO::getReasonsForDifferences, reqVO.getReasonsForDifferences())
                .eqIfPresent(ZkFishOperationLogDO::getDetailedDescription, reqVO.getDetailedDescription())
                .eqIfPresent(ZkFishOperationLogDO::getDangerRating, reqVO.getDangerRating())
                .eqIfPresent(ZkFishOperationLogDO::getLogType, reqVO.getLogType())
                .eqIfPresent(ZkFishOperationLogDO::getUserId, reqVO.getUserId())
                .likeIfPresent(ZkFishOperationLogDO::getUserName, reqVO.getUserName())
                .eqIfPresent(ZkFishOperationLogDO::getDeptId, reqVO.getDeptId())
                .eqIfPresent(ZkFishOperationLogDO::getFid, reqVO.getFid())
                .orderByDesc(ZkFishOperationLogDO::getLogDay)
                .orderByDesc(ZkFishOperationLogDO::getId));
    }

    @Select({
            "SELECT batch_number FROM zk_fish_operation_log " +
                    "WHERE deleted = 0 AND batch_number IS NOT NULL " +
                    "GROUP BY batch_number"
    })
    List<ZkFishOperationLogDO> getBatchNumberList();

    // 按业务日取最新一行。同日多行时才用 ID 决定顺序，避免历史补算顶掉当天快照。
    @Select("""
            SELECT ranked.* FROM (
                SELECT l.*, ROW_NUMBER() OVER (
                    PARTITION BY l.tenant_id, l.log_type, l.pond_id ORDER BY l.log_day DESC, l.id DESC
                ) AS rn
                FROM (SELECT * FROM zk_fish_operation_log ${ew.customSqlSegment}) l
                WHERE l.deleted = 0 AND l.log_day <= CURRENT_DATE
            ) ranked WHERE ranked.rn = 1
            """)
    List<ZkFishOperationLogDO> getByLogType(@Param("ew") QueryWrapper<ZkFishOperationLogDO> queryWrapper);

    // @Select({
    //         "SELECT pond_id, MAX(log_day) AS logDay FROM (  " +
    //                 "    SELECT pond_id, log_day, COUNT(*) AS itemSum FROM zk_fish_operation_log  " +
    //                 "    GROUP BY log_day, pond_id  " +
    //                 "    HAVING itemSum >= 3  " +
    //                 ") t1  " +
    //                 "GROUP BY pond_id  " +
    //                 "ORDER BY logDay DESC LIMIT 1"
    // })
    @Select({
            "SELECT MAX(log_day) AS log_day FROM zk_fish_operation_log WHERE deleted = 0"
    })
    ZkFishOperationLogDO selectMaxStatisticsDay();

    @Select({
            "SELECT MAX(log_day) AS log_day FROM zk_fish_operation_log where deleted = 0 AND pond_id = #{pondId}"
    })
    ZkFishOperationLogDO selectMaxStatisticsDay3(@Param("pondId") Long pondId);

    // 采购成本只使用有效且有报价的同租户商品。无采购来源的种鱼保留存量，不计入其他商品。
    String COST_SOURCE = """
            FROM zk_pond_fish_detail d
            JOIN erp_product ep ON ep.tenant_id = d.tenant_id AND ep.product_no = d.product_no
            WHERE d.deleted = 0 AND ep.deleted = 0 AND ep.purchase_price IS NOT NULL
              AND d.product_no IS NOT NULL AND TRIM(d.product_no) NOT IN ('', '0')
            """;

    @Select("SELECT SUM(fish_num) AS fish_num, pond_id AS pondId, SUM(fish_cost) AS fish_cost, AVG(fish_price) AS fish_price "
            + "FROM ("
            + "SELECT SUM(d.fish_num) AS fish_num, d.pond_id, SUM(d.fish_num)*AVG(ep.purchase_price) AS fish_cost, AVG(ep.purchase_price) AS fish_price "
            + COST_SOURCE + " AND d.add_type = '1' GROUP BY d.pond_id, d.batch_number "
            + "UNION ALL "
            + "SELECT -SUM(d.fish_num), d.pond_id, -SUM(d.fish_num)*AVG(ep.purchase_price), AVG(ep.purchase_price) "
            + COST_SOURCE + " AND d.add_type IN ('-1', '-3') GROUP BY d.pond_id, d.batch_number "
            + "UNION ALL "
            + "SELECT SUM(d.fish_num), d.target_pond_id, SUM(d.fish_num)*AVG(ep.purchase_price), AVG(ep.purchase_price) "
            + COST_SOURCE + " AND d.add_type = '-3' GROUP BY d.target_pond_id, d.batch_number "
            + ") costs GROUP BY pond_id")
    List<Map<String, Object>> staticCost();

}
