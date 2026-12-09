package cn.iocoder.yudao.module.fish.controller.admin.zkdatarevise;

import org.springframework.security.access.prepost.PreAuthorize;
import cn.iocoder.yudao.framework.common.exception.CommonException;
import cn.iocoder.yudao.framework.common.util.easy.EasyBigDecimalUtil;
import cn.iocoder.yudao.module.fish.controller.admin.zkbiologycapital.ZkBiologyCapitalController;
import cn.iocoder.yudao.module.fish.controller.admin.zkdatarevise.to.DataReviseTypeEnum;
import cn.iocoder.yudao.module.fish.controller.admin.zkfishoperationlog.ZkFishOperationLogController;
import cn.iocoder.yudao.module.fish.controller.admin.zkpond.ZkPondController;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.ZkPondFishDetailController;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to.DetailJson;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to.DetailJsonItem;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to.FishStatisticsTypeEnum;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to.PondFishDetailAddTypeEnum;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkfeedinglog.ZkFeedingLogDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpond.ZkPondDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfish.ZkPondFishDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfishdetail.ZkPondFishDetailDO;
import cn.iocoder.yudao.module.fish.service.zkfeedinglog.ZkFeedingLogService;
import cn.iocoder.yudao.module.fish.service.zkpond.ZkPondService;
import cn.iocoder.yudao.module.fish.service.zkpondfish.ZkPondFishService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockDO;
import cn.iocoder.yudao.module.erp.dal.mysql.stock.ErpStockMapper;
import cn.iocoder.yudao.module.erp.service.stock.ErpStockRecordService;
import cn.iocoder.yudao.module.erp.service.stock.ErpStockService;
import cn.iocoder.yudao.module.erp.service.stock.bo.ErpStockRecordCreateReqBO;
import cn.iocoder.yudao.module.fish.dal.mysql.zkfeedinglog.ZkFeedingLogMapper;
import cn.iocoder.yudao.module.fish.dal.mysql.zkpond.ZkPondMapper;
import cn.iocoder.yudao.module.fish.dal.mysql.zkpondfishdetail.ZkPondFishDetailMapper;
import org.springframework.transaction.support.TransactionTemplate;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.web.bind.annotation.*;
import jakarta.annotation.Resource;
import org.springframework.validation.annotation.Validated;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Operation;

import jakarta.validation.*;
import jakarta.servlet.http.HttpServletResponse;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.io.IOException;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

import cn.iocoder.yudao.framework.excel.core.util.ExcelUtils;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;

import cn.iocoder.yudao.module.fish.controller.admin.zkdatarevise.vo.*;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkdatarevise.ZkDataReviseDO;
import cn.iocoder.yudao.module.fish.service.zkdatarevise.ZkDataReviseService;

@Tag(name = "管理后台 - 数据修正记录")
@RestController
@RequestMapping("/fish/zk-data-revise")
@Validated
@Slf4j
public class ZkDataReviseController {

    @Resource
    private ZkDataReviseService zkDataReviseService;
    @Resource
    private ZkPondFishDetailController zkPondFishDetailController;
    @Resource
    private ZkPondFishDetailMapper detailMapper;
    @Resource
    private ZkPondMapper pondMapper;
    @Resource
    private ZkFeedingLogMapper feedingMapper;
    @Resource
    private ErpStockMapper stockMapper;
    @Resource
    private ErpStockService stockService;
    @Resource
    private ErpStockRecordService stockRecordService;
    @Resource
    private TransactionTemplate transactions;
    @Resource
    private ZkPondFishService zkPondFishService;
    @Resource
    private ZkFeedingLogService zkFeedingLogService;
    @Resource
    private ZkPondService zkPondService;
    @Autowired
    @Lazy
    private ZkPondController zkPondController;
    @Autowired
    @Lazy
    private ZkBiologyCapitalController zkBiologyCapitalController;
    @Autowired
    @Lazy
    private ZkFishOperationLogController zkFishOperationLogController;

    @PostMapping("/create")
    @PreAuthorize("@fishManagementScope.hasMenuPermission('pl:zk-data-revise:create')")
    @Operation(summary = "创建数据修正记录")
    public CommonResult<Long> createZkDataRevise(@Valid @RequestBody ZkDataReviseCreateReqVO createReqVO) {
        createReqVO.build_reviseTypeName();
        Long id = transactions.execute(status -> {
            applyReviseDelta(createReqVO.getReviseType(), createReqVO.getBusId(), createReqVO.getPondId(),
                    createReqVO.getDifferenceData(), createReqVO, true);
            return zkDataReviseService.createZkDataRevise(createReqVO);
        });
        syncAllStatistics();
        return success(id);
    }

    @PutMapping("/update")
    @PreAuthorize("@fishManagementScope.hasMenuPermission('pl:zk-data-revise:update')")
    @Operation(summary = "更新数据修正记录")
    public CommonResult<Boolean> updateZkDataRevise(@Valid @RequestBody ZkDataReviseUpdateReqVO updateReqVO) {
        transactions.executeWithoutResult(status -> updateRevision(updateReqVO));
        syncAllStatistics();
        return success(true);
    }

    private void updateRevision(ZkDataReviseUpdateReqVO updateReqVO) {
        updateReqVO.build_reviseTypeName();
        ZkDataReviseDO existing = zkDataReviseService.getForUpdate(updateReqVO.getId());
        if (existing != null) {
            if (StringUtils.isBlank(updateReqVO.getReviseType())) {
                updateReqVO.setReviseType(existing.getReviseType());
                updateReqVO.build_reviseTypeName();
            }
            if (updateReqVO.getBusId() == null) {
                updateReqVO.setBusId(existing.getBusId());
            }
            if (updateReqVO.getPondId() == null) {
                updateReqVO.setPondId(existing.getPondId());
            }
            if (updateReqVO.getDeptId() == null) {
                updateReqVO.setDeptId(existing.getDeptId());
            }
            BigDecimal oldDiff = parseDecimalSafe(existing.getDifferenceData());
            BigDecimal newDiff = parseDecimalSafe(updateReqVO.getDifferenceData());
            boolean sameTarget = StringUtils.equals(existing.getReviseType(), updateReqVO.getReviseType())
                    && Objects.equals(existing.getBusId(), updateReqVO.getBusId());
            if (sameTarget) {
                BigDecimal incDiff = newDiff.subtract(oldDiff);
                if (incDiff.signum() != 0 || updateReqVO.getStockBreakdown() != null) {
                    applyReviseDelta(updateReqVO.getReviseType(), updateReqVO.getBusId(), updateReqVO.getPondId(),
                            incDiff.stripTrailingZeros().toPlainString(), updateReqVO, false);
                }
                BigDecimal originVal = parseDecimalSafe(
                        StringUtils.defaultIfBlank(updateReqVO.getOriginData(), existing.getOriginData()));
                updateReqVO.setChangeRatio(calcRatioStr(newDiff, originVal));
            } else {
                if (oldDiff.compareTo(BigDecimal.ZERO) != 0 && existing.getBusId() != null) {
                    applyReviseDelta(existing.getReviseType(), existing.getBusId(), existing.getPondId(),
                            oldDiff.negate().stripTrailingZeros().toPlainString(), null, false, updateReqVO.getPreviousStockBreakdown());
                }
                if (newDiff.signum() != 0 || updateReqVO.getStockBreakdown() != null) {
                    applyReviseDelta(updateReqVO.getReviseType(), updateReqVO.getBusId(), updateReqVO.getPondId(),
                            newDiff.stripTrailingZeros().toPlainString(), updateReqVO, true);
                }
            }
        }
        zkDataReviseService.updateZkDataRevise(updateReqVO);
    }

    /**
     * 将修正差值实时应用到对应业务数据（投放/死亡/分池/投喂/存塘）及存塘统计表。
     * 注意：前端/修正表的 differenceData 约定为「新值 - 原值」（正数=增加，负数=减少）；
     * 而 ZkPondFishDetailController.updateFishDetail 内部约定 differenceData =「原值 - 新值」（相反符号）。
     */
    private void applyReviseDelta(String reviseType, Long busId, Long pondId, String differenceStr,
                                  ZkDataReviseBaseVO reqVO, boolean refreshOriginOnReq) {
        applyReviseDelta(reviseType, busId, pondId, differenceStr, reqVO, refreshOriginOnReq,
                reqVO == null ? null : reqVO.getStockBreakdown());
    }

    private void applyReviseDelta(String reviseType, Long busId, Long pondId, String differenceStr,
                                  ZkDataReviseBaseVO reqVO, boolean refreshOriginOnReq, List<DetailJsonItem> counts) {
        if (StringUtils.isBlank(reviseType)) {
            throw new CommonException(403, "错误修正类型");
        }
        BigDecimal diffDecimal = parseDecimalSafe(differenceStr);
        if (StringUtils.equals(DataReviseTypeEnum.PUSH.getReviseType(), reviseType)) {
            Long detailId = resolveDetailId(busId, reqVO != null ? reqVO.getFishPush() : null);
            ZkPondFishDetailDO detail = detailId != null ? detailMapper.selectOne(
                    new QueryWrapper<ZkPondFishDetailDO>().eq("id", detailId).last("FOR UPDATE")) : null;
            if (detail == null) {
                throw new CommonException(403, "未找到需要修正的投放记录");
            }
            long oldFish = detail.getFishNum() == null ? 0L : detail.getFishNum();
            long delta = diffDecimal.longValue();
            long newFish = Math.max(0L, oldFish + delta);
            long actualDelta = newFish - oldFish;
            if (actualDelta != 0L) {
                detail.build_reviseLog(String.valueOf(oldFish), -actualDelta);
                detail.setFishNum(newFish);
                if (detail.getHistoryFishNum() != null) {
                    detail.setCurrFishNum((int) Math.max(0L, detail.getHistoryFishNum() + newFish));
                }
                detail.setDifferenceData(-actualDelta);
                detail.setStatisticsType(FishStatisticsTypeEnum.NOT_STATISTICS.getStatisticsType());
                zkPondFishDetailController.updateFishDetail(detail.build_addType(PondFishDetailAddTypeEnum.ADD.getAddType()));
            }
            backfillFromDetail(reqVO, detail, oldFish, actualDelta, refreshOriginOnReq);
        } else if (StringUtils.equals(DataReviseTypeEnum.DEAD.getReviseType(), reviseType)) {
            Long detailId = resolveDetailId(busId, reqVO != null ? reqVO.getFishDead() : null);
            ZkPondFishDetailDO detail = detailId != null ? detailMapper.selectOne(
                    new QueryWrapper<ZkPondFishDetailDO>().eq("id", detailId).last("FOR UPDATE")) : null;
            if (detail == null) {
                throw new CommonException(403, "未找到需要修正的死亡记录");
            }
            long oldDead = detail.getFishNum() == null ? 0L : detail.getFishNum();
            long delta = diffDecimal.longValue();
            long newDead = Math.max(0L, oldDead + delta);
            long actualDelta = newDead - oldDead;
            if (actualDelta != 0L) {
                detail.build_reviseLog(String.valueOf(oldDead), -actualDelta);
                detail.setFishNum(newDead);
                if (detail.getHistoryFishNum() != null) {
                    detail.setCurrFishNum((int) Math.max(0L, detail.getHistoryFishNum() - newDead));
                }
                detail.setDifferenceData(-actualDelta);
                detail.setStatisticsType(FishStatisticsTypeEnum.NOT_STATISTICS.getStatisticsType());
                zkPondFishDetailController.updateFishDetail(detail.build_addType(PondFishDetailAddTypeEnum.DEAD.getAddType()));
            }
            backfillFromDetail(reqVO, detail, oldDead, actualDelta, refreshOriginOnReq);
        } else if (StringUtils.equals(DataReviseTypeEnum.SPLIT.getReviseType(), reviseType)) {
            Long detailId = resolveDetailId(busId, reqVO != null ? reqVO.getFishSplit() : null);
            ZkPondFishDetailDO detail = detailId != null ? detailMapper.selectOne(
                    new QueryWrapper<ZkPondFishDetailDO>().eq("id", detailId).last("FOR UPDATE")) : null;
            if (detail == null) {
                throw new CommonException(403, "未找到需要修正的分池记录");
            }
            long oldSplit = detail.getFishNum() == null ? 0L : detail.getFishNum();
            long delta = diffDecimal.longValue();
            long newSplit = Math.max(0L, oldSplit + delta);
            long actualDelta = newSplit - oldSplit;
            if (actualDelta != 0L) {
                detail.build_reviseLog(String.valueOf(oldSplit), -actualDelta);
                detail.setFishNum(newSplit);
                if (detail.getHistoryFishNum() != null) {
                    detail.setCurrFishNum((int) Math.max(0L, detail.getHistoryFishNum() - newSplit));
                }
                if (detail.getTargetCurrFishNum() != null) {
                    detail.setTargetCurrFishNum((int) Math.max(0L, detail.getTargetCurrFishNum() + actualDelta));
                }
                detail.setDifferenceData(-actualDelta);
                detail.setStatisticsType(FishStatisticsTypeEnum.NOT_STATISTICS.getStatisticsType());
                zkPondFishDetailController.updateFishDetail(detail.build_addType(PondFishDetailAddTypeEnum.SPLIT.getAddType()));
            }
            backfillFromDetail(reqVO, detail, oldSplit, actualDelta, refreshOriginOnReq);
        } else if (StringUtils.equals(DataReviseTypeEnum.FEED.getReviseType(), reviseType)) {
            Long feedId = busId != null ? busId : (reqVO != null && reqVO.getFeedingLog() != null ? reqVO.getFeedingLog().getId() : null);
            ZkFeedingLogDO feedingLog = feedId != null ? feedingMapper.selectOne(
                    new QueryWrapper<ZkFeedingLogDO>().eq("id", feedId).last("FOR UPDATE")) : null;
            if (feedingLog == null) {
                throw new CommonException(403, "未找到需要修正的投喂记录");
            }
            BigDecimal oldFeed = feedingLog.getFeedCount() == null ? BigDecimal.ZERO : feedingLog.getFeedCount();
            BigDecimal newFeed = oldFeed.add(diffDecimal);
            if (newFeed.compareTo(BigDecimal.ZERO) < 0) {
                newFeed = BigDecimal.ZERO;
            }
            BigDecimal actualDelta = newFeed.subtract(oldFeed);
            if (actualDelta.compareTo(BigDecimal.ZERO) != 0) {
                feedingLog.build_reviseLog(oldFeed.stripTrailingZeros().toPlainString());
                feedingLog.setFeedCount(newFeed);
                if (feedingLog.getFeedingPrice() != null) {
                    feedingLog.setFeedingCost(EasyBigDecimalUtil.multiply(newFeed, feedingLog.getFeedingPrice()));
                }
                adjustFeedStock(feedingLog, actualDelta);
                zkFeedingLogService.customUpdate(feedingLog);
            }
            if (reqVO != null) {
                reqVO.setBusId(feedingLog.getId());
                reqVO.setPondId(feedingLog.getPondId());
                if (reqVO.getWorkshopId() == null) reqVO.setWorkshopId(feedingLog.getWorkshopId());
                if (StringUtils.isBlank(reqVO.getWorkshopName())) reqVO.setWorkshopName(feedingLog.getWorkshopName());
                if (StringUtils.isBlank(reqVO.getPondSystemName())) reqVO.setPondSystemName(feedingLog.getPondSystemName());
                if (StringUtils.isBlank(reqVO.getPondNum())) reqVO.setPondNum(feedingLog.getPondNum());
                if (StringUtils.isBlank(reqVO.getPondName())) reqVO.setPondName(feedingLog.getPondName());
                if (StringUtils.isBlank(reqVO.getPondDetailNum())) reqVO.setPondDetailNum(feedingLog.getPondDetailNum());
                if (reqVO.getDeptId() == null) reqVO.setDeptId(feedingLog.getDeptId());
                if (refreshOriginOnReq) {
                    reqVO.setOriginData(oldFeed.stripTrailingZeros().toPlainString());
                    reqVO.setDifferenceData(actualDelta.stripTrailingZeros().toPlainString());
                    reqVO.setChangeRatio(calcRatioStr(actualDelta, oldFeed));
                }
            }
        } else if (StringUtils.equals(DataReviseTypeEnum.POND.getReviseType(), reviseType)) {
            Long targetPondId = busId != null ? busId
                    : (pondId != null ? pondId : (reqVO != null && reqVO.getPondData() != null ? reqVO.getPondData().getId() : null));
            ZkPondDO pondData = targetPondId != null ? pondMapper.selectOne(
                    new QueryWrapper<ZkPondDO>().eq("id", targetPondId).last("FOR UPDATE")) : null;
            if (pondData == null) {
                throw new CommonException(403, "未找到需要修正的存塘记录");
            }
            long oldFish = pondData.getFishNum() == null ? 0L : pondData.getFishNum();
            long newFish;
            try {
                newFish = Math.addExact(oldFish, diffDecimal.longValueExact());
            } catch (ArithmeticException e) {
                throw new CommonException(400, "存塘尾数必须为有效整数");
            }
            if (newFish < 0) throw new CommonException(400, "存塘尾数不能为负数");
            long actualDelta = newFish - oldFish;
            if (actualDelta != 0L || counts != null) {
                ZkPondFishDO pondFish = zkPondFishService.getByPondId(pondData.getId());
                if (pondFish != null) {
                    pondFish.setDetailJson(DetailJson.correctStock(pondFish.getDetailJson(), pondFish.getFishTypes(), oldFish, newFish, counts));
                    pondFish.setFishNum(newFish);
                    zkPondFishService.customUpdate(pondFish);
                }
                pondData.build_reviseLog(String.valueOf(oldFish));
                pondData.setFishNum(newFish);
                pondData.build_totalWeight();
                zkPondService.updateById(pondData);
                if (pondFish == null) zkPondController.sync_pondFish();
            }
            if (reqVO != null) {
                reqVO.setBusId(pondData.getId());
                reqVO.setPondId(pondData.getId());
                if (reqVO.getWorkshopId() == null) reqVO.setWorkshopId(pondData.getWorkshopId());
                if (StringUtils.isBlank(reqVO.getWorkshopName())) reqVO.setWorkshopName(pondData.getWorkshopName());
                if (StringUtils.isBlank(reqVO.getPondSystemName())) reqVO.setPondSystemName(pondData.getPondSystemName());
                if (reqVO.getPondSystemId() == null) reqVO.setPondSystemId(pondData.getPondSystemId());
                if (StringUtils.isBlank(reqVO.getPondNum())) reqVO.setPondNum(pondData.getPondNum());
                if (StringUtils.isBlank(reqVO.getPondName())) reqVO.setPondName(pondData.getPondName());
                if (StringUtils.isBlank(reqVO.getPondDetailNum())) reqVO.setPondDetailNum(pondData.getPondDetailNum());
                if (reqVO.getDeptId() == null) reqVO.setDeptId(pondData.getDeptId());
                if (refreshOriginOnReq) {
                    reqVO.setOriginData(String.valueOf(oldFish));
                    reqVO.setDifferenceData(String.valueOf(actualDelta));
                    reqVO.setChangeRatio(calcRatioStr(BigDecimal.valueOf(actualDelta), BigDecimal.valueOf(oldFish)));
                }
            }
        } else {
            throw new CommonException(403, "错误修正类型");
        }
    }

    private void adjustFeedStock(ZkFeedingLogDO log, BigDecimal extraFeed) {
        if (log.getProductId() == null || log.getWarehouseId() == null) {
            throw new CommonException(400, "投喂记录缺少饲料或仓库，无法核对库存");
        }
        long[] ids = stockService.resolveProductAndWarehouse(log.getProductId(), log.getWarehouseId());
        ErpStockDO balance = stockMapper.selectOne(new QueryWrapper<ErpStockDO>()
                .eq("product_id", ids[0]).eq("warehouse_id", ids[1]).last("FOR UPDATE"));
        if (extraFeed.signum() > 0 && (balance == null || balance.getCount().compareTo(extraFeed) < 0)) {
            throw new CommonException(400, "饲料库存不足，无法增加投喂量");
        }
        stockRecordService.createStockRecord(new ErpStockRecordCreateReqBO(ids[0], ids[1], extraFeed.negate(),
                20, 0L, 0L, "投喂量修正").setBusId(log.getId()).setTenantId(log.getTenantId())
                .setDeptId(log.getDeptId()).setUserId(log.getUserId()));
    }

    private Long resolveDetailId(Long busId, ZkPondFishDetailDO fallbackObj) {
        if (busId != null) {
            return busId;
        }
        return fallbackObj != null ? fallbackObj.getId() : null;
    }

    private void backfillFromDetail(ZkDataReviseBaseVO reqVO, ZkPondFishDetailDO detail,
                                    long oldFish, long actualDelta, boolean refreshOriginOnReq) {
        if (reqVO == null || detail == null) {
            return;
        }
        reqVO.setBusId(detail.getId());
        reqVO.setPondId(detail.getPondId());
        if (reqVO.getWorkshopId() == null) reqVO.setWorkshopId(detail.getWorkshopId());
        if (StringUtils.isBlank(reqVO.getWorkshopName())) reqVO.setWorkshopName(detail.getWorkshopName());
        if (StringUtils.isBlank(reqVO.getPondSystemName())) reqVO.setPondSystemName(detail.getPondSystemName());
        if (StringUtils.isBlank(reqVO.getPondNum())) reqVO.setPondNum(detail.getPondNum());
        if (StringUtils.isBlank(reqVO.getPondName())) reqVO.setPondName(detail.getPondName());
        if (StringUtils.isBlank(reqVO.getPondDetailNum())) reqVO.setPondDetailNum(detail.getPondDetailNum());
        if (reqVO.getDeptId() == null) reqVO.setDeptId(detail.getDeptId());
        if (refreshOriginOnReq) {
            reqVO.setOriginData(String.valueOf(oldFish));
            reqVO.setDifferenceData(String.valueOf(actualDelta));
            reqVO.setChangeRatio(calcRatioStr(BigDecimal.valueOf(actualDelta), BigDecimal.valueOf(oldFish)));
        }
    }

    private void syncAllStatistics() {
        try {
            zkBiologyCapitalController.genLog();
        } catch (Exception e) {
            log.warn("[ZkDataReviseController] sync biology capital failed: {}", e.getMessage());
        }
        try {
            zkFishOperationLogController.genLog();
        } catch (Exception e) {
            log.warn("[ZkDataReviseController] sync fish operation log failed: {}", e.getMessage());
        }
        try {
            zkPondFishDetailController.syncStatic();
        } catch (Exception e) {
            log.warn("[ZkDataReviseController] sync static failed: {}", e.getMessage());
        }
    }

    private static BigDecimal parseDecimalSafe(String val) {
        if (StringUtils.isBlank(val)) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(val.trim());
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    private static String calcRatioStr(BigDecimal diff, BigDecimal origin) {
        if (diff == null || origin == null || origin.compareTo(BigDecimal.ZERO) == 0) {
            return "0";
        }
        return diff.divide(origin, 2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    @DeleteMapping("/delete")
    @PreAuthorize("@fishManagementScope.hasMenuPermission('pl:zk-data-revise:delete')")
    @Operation(summary = "删除数据修正记录")
    @Parameter(name = "id", description = "编号", required = true)
    public CommonResult<Boolean> deleteZkDataRevise(@RequestParam("id") Long id) {
        zkDataReviseService.deleteZkDataRevise(id);
        return success(true);
    }

    @GetMapping("/get")
    @PreAuthorize("@fishManagementScope.hasMenuPermission('pl:zk-data-revise:query')")
    @Operation(summary = "获得数据修正记录")
    @Parameter(name = "id", description = "编号", required = true, example = "1024")
    public CommonResult<ZkDataReviseRespVO> getZkDataRevise(@RequestParam("id") Long id) {
        ZkDataReviseDO zkDataRevise = zkDataReviseService.getZkDataRevise(id);
        return success(BeanUtils.toBean(zkDataRevise, ZkDataReviseRespVO.class));
    }

    @GetMapping("/list")
    @PreAuthorize("@fishManagementScope.hasMenuPermission('pl:zk-data-revise:query')")
    @Operation(summary = "获得数据修正记录列表")
    @Parameter(name = "ids", description = "编号列表", required = true, example = "1024,2048")
    public CommonResult<List<ZkDataReviseRespVO>> getZkDataReviseList(@RequestParam("ids") Collection<Long> ids) {
        List<ZkDataReviseDO> list = zkDataReviseService.getZkDataReviseList(ids);
        return success(BeanUtils.toBean(list, ZkDataReviseRespVO.class));
    }

    @GetMapping("/page")
    @PreAuthorize("@fishManagementScope.hasMenuPermission('pl:zk-data-revise:query')")
    @Operation(summary = "获得数据修正记录分页")
    public CommonResult<PageResult<ZkDataReviseRespVO>> getZkDataRevisePage(@Valid ZkDataRevisePageReqVO pageVO) {
        PageResult<ZkDataReviseDO> pageResult = zkDataReviseService.getZkDataRevisePage(pageVO);
        return success(BeanUtils.toBean(pageResult, ZkDataReviseRespVO.class));
    }

    @GetMapping("/export-excel")
    @PreAuthorize("@fishManagementScope.hasMenuPermission('pl:zk-data-revise:export')")
    @Operation(summary = "导出数据修正记录 Excel")
    public void exportZkDataReviseExcel(@Valid ZkDataReviseExportReqVO exportReqVO,
              HttpServletResponse response) throws IOException {
        List<ZkDataReviseDO> list = zkDataReviseService.getZkDataReviseList(exportReqVO);
        List<ZkDataReviseExcelVO> datas = BeanUtils.toBean(list, ZkDataReviseExcelVO.class);
        ExcelUtils.write(response, "数据修正记录.xls", "数据", ZkDataReviseExcelVO.class, datas);
    }

}
