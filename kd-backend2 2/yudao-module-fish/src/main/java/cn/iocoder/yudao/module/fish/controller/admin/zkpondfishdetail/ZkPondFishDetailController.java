package cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail;

import cn.iocoder.yudao.framework.common.base_api.fish.ZkPondFishDetailControllerApi;
import cn.iocoder.yudao.framework.common.util.collection.MapUtils;
import cn.iocoder.yudao.module.fish.dal.mysql.zkpond.ZkPondMapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.function.Supplier;
import cn.iocoder.yudao.framework.common.util.easy.EasyBigDecimalUtil;
import cn.iocoder.yudao.framework.common.util.easy.EasyListUtil;
import cn.iocoder.yudao.framework.common.util.obj.CommonUtil;
import cn.iocoder.yudao.framework.security.core.util.TokenUtil;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import cn.iocoder.yudao.module.fish.controller.admin.fishsystemlog.tools.FishSystemLogTool;
import cn.iocoder.yudao.module.fish.controller.admin.zkfishoperationlog.ZkFishOperationLogController;
import cn.iocoder.yudao.module.fish.controller.admin.zkfishoperationlog.to.FishOperationLogTypeEnum;
import cn.iocoder.yudao.module.fish.controller.admin.zkfishoperationlog.to.ListToAnalysisTool;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.schedule.SyncPondFishTypeSchedule;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to.FishStatisticsTypeEnum;
import cn.iocoder.yudao.module.fish.dal.dataobject.fishsystemlog.FishSystemLogDO;
import cn.iocoder.yudao.module.fish.enums.LogRecordConstants;
import cn.iocoder.yudao.module.fish.service.custom.OutOrderProductService;
import cn.iocoder.yudao.module.fish.service.custom.ProductService;
import cn.iocoder.yudao.module.infra.dal.mysql.dict.CommonDictDataMapper;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to.FishDetailToBatchTool;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to.OperationForFishTool;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to.PondFishDetailAddTypeEnum;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkfishoperationlog.ZkFishOperationLogDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpond.ZkPondDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfish.ZkPondFishDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkspecslog.ZkSpecsLogDO;
import cn.iocoder.yudao.module.fish.service.dictdata.DictDataService;
import cn.iocoder.yudao.module.fish.service.dictdata.vo.DictDataVo;
import cn.iocoder.yudao.module.fish.service.zkdatarevise.ZkDataReviseService;
import cn.iocoder.yudao.module.fish.service.zkfishoperationlog.ZkFishOperationLogService;
import cn.iocoder.yudao.module.fish.service.zkpond.ZkPondService;
import cn.iocoder.yudao.module.fish.service.zkpondfish.ZkPondFishService;
import cn.iocoder.yudao.module.fish.service.zkspecslog.ZkSpecsLogService;
import com.alibaba.fastjson.JSON;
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

import jakarta.validation.constraints.*;
import jakarta.validation.*;
import jakarta.servlet.http.HttpServletResponse;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.stream.Collectors;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

import cn.iocoder.yudao.framework.excel.core.util.ExcelUtils;

import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
// import static cn.iocoder.yudao.framework.operatelog.core.enums.OperateTypeEnum.*;
// import cn.iocoder.yudao.framework.datapermission.core.annotation.DataPermission;

import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.vo.*;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfishdetail.ZkPondFishDetailDO;
// import cn.iocoder.yudao.module.fish.convert.zkpondfishdetail.ZkPondFishDetailConvert;
import cn.iocoder.yudao.module.fish.service.zkpondfishdetail.ZkPondFishDetailService;

@Tag(name = "管理后台 - 存塘鱼苗明细")
@RestController
@RequestMapping("/fish/zk-pond-fish-detail")
@Validated
@Slf4j
public class ZkPondFishDetailController implements ZkPondFishDetailControllerApi {

    @Resource
    private ZkPondFishDetailService zkPondFishDetailService;

    @Resource
    private ZkPondFishService zkPondFishService;

    @Resource
    private CommonDictDataMapper commonDictDataMapper;

    @Resource
    private ZkPondService zkPondService;
    @Resource
    private DictDataService dictDataService;
    @Resource
    private OutOrderProductService outOrderProductService;
    @Resource
    private ProductService productService;
    @Resource
    private FishDetailToBatchTool fishDetailToBatchTool;
    @Autowired
    @Lazy
    private ZkFishOperationLogController zkFishOperationLogController;
    @Resource
    private ZkDataReviseService zkDataReviseService;
    @Autowired
    @Lazy
    private ZkFishOperationLogService zkFishOperationLogService;
    @Autowired
    @Lazy
    private ZkSpecsLogService zkSpecsLogService;
    @Autowired
    private ThreadPoolExecutor executor;
    @Autowired
    private SyncPondFishTypeSchedule syncPondFishTypeSchedule;
    @Resource
    private TransactionTemplate transactions;
    @Resource
    private ZkPondMapper pondMapper;
    @Autowired
    @Lazy
    private ListToAnalysisTool deathAnalysis;

    private static boolean death(String type) {
        return PondFishDetailAddTypeEnum.DEAD.getAddType().equals(type);
    }

    // 业务明细、存量、批次和当天快照同一事务落库，提交后再刷新跨池统计，避免异步读到旧数据。
    private <T> CommonResult<T> writeDeath(Long pondId, Supplier<CommonResult<T>> change) {
        CommonResult<T> result = transactions.execute(status -> {
            if (pondId == null || pondMapper.selectOne(new QueryWrapper<ZkPondDO>()
                    .eq("id", pondId).eq("deleted", 0).last("FOR UPDATE")) == null) {
                return CommonResult.error(400, "鱼池不存在或无权操作");
            }
            CommonResult<T> response = change.get();
            if (!response.isSuccess()) {
                status.setRollbackOnly();
            } else {
                syncPondFishTypeSchedule.refreshToday(TenantContextHolder.getRequiredTenantId(), List.of(pondId));
            }
            return response;
        });
        if (result != null && result.isSuccess()) refreshDeathStatistics(pondId, result);
        return result;
    }

    void refreshDeathStatistics(Long pondId, CommonResult<?> result) {
        try {
            zkFishOperationLogController.genLog();
        } catch (Exception ex) {
            // 库存和明细已提交，统计异常不能让前端把成功的写入重试一遍。
            log.warn("池 {} 死亡记录已保存，改为直接核对按池统计", pondId, ex);
            try {
                deathAnalysis.reconcilePondDeathLogs();
            } catch (Exception retry) {
                log.error("池 {} 死亡记录已保存，按池统计仍需刷新", pondId, retry);
                result.put("statisticsWarning", "明细及存量已保存，统计待刷新，请勿重复提交");
            }
        }
    }

    @PostMapping("/create")
    @Operation(summary = "创建鱼苗操作明细zk_pond_fish_detail")
    public CommonResult<Long> createZkPondFishDetail(@Valid @RequestBody ZkPondFishDetailCreateReqVO createReqVO) {
        if (death(createReqVO.getAddType())) {
            return writeDeath(createReqVO.getPondId(), () -> createDetail(createReqVO));
        }
        return createDetail(createReqVO);
    }

    private CommonResult<Long> createDetail(ZkPondFishDetailCreateReqVO createReqVO) {
        // 禁止未来日期录入，避免死亡/盘点链按时间错序导致存塘混乱
        if (createReqVO.getCreateTime() != null) {
            LocalDateTime endToday = LocalDateTime.now().toLocalDate().atTime(23, 59, 59);
            if (createReqVO.getCreateTime().isAfter(endToday)) {
                return CommonResult.error(400, "不能录入未来日期，避免存塘对账混乱");
            }
        }
        // 0. 以数据库实时存塘数据为准补齐池信息与历史鱼数，避免前端缓存陈旧导致鱼数异常
        if (createReqVO.getPondId() != null) {
            try {
                ZkPondDO currentPond = zkPondService.getZkPond(createReqVO.getPondId());
                if (currentPond != null) {
                    if (StringUtils.isBlank(createReqVO.getPondDetailNum())) {
                        createReqVO.setPondDetailNum(currentPond.getPondDetailNum());
                    }
                    if (StringUtils.isBlank(createReqVO.getPondName())) {
                        createReqVO.setPondName(currentPond.getPondName());
                    }
                    if (StringUtils.isBlank(createReqVO.getPondNum())) {
                        createReqVO.setPondNum(currentPond.getPondNum());
                    }
                    if (StringUtils.isBlank(createReqVO.getPondSystemName())) {
                        createReqVO.setPondSystemName(currentPond.getPondSystemName());
                    }
                    if (createReqVO.getWorkshopId() == null) {
                        createReqVO.setWorkshopId(currentPond.getWorkshopId());
                    }
                    if (StringUtils.isBlank(createReqVO.getWorkshopName())) {
                        createReqVO.setWorkshopName(currentPond.getWorkshopName());
                    }
                    if (PondFishDetailAddTypeEnum.DEAD.getAddType().equals(createReqVO.getAddType())) {
                        String batch = currentPond.getBatchNumber();
                        if (StringUtils.isNotBlank(batch)) {
                            // 混养池没有按批核实的死亡数时，保留原池的整组批次。
                            if (StringUtils.isBlank(createReqVO.getBatchNumber())) {
                                createReqVO.setBatchNumber(batch);
                            } else if (!containsBatches(batch, createReqVO.getBatchNumber())) {
                                return CommonResult.error(400, "批次与当前鱼池不一致，请重新选择鱼池");
                            }
                        }
                        // 单批池的品种和商品必须能追到本池有效投放，不从上一池的表单值或其他池套用。
                        String chosen = createReqVO.getBatchNumber();
                        if (!StringUtils.containsAny(chosen, ',', '，')) {
                            var latest = zkPondFishDetailService.list(new LambdaQueryWrapper<ZkPondFishDetailDO>()
                                    .eq(ZkPondFishDetailDO::getDeleted, false)
                                    .eq(ZkPondFishDetailDO::getPondId, currentPond.getId())
                                    .eq(ZkPondFishDetailDO::getAddType, PondFishDetailAddTypeEnum.ADD.getAddType())
                                    .eq(StringUtils.isNotBlank(batch), ZkPondFishDetailDO::getBatchNumber, chosen)
                                    .le(ZkPondFishDetailDO::getCreateTime, createReqVO.getCreateTime() == null
                                            ? LocalDateTime.now() : createReqVO.getCreateTime())
                                    .orderByDesc(ZkPondFishDetailDO::getCreateTime, ZkPondFishDetailDO::getId)
                                    .last("LIMIT 1"));
                            if (!latest.isEmpty()) {
                                ZkPondFishDetailDO source = latest.get(0);
                                if (pendingStock(source)) {
                                    if (StringUtils.isNotBlank(chosen)) {
                                        return CommonResult.error(400, "投放来源待核实，不能在死亡记录中指定采购批次");
                                    }
                                    retainPendingSource(createReqVO, source);
                                } else if (StringUtils.isBlank(chosen) || Objects.equals(chosen, source.getBatchNumber())) {
                                    applyDeathSource(createReqVO, source);
                                } else {
                                    return CommonResult.error(400, "批次与该池投放记录不一致");
                                }
                            }
                        }
                        createReqVO.setDeptId(currentPond.getDeptId());
                        createReqVO.setTenantId(TenantContextHolder.getRequiredTenantId());
                    } else if (StringUtils.isBlank(createReqVO.getBatchNumber()) && StringUtils.isNotBlank(currentPond.getBatchNumber())) {
                        String firstBatch = currentPond.getBatchNumber().split("[,，]")[0].trim();
                        if (StringUtils.isNotBlank(firstBatch)) {
                            createReqVO.setBatchNumber(firstBatch);
                        }
                    }
                    if (createReqVO.getDeptId() == null) {
                        createReqVO.setDeptId(currentPond.getDeptId());
                    }
                    ZkPondFishDO currentPondFish = zkPondFishService.getByPondId(createReqVO.getPondId());
                    long authHistory = currentPond.getFishNum() != null
                            ? currentPond.getFishNum()
                            : (currentPondFish != null && currentPondFish.getFishNum() != null ? currentPondFish.getFishNum() : 0L);
                    long opFishNum = createReqVO.getFishNum() != null ? createReqVO.getFishNum() : 0L;
                    if (death(createReqVO.getAddType())) {
                        if (currentPondFish == null || !Objects.equals(currentPondFish.getFishNum(), authHistory)) {
                            return CommonResult.error(400, "请先核对存塘数量");
                        }
                        if (opFishNum <= 0 || opFishNum > authHistory) {
                            return CommonResult.error(400, "死亡数量应为正整数且不能超过存塘数量");
                        }
                        createReqVO.setZkPondFishId(currentPondFish.getId());
                        createReqVO.setInventoryFishNum(Math.toIntExact(authHistory));
                    }
                    createReqVO.setHistoryFishNum((int) authHistory);
                    if (StringUtils.equals(PondFishDetailAddTypeEnum.ADD.getAddType(), createReqVO.getAddType())
                            || StringUtils.equals(PondFishDetailAddTypeEnum.ADJUST_UP.getAddType(), createReqVO.getAddType())) {
                        createReqVO.setCurrFishNum((int) (authHistory + opFishNum));
                    } else if (StringUtils.equals(PondFishDetailAddTypeEnum.DEAD.getAddType(), createReqVO.getAddType())
                            || StringUtils.equals(PondFishDetailAddTypeEnum.SALE.getAddType(), createReqVO.getAddType())
                            || StringUtils.equals(PondFishDetailAddTypeEnum.SPLIT.getAddType(), createReqVO.getAddType())
                            || StringUtils.equals(PondFishDetailAddTypeEnum.ADJUST_DOWN.getAddType(), createReqVO.getAddType())) {
                        createReqVO.setCurrFishNum((int) Math.max(0L, authHistory - opFishNum));
                    }
                    // 死亡录入：若前端未传盘点存鱼量，默认用操作前权威存塘作为盘点值
                    if (StringUtils.equals(PondFishDetailAddTypeEnum.DEAD.getAddType(), createReqVO.getAddType())
                            && createReqVO.getInventoryFishNum() == null) {
                        createReqVO.setInventoryFishNum((int) authHistory);
                    }
                }
            } catch (Exception e) {
                log.warn("[createZkPondFishDetail] backfill pond info failed for pondId={}: {}", createReqVO.getPondId(), e.getMessage());
                if (PondFishDetailAddTypeEnum.DEAD.getAddType().equals(createReqVO.getAddType())) {
                    return CommonResult.error(500, "无法核对鱼池信息，死亡记录未保存");
                }
            }
        }
        // 1. 添加数据
        ZkPondFishDetailDO zkPondFishDetail = zkPondFishDetailService.createZkPondFishDetail(createReqVO);
        CommonUtil.copyPropertiesIgnoreNull(createReqVO, zkPondFishDetail);
        zkPondFishDetail.setFishName(createReqVO.getFishName());
        if (death(zkPondFishDetail.getAddType())) {
            zkPondFishService.updateDead(zkPondFishDetail, -zkPondFishDetail.getFishNum());
            FishSystemLogTool.gen(new FishSystemLogDO(zkPondFishDetail.getPondDetailNum(), "创建鱼苗操作明细zk_pond_fish_detail",
                    JSON.toJSONString(zkPondFishDetail), null, null, null).setRemark(zkPondFishDetail.selectOperationName()));
            return success(zkPondFishDetail.getId());
        }
        // 2. 同步数据到 存塘鱼苗统计
        ZkPondFishDO zkPondFishDO = syncData_ZkPondFishDO( zkPondFishDetail);
        // 3. 同步 数据到明细
        zkPondFishDetailService.customUpdate(zkPondFishDetail.build_zkPondFishId(zkPondFishDO.getId()));
        // 4. 同步批次数据
        if (StringUtils.isNotBlank(zkPondFishDetail.getBatchNumber())
                && !StringUtils.containsAny(zkPondFishDetail.getBatchNumber(), ',', '，')) {
            fishDetailToBatchTool.syncDataToBatchNumber(zkPondFishDetail);
        }
        // 5. 操作完成 以后 同步 统计日志
        zkFishOperationLogController.genLog();
        // 同步操作日志，方便追踪问题，后续可注释
        FishSystemLogTool.gen(new FishSystemLogDO(createReqVO.getPondDetailNum(), "创建鱼苗操作明细zk_pond_fish_detail", JSON.toJSONString(zkPondFishDetail), null, null, null)
                .setRemark(zkPondFishDetail.selectOperationName()));
        syncStatic();
        return success(zkPondFishDetail.getId());
    }

    static void applyDeathSource(ZkPondFishDetailBaseVO request, ZkPondFishDetailDO source) {
        request.setBatchNumber(source.getBatchNumber());
        request.setProductNo(source.getProductNo());
        request.setFishTypes(source.getFishTypes());
        request.setFishName(source.getFishName());
        request.setSupplierId(source.getSupplierId());
        request.setSupplier(source.getSupplier());
        request.setSupplierAddress(source.getSupplierAddress());
        String spec = source.getFishSpec();
        if (StringUtils.isBlank(request.getFishSpec()) || request.getFishSpec().trim().matches("0+(\\.0+)?")
                || (StringUtils.isNotBlank(spec) && !StringUtils.containsAny(spec, "0123456789"))) {
            request.setFishSpec(spec);
        }
    }

    static boolean containsBatches(String pond, String selected) {
        var batches = Arrays.stream(pond.split("[,，]")).map(String::trim).filter(StringUtils::isNotBlank).toList();
        return Arrays.stream(selected.split("[,，]", -1)).map(String::trim).allMatch(batches::contains);
    }

    static boolean pendingStock(ZkPondFishDetailDO detail) {
        return StringUtils.isBlank(detail.getBatchNumber()) && StringUtils.isBlank(detail.getFishTypes())
                && StringUtils.contains(detail.getRemark(), "来源待核实");
    }

    static void retainPendingSource(ZkPondFishDetailBaseVO request, ZkPondFishDetailDO source) {
        request.setBatchNumber(null);
        request.setProductNo(null);
        request.setFishTypes(null);
        request.setFishName(source.getFishName());
        request.setFishSpec(source.getFishSpec());
        request.setSupplierId(null);
        request.setSupplier(null);
        request.setSupplierAddress(null);
        if (!StringUtils.contains(request.getRemark(), "来源待核实")) {
            request.setRemark(StringUtils.defaultString(request.getRemark()) + " 来源待核实");
        }
    }

    public void syncStatic() {
        Long tenant = TenantContextHolder.getRequiredTenantId();
        CompletableFuture.runAsync(() -> TenantUtils.execute(tenant, syncPondFishTypeSchedule::scheduleMethod), executor);
    }

    // 添加投喂鱼苗明细，同时同步数据到 存塘鱼苗统计
    private ZkPondFishDO syncData_ZkPondFishDO(ZkPondFishDetailDO zkPondFishDetail) {
        // 1. 添加 zk_pond_fish 数据
        ZkPondFishDO zkPondFishDO = zkPondFishService.getByPondId(zkPondFishDetail.getPondId());
        if(zkPondFishDO == null) {
            // 为空则需要添加
            zkPondFishDO = OperationForFishTool.parseAdd(zkPondFishDetail);
            zkPondFishService.customInsert(zkPondFishDO.build_detailJson(zkPondFishDetail).build_batchNumber(zkPondFishDetail.getBatchNumber()));
        } else {
            // 不为空，直接更新就好了
            OperationForFishTool.parseUpdate(zkPondFishDetail, zkPondFishDO);
            zkPondFishDO.update_detailJson(zkPondFishDetail);
            if (!PondFishDetailAddTypeEnum.DEAD.getAddType().equals(zkPondFishDetail.getAddType())) {
                zkPondFishDO.build_batchNumber(zkPondFishDetail.getBatchNumber());
            }
            zkPondFishService.customUpdate(zkPondFishDO);
        }
        // 2. 更新 zk_pond 数据
        String pondBatch = PondFishDetailAddTypeEnum.DEAD.getAddType().equals(zkPondFishDetail.getAddType())
                ? zkPondFishDO.getBatchNumber() : zkPondFishDetail.getBatchNumber();
        zkPondService.customUpdateById(new ZkPondDO(zkPondFishDO.getPondId(), zkPondFishDO.getFishNum(),
                pondBatch).build_fishTypes(zkPondFishDO.getFishTypes())
                .build_fishSpec(zkPondFishDO.getCurrFishSpec()));
        // 3. 如果是分池， 目标塘需要更新数据
        if(StringUtils.equals(PondFishDetailAddTypeEnum.SPLIT.getAddType(), zkPondFishDetail.getAddType())) {
            syncData_to_targetPond(zkPondFishDetail); // 如果是分池，则目标塘需要添加 鱼苗数
            List<ZkSpecsLogDO> logDOs = zkSpecsLogService.updateLogBySpecs(zkPondFishDetail);
            log.warn("【执行分池操作-{}】middle,分池规格同步到zk_specs_log,更新数据:{}，成功入库", TokenUtil.userInfo(), JSON.toJSONString(logDOs));
        } else if(StringUtils.equals(PondFishDetailAddTypeEnum.ADD.getAddType(), zkPondFishDetail.getAddType())) { // 投放需要 减少当前批次鱼苗数量
            // 1:投放; 同步鱼苗数据到 erp_purchase_in_items(通过 zk_pond_fish_detail.batch_number=erp_purchase_in_items.relation_order_no)
            outOrderProductService.update_remainingInventory(zkPondFishDetail.getBatchNumber(), zkPondFishDetail.getRemainingInventory(), zkPondFishDetail.getFishNum());
        } else { // -1:销售;-2:死亡; zk_pond_fish_detail_add_type 需要更新pl_product库存数量
            if (StringUtils.isNotBlank(zkPondFishDetail.getProductNo())) {
                productService.updateStoreByProductNo(zkPondFishDetail.getProductNo(), zkPondFishDetail.getFishNum());
            }
            if(StringUtils.equals(PondFishDetailAddTypeEnum.DEAD.getAddType(), zkPondFishDetail.getAddType())) { // 死亡
            } else if(StringUtils.equals(PondFishDetailAddTypeEnum.SALE.getAddType(), zkPondFishDetail.getAddType())) { // 销售
            }
        }

        return zkPondFishDO;
    }

    // 分池，同步数据到 目标存塘鱼苗统计
    public ZkPondFishDO syncData_to_targetPond(ZkPondFishDetailDO zkPondFishDetail) {
        // 0. 判断是否是自己给自己分池,如果是就不需要后面的逻辑了
        ZkPondFishDO safeDO = syncData_to_targetPond_safe(zkPondFishDetail);
        if(safeDO != null) return safeDO;
        // 1. 添加 zk_pond_fish 数据
        ZkPondFishDO zkPondFishDO = zkPondFishService.getByPondId(zkPondFishDetail.getTargetPondId());
        if(zkPondFishDO == null) {
            // 为空则需要添加, 因为为空只可能是 直接更新数据，前台计算了基本信息
            zkPondFishDO = OperationForFishTool.parseSplit(zkPondFishDetail);
            zkPondFishService.customInsert(zkPondFishDO.build_for_targetDetailJson(zkPondFishDetail).build_batchNumber(null)); // 获取 存塘鱼统计数据
        } else {
            // 不为空，则需要根据 投放类型 来更新鱼数量
            OperationForFishTool.parseUpdateForSplit(zkPondFishDetail, zkPondFishDO);
            zkPondFishService.customUpdate(zkPondFishDO.update_detailJson(zkPondFishDetail).build_batchNumber(null));
        }
        // 2. 更新 zk_pond 数据
        zkPondService.customUpdateById(new ZkPondDO(zkPondFishDetail.getTargetPondId(), zkPondFishDO.getFishNum(), zkPondFishDetail.getBatchNumber())
                .setFishSpec(zkPondFishDO.getCurrFishSpec()));
        return zkPondFishDO;
    }

    // 新增分池类型，就是自己给自己分池，实际就是 直接更新数据，同步数据到 目标存塘鱼苗统计
    public ZkPondFishDO syncData_to_targetPond_safe(ZkPondFishDetailDO zkPondFishDetail) {
        if(!Objects.equals(zkPondFishDetail.getPondId(), zkPondFishDetail.getTargetPondId())) return null;
        // 1. 添加 zk_pond_fish 数据
        ZkPondFishDO zkPondFishDO = zkPondFishService.getByPondId(zkPondFishDetail.getTargetPondId());
        if(zkPondFishDO == null) {
            // 为空则需要添加, 因为为空只可能是 直接更新数据，前台计算了基本信息
            zkPondFishDO = OperationForFishTool.parseSplit4Safe(zkPondFishDetail);
            zkPondFishService.customInsert(zkPondFishDO.build_for_targetDetailJson(zkPondFishDetail).build_batchNumber(null)); // 获取 存塘鱼统计数据
        } else {
            // 不为空，则需要根据 投放类型 来更新鱼数量
            OperationForFishTool.parseUpdateForSplit4Safe(zkPondFishDetail, zkPondFishDO);
            zkPondFishService.customUpdate(zkPondFishDO.update_detailJson(zkPondFishDetail).build_batchNumber(null));
        }
        // 2. 更新 zk_pond 数据
        zkPondService.customUpdateById(new ZkPondDO(zkPondFishDetail.getTargetPondId(), zkPondFishDO.getFishNum(), zkPondFishDetail.getBatchNumber())
                .setFishSpec(zkPondFishDO.getCurrFishSpec()));
        return zkPondFishDO;
    }

    @PutMapping("/update")
    @Operation(summary = "更新鱼苗操作明细zk_pond_fish_detail")
    public CommonResult<Boolean> updateZkPondFishDetail(@Valid @RequestBody ZkPondFishDetailUpdateReqVO updateReqVO) {
        ZkPondFishDetailDO record = zkPondFishDetailService.getById(updateReqVO.getId());
        if (record == null) return CommonResult.error(400, "明细已删除或不存在");
        if (death(record.getAddType())) {
            return writeDeath(record.getPondId(), () -> updateDetail(updateReqVO));
        }
        if (death(updateReqVO.getAddType())) return CommonResult.error(400, "不能将其他操作改为死亡记录");
        return updateDetail(updateReqVO);
    }

    private CommonResult<Boolean> updateDetail(ZkPondFishDetailUpdateReqVO updateReqVO) {
        ZkPondFishDetailDO origin = zkPondFishDetailService.getById(updateReqVO.getId());
        if (origin == null) {
            return success(false);
        }
        if (updateReqVO.getPondId() == null) updateReqVO.setPondId(origin.getPondId());
        if (StringUtils.isBlank(updateReqVO.getAddType())) updateReqVO.setAddType(origin.getAddType());
        if (StringUtils.isBlank(updateReqVO.getPondDetailNum())) updateReqVO.setPondDetailNum(origin.getPondDetailNum());
        if (StringUtils.isBlank(updateReqVO.getPondName())) updateReqVO.setPondName(origin.getPondName());
        if (StringUtils.isBlank(updateReqVO.getPondNum())) updateReqVO.setPondNum(origin.getPondNum());
        if (StringUtils.isBlank(updateReqVO.getPondSystemName())) updateReqVO.setPondSystemName(origin.getPondSystemName());
        if (updateReqVO.getWorkshopId() == null) updateReqVO.setWorkshopId(origin.getWorkshopId());
        if (StringUtils.isBlank(updateReqVO.getWorkshopName())) updateReqVO.setWorkshopName(origin.getWorkshopName());
        if (StringUtils.isBlank(updateReqVO.getBatchNumber())) updateReqVO.setBatchNumber(origin.getBatchNumber());
        if (PondFishDetailAddTypeEnum.DEAD.getAddType().equals(origin.getAddType()) && pendingStock(origin)) {
            if (!Objects.equals(origin.getPondId(), updateReqVO.getPondId()) || StringUtils.isNotBlank(updateReqVO.getBatchNumber())) {
                return CommonResult.error(400, "来源待核实，请先核实投放记录");
            }
            retainPendingSource(updateReqVO, origin);
        }
        if (updateReqVO.getDeptId() == null) updateReqVO.setDeptId(origin.getDeptId());

        long oldFish = origin.getFishNum() == null ? 0L : origin.getFishNum();
        long newFish = updateReqVO.getFishNum() == null ? oldFish : updateReqVO.getFishNum();
        if (death(origin.getAddType())) {
            if (!death(updateReqVO.getAddType()) || !Objects.equals(origin.getPondId(), updateReqVO.getPondId())
                    || !Objects.equals(origin.getBatchNumber(), updateReqVO.getBatchNumber())) {
                return CommonResult.error(400, "死亡修正不能变更鱼池、批次或操作类型");
            }
            if (updateReqVO.getCreateTime() != null && updateReqVO.getCreateTime().toLocalDate().isAfter(java.time.LocalDate.now())) {
                return CommonResult.error(400, "不能录入未来日期");
            }
            var fish = zkPondFishService.getByPondId(origin.getPondId());
            if (fish == null || newFish <= 0 || newFish > fish.getFishNum() + oldFish
                    || (origin.getHistoryFishNum() != null && newFish > origin.getHistoryFishNum())) {
                return CommonResult.error(400, "死亡数量应为正整数且不能超过可用鱼数");
            }
            updateReqVO.setHistoryFishNum(origin.getHistoryFishNum());
            updateReqVO.setInventoryFishNum(origin.getInventoryFishNum());
            updateReqVO.setDeptId(origin.getDeptId());
            updateReqVO.setTenantId(origin.getTenantId());
            updateReqVO.setZkPondFishId(origin.getZkPondFishId());
            updateReqVO.setFishSpec(origin.getFishSpec());
            applyDeathSource(updateReqVO, origin);
            updateReqVO.setOriginData(oldFish);
            updateReqVO.setDifferenceData(newFish - oldFish);
            updateReqVO.setChangeRatio(null);
        }
        if (updateReqVO.getOriginData() == null) {
            updateReqVO.setOriginData(oldFish);
        }
        if (updateReqVO.getDifferenceData() == null) {
            updateReqVO.setDifferenceData(newFish - oldFish);
        }
        if (updateReqVO.getChangeRatio() == null && updateReqVO.getDifferenceData() != null) {
            if (oldFish == 0L) {
                updateReqVO.setChangeRatio(BigDecimal.ZERO);
            } else {
                updateReqVO.setChangeRatio(EasyBigDecimalUtil.divide(
                        BigDecimal.valueOf(updateReqVO.getDifferenceData()),
                        BigDecimal.valueOf(oldFish)));
            }
        }

        // 1. 修改 投放、分池、死亡、销售 记录，需要将 zk_pond_fish_detail.statisticsType 改为 未统计，方便 统计得到zk_fish_operation_log
        ZkPondFishDetailDO updateObj = BeanUtils.toBean(updateReqVO, ZkPondFishDetailDO.class);
        Long differenceData = oldFish - newFish;
        if (origin.getHistoryFishNum() != null) {
            if (StringUtils.equals(PondFishDetailAddTypeEnum.ADD.getAddType(), updateReqVO.getAddType())) {
                updateObj.setCurrFishNum((int) Math.max(0L, origin.getHistoryFishNum() + newFish));
            } else if (StringUtils.equals(PondFishDetailAddTypeEnum.DEAD.getAddType(), updateReqVO.getAddType())
                    || StringUtils.equals(PondFishDetailAddTypeEnum.SALE.getAddType(), updateReqVO.getAddType())
                    || StringUtils.equals(PondFishDetailAddTypeEnum.SPLIT.getAddType(), updateReqVO.getAddType())) {
                updateObj.setCurrFishNum((int) Math.max(0L, origin.getHistoryFishNum() - newFish));
            }
        }
        updateObj.setDifferenceData(differenceData).setStatisticsType(FishStatisticsTypeEnum.NOT_STATISTICS.getStatisticsType());
        updateFishDetail(updateObj.build_addType(updateReqVO.getAddType()));
        if (death(origin.getAddType()) && origin.getCreateTime() != null && updateObj.getCreateTime() != null
                && !origin.getCreateTime().toLocalDate().equals(updateObj.getCreateTime().toLocalDate())) {
            invalidateRemovedDeath(origin);
        }
        // 2. 同步到修正记录
        zkDataReviseService.customInsert(updateReqVO);
        // 3. 死亡记录在事务提交后由 writeDeath 刷新。
        if (!death(origin.getAddType())) zkFishOperationLogController.genLog();
        // 同步操作日志，方便追踪问题，后续可注释
        FishSystemLogTool.gen(new FishSystemLogDO(updateReqVO.getPondDetailNum(), "更新鱼苗操作明细zk_pond_fish_detail", JSON.toJSONString(origin), JSON.toJSONString(updateObj), null, null)
                .setRemark(updateObj.selectOperationName()));
        if (!death(origin.getAddType())) syncStatic();

        return success(true);
    }

    public CommonResult<Boolean> updateFishDetail(ZkPondFishDetailDO zkPondFishDetailDO) {
        // 1. 直接更新数据
        zkPondFishDetailService.customUpdate(zkPondFishDetailDO);
        // 2. 同步数据 zk_pond_fish
        Long differenceData = zkPondFishDetailDO.getDifferenceData();
        if(StringUtils.equals(PondFishDetailAddTypeEnum.ADD.getAddType(), zkPondFishDetailDO.getAddType())) {
            zkPondFishService.updatePush(zkPondFishDetailDO, differenceData);
            // 2.1:投放; 同步鱼苗数据到 erp_purchase_in_items(通过 zk_pond_fish_detail.batch_number=erp_purchase_in_items.relation_order_no)
            outOrderProductService.update_remainingInventory(zkPondFishDetailDO.getBatchNumber(), null, -differenceData);
        } else if(StringUtils.equals(PondFishDetailAddTypeEnum.DEAD.getAddType(), zkPondFishDetailDO.getAddType())) {
            zkPondFishService.updateDead(zkPondFishDetailDO, differenceData);
        } else if(StringUtils.equals(PondFishDetailAddTypeEnum.SPLIT.getAddType(), zkPondFishDetailDO.getAddType())) {
            zkPondFishService.updateSplit(zkPondFishDetailDO, differenceData);
            List<ZkSpecsLogDO> logDOs = zkSpecsLogService.updateLogBySpecs(zkPondFishDetailDO);
            log.warn("【执行分池操作-{}】middle,分池规格同步到zk_specs_log,更新数据:{}，成功入库", TokenUtil.userInfo(), JSON.toJSONString(logDOs));
        } else if(StringUtils.equals(PondFishDetailAddTypeEnum.SALE.getAddType(), zkPondFishDetailDO.getAddType())) {

        } else {

        }
        return success(true);
    }

    @Override
    public CommonResult<Long> createZkPondFishDetail(String param) {
        ZkPondFishDetailCreateReqVO createReqVO = JSON.parseObject(param, ZkPondFishDetailCreateReqVO.class);
        return createZkPondFishDetail(createReqVO);
    }

    @Override
    public CommonResult<Boolean> updateZkPondFishDetail(String param) {
        ZkPondFishDetailUpdateReqVO updateReqVO = JSON.parseObject(param, ZkPondFishDetailUpdateReqVO.class);
        return updateZkPondFishDetail(updateReqVO);
    }

    // 清掉某一维度当天最后一条死亡后，增量计算不会再收到该分组。
    // 只作废确实已空的分组；按池行继续由对账保留，零死亡日也能显示存量。
    void invalidateRemovedDeath(ZkPondFishDetailDO removed) {
        if (removed.getCreateTime() == null) return;
        var day = removed.getCreateTime().toLocalDate();
        var affected = zkFishOperationLogService.getByLogDay(day.toString()).stream()
                .filter(row -> sameDeathGroup(row, removed)).toList();
        if (affected.isEmpty()) return;
        var remaining = zkPondFishDetailService.list(new LambdaQueryWrapper<ZkPondFishDetailDO>()
                .eq(ZkPondFishDetailDO::getDeleted, false)
                .eq(ZkPondFishDetailDO::getAddType, PondFishDetailAddTypeEnum.DEAD.getAddType())
                .ge(ZkPondFishDetailDO::getCreateTime, day.atStartOfDay())
                .lt(ZkPondFishDetailDO::getCreateTime, day.plusDays(1).atStartOfDay()));
        var empty = new ArrayList<ZkFishOperationLogDO>();
        ZkPondFishDetailDO recalculate = null;
        for (var row : affected) {
            var match = remaining.stream().filter(detail -> sameDeathGroup(row, detail)).findFirst();
            if (match.isPresent()) {
                recalculate = match.get();
            } else {
                row.setDeleted(true);
                empty.add(row);
            }
        }
        if (!empty.isEmpty()) zkFishOperationLogService.customUpdateBatch(empty);
        if (recalculate != null) {
            // StatisticsComponent 以未统计行的日期为入口，再加载该日的全部有效死亡。
            recalculate.setStatisticsType(FishStatisticsTypeEnum.NOT_STATISTICS.getStatisticsType());
            zkPondFishDetailService.customUpdate(recalculate);
        }
    }

    private static boolean sameDeathGroup(ZkFishOperationLogDO row, ZkPondFishDetailDO detail) {
        if (!Objects.equals(row.getTenantId(), detail.getTenantId())
                || !Objects.equals(row.getDeptId(), detail.getDeptId())) return false;
        String type = row.getLogType();
        if (FishOperationLogTypeEnum.BATCH.getLogType().equals(type)) {
            return StringUtils.isNotBlank(detail.getBatchNumber()) && detail.getBatchNumber().equals(row.getBatchNumber());
        }
        if (FishOperationLogTypeEnum.WORKSHOP.getLogType().equals(type)) {
            return detail.getWorkshopId() != null && detail.getWorkshopId().equals(row.getWorkshopId());
        }
        return FishOperationLogTypeEnum.SYSTEM.getLogType().equals(type)
                && StringUtils.isNotBlank(detail.getPondNum()) && detail.getPondNum().equals(row.getPondNum());
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除鱼苗操作明细zk_pond_fish_detail")
    @Parameter(name = "id", description = "编号", required = true)
    public CommonResult<Boolean> deleteZkPondFishDetail(@RequestParam("id") Long id) {
        ZkPondFishDetailDO record = zkPondFishDetailService.getById(id);
        if (record == null) return success(true);
        if (death(record.getAddType())) {
            return writeDeath(record.getPondId(), () -> {
                ZkPondFishDetailDO deleted = zkPondFishDetailService.deleteZkPondFishDetail(id);
                zkPondFishService.updateDead(deleted, deleted.getFishNum());
                invalidateRemovedDeath(deleted);
                FishSystemLogTool.gen(new FishSystemLogDO(deleted.getPondDetailNum(), LogRecordConstants.DELETE_POND_FISH_DETAIL,
                        JSON.toJSONString(deleted), null, null, null).setRemark(deleted.selectOperationName()));
                return success(true);
            });
        }
        // 1. 删除数据
        ZkPondFishDetailDO zkPondFishDetailDO = zkPondFishDetailService.deleteZkPondFishDetail(id);
        if (zkPondFishDetailDO == null) {
            return success(true);
        }
        String currAddType = zkPondFishDetailDO.getAddType();
        // 2. 同步数据到 存塘鱼苗数据统计
        ZkPondFishDO zkPondFishDO = zkPondFishService.getByPondId(zkPondFishDetailDO.getPondId());
        if (zkPondFishDO != null) {
            zkPondFishDetailDO.setAddType(currAddType);
            zkPondFishDO.update_detailJson_forDel(zkPondFishDetailDO);
            zkPondFishDetailDO.setAddType(currAddType);
            zkPondFishService.customUpdate(zkPondFishDO);
            zkPondService.updateById(new ZkPondDO(zkPondFishDO.getPondId(), zkPondFishDO.getFishNum()));
        }
        // 3. 如果是分池，则目标塘也需要还原数据
        if(StringUtils.equals(PondFishDetailAddTypeEnum.SPLIT.getAddType(), currAddType)) {
            ZkPondFishDO target_zkPondFishDO = zkPondFishService.getByPondId(zkPondFishDetailDO.getTargetPondId());
            if (target_zkPondFishDO != null) {
                zkPondFishDetailDO.setAddType(currAddType);
                target_zkPondFishDO.update_detailJson_forDel(zkPondFishDetailDO);
                zkPondFishDetailDO.setAddType(currAddType);
                zkPondFishService.customUpdate(target_zkPondFishDO);
                zkPondService.updateById(new ZkPondDO(target_zkPondFishDO.getPondId(), target_zkPondFishDO.getFishNum()));
            }
        } else if(StringUtils.equals(PondFishDetailAddTypeEnum.ADD.getAddType(), currAddType)) { // 投放需要 减少当前批次鱼苗数量
            // 1:投放; 同步鱼苗数据到 erp_purchase_in_items(通过 zk_pond_fish_detail.batch_number=erp_purchase_in_items.relation_order_no)
            outOrderProductService.update_remainingInventory(zkPondFishDetailDO.getBatchNumber(), zkPondFishDetailDO.getRemainingInventory(), -zkPondFishDetailDO.getFishNum());
        } else { // -1:销售;-2:死亡; zk_pond_fish_detail_add_type 需要更新pl_product库存数量
            if (StringUtils.isNotBlank(zkPondFishDetailDO.getProductNo()) && !"0".equals(zkPondFishDetailDO.getProductNo())) {
                productService.updateStoreByProductNo(zkPondFishDetailDO.getProductNo(), -zkPondFishDetailDO.getFishNum());
            }
            if(StringUtils.equals(PondFishDetailAddTypeEnum.DEAD.getAddType(), currAddType)) { // 死亡 需要 还原 zk_fish_operation_log 中统计值
                Map<String, List<ZkFishOperationLogDO>> updateRes = zkFishOperationLogService.handleFishDetailReverse(zkPondFishDetailDO);
                log.warn("【{}】middle , 删除数据后，因为是死亡，需要同步zk_fish_operation_log，同步结果：{}", LogRecordConstants.DELETE_POND_FISH_DETAIL, JSON.toJSONString(updateRes));
            } else if(StringUtils.equals(PondFishDetailAddTypeEnum.SALE.getAddType(), currAddType)) { // 销售
            }
        }
        // 4. 实时对账死亡记录与统计日志
        zkFishOperationLogController.genLog();
        // 同步操作日志，方便追踪问题，后续可注释
        FishSystemLogTool.gen(new FishSystemLogDO(zkPondFishDetailDO.getPondDetailNum(), LogRecordConstants.DELETE_POND_FISH_DETAIL, JSON.toJSONString(zkPondFishDetailDO), null, null, null)
                .setRemark(zkPondFishDetailDO.selectOperationName()));
        syncStatic();
        return success(true);
    }

    @GetMapping("/get")
    @Operation(summary = "获得存塘鱼苗明细")
    @Parameter(name = "id", description = "编号", required = true, example = "1024")
    public CommonResult<ZkPondFishDetailRespVO> getZkPondFishDetail(@RequestParam("id") Long id) {
        ZkPondFishDetailDO zkPondFishDetail = zkPondFishDetailService.getZkPondFishDetail(id);
        enhancer_fishInfo(Arrays.asList(zkPondFishDetail));
        return success(BeanUtils.toBean(zkPondFishDetail, ZkPondFishDetailRespVO.class));
    }

    @GetMapping("/list")
    @Operation(summary = "获得存塘鱼苗明细列表")
    @Parameter(name = "ids", description = "编号列表", required = true, example = "1024,2048")
    public CommonResult<List<ZkPondFishDetailRespVO>> getZkPondFishDetailList(@RequestParam("ids") Collection<Long> ids) {
        List<ZkPondFishDetailDO> list = zkPondFishDetailService.getZkPondFishDetailList(ids);
        enhancer_fishInfo(list);
        return success(BeanUtils.toBean(list, ZkPondFishDetailRespVO.class));
    }

    @GetMapping("/page")
    @Operation(summary = "获得存塘鱼苗明细分页")
    public CommonResult<PageResult<ZkPondFishDetailRespVO>> getZkPondFishDetailPage(@Valid ZkPondFishDetailPageReqVO pageVO) {
        PageResult<ZkPondFishDetailDO> pageResult = zkPondFishDetailService.getZkPondFishDetailPage(pageVO);
        enhancer_fishInfo(pageResult.getList());
        if(StringUtils.equals(pageVO.getAddType(), PondFishDetailAddTypeEnum.ADD.getAddType())) {
            enhancer_sevenDayMortalityRate(pageResult.getList(), 7, PondFishDetailAddTypeEnum.ADD.getAddType());
        } else if(StringUtils.equals(pageVO.getAddType(), PondFishDetailAddTypeEnum.SPLIT.getAddType())) {
            enhancer_sevenDayMortalityRate(pageResult.getList(), 3, PondFishDetailAddTypeEnum.SPLIT.getAddType());
        }
        return success(BeanUtils.toBean(pageResult, ZkPondFishDetailRespVO.class));
    }

    /**
     * 统计 zk_pond_fish 的 投放7日死亡量和分池3日死亡量
     */
    public void genLog() {
        // 1. 获取所有pond
        List<ZkPondDO> zkPondDOS = zkPondService.selectList();
        if(EasyListUtil.isEmpty(zkPondDOS)) return;
        Set<Long> pondIdSet = zkPondDOS.stream().map(ZkPondDO::getId).collect(Collectors.toSet());
        List<ZkPondFishDO> zkPondFishDOS = zkPondFishService.selectByPondIdSet(pondIdSet);
        if(EasyListUtil.isEmpty(zkPondFishDOS)) return;
        // 2. 获取所有投放记录
        updatePushDeadInfo(pondIdSet, zkPondFishDOS);
        // 3. 获取所有 分池记录
        updateSplitDeadInfo(pondIdSet, zkPondFishDOS);
        // 4. 将 所有 分池的 投放7日死亡量和分池3日死亡量 获取后，执行更新操作
        zkPondFishService.customBatchUpdate(zkPondFishDOS);
    }
    private void updateSplitDeadInfo(Set<Long> pondIdSet, List<ZkPondFishDO> zkPondFishDOS) {
        List<ZkPondFishDetailDO> splitList = zkPondFishDetailService.getListByPondIds(pondIdSet, PondFishDetailAddTypeEnum.SPLIT.getAddType());
        List<ZkPondFishDetailDO> splitResList = null;
        if(EasyListUtil.isNotEmpty(splitList)) {
            splitResList = enhancer_sevenDayMortalityRate(splitList, 3, PondFishDetailAddTypeEnum.SPLIT.getAddType());
            System.out.println(String.format("updateSplitDeadInfo 1=================>splitResList:%s", JSON.toJSONString(splitResList)));
        }
        if(EasyListUtil.isNotEmpty(splitResList)) {
            Map<Long, List<ZkPondFishDetailDO>> collect = splitResList.stream().collect(Collectors.groupingBy(ZkPondFishDetailDO::getTargetPondId));
            for(ZkPondFishDO pondFish : zkPondFishDOS) {
                List<ZkPondFishDetailDO> tempList = collect.get(pondFish.getPondId());
                if(EasyListUtil.isEmpty(tempList)) continue;
                Long sumFishDeadNum = 0L;
                for(ZkPondFishDetailDO item : tempList) {
                    sumFishDeadNum += item.getSplitAfterDead();
                }
                pondFish.build_splitDayMortalityRate(sumFishDeadNum);
            }
        }
    }
    private void updatePushDeadInfo(Set<Long> pondIdSet, List<ZkPondFishDO> zkPondFishDOS) {
        List<ZkPondFishDetailDO> pushList = zkPondFishDetailService.getListByPondIds(pondIdSet, PondFishDetailAddTypeEnum.ADD.getAddType());
        List<ZkPondFishDetailDO> pushResList = null;
        if(EasyListUtil.isNotEmpty(pushList)) {
            pushResList = enhancer_sevenDayMortalityRate(pushList, 7, PondFishDetailAddTypeEnum.ADD.getAddType());
        }
        if(EasyListUtil.isNotEmpty(pushResList)) {
            Map<Long, List<ZkPondFishDetailDO>> collect = pushResList.stream().collect(Collectors.groupingBy(ZkPondFishDetailDO::getPondId));
            for(ZkPondFishDO pondFish : zkPondFishDOS) {
                List<ZkPondFishDetailDO> tempList = collect.get(pondFish.getPondId());
                if(EasyListUtil.isEmpty(tempList)) continue;
                Long sumFishDeadNum = 0L;
                for(ZkPondFishDetailDO item : tempList) {
                    sumFishDeadNum += item.getSevenDayMortalityRate();
                }
                pondFish.build_recentDayMortalityRate(sumFishDeadNum);
            }
        }
    }

    /**
     * 统计 分池3日、投放7日的 死亡信息
     * @param list
     * @param days
     * @param addType
     * @return
     */
    public List<ZkPondFishDetailDO> enhancer_sevenDayMortalityRate(List<ZkPondFishDetailDO> list, Integer days, String addType) {
        if(EasyListUtil.isEmpty(list)) return null;
        list = list.stream().filter(Objects::nonNull).toList();
        // 1. 投放记录 填充 7日内死亡信息
        Map<Long, ZkPondFishDetailDO> detailDOMap = zkPondFishDetailService.selectMapByDaysMortalityRate(list, days, addType);
        List<ZkPondFishDetailDO> needUpdate = new ArrayList<>();
        for(ZkPondFishDetailDO detailItem : list) {
            Long history_sevenDayMortalityRate = detailItem.getSevenDayMortalityRate();
            Long history_splitAfterDead = detailItem.getSplitAfterDead();

            MapUtils.findAndThen(detailDOMap, detailItem.getId(), currLog -> {
                if(StringUtils.equals(addType, PondFishDetailAddTypeEnum.ADD.getAddType())
                        && !Objects.equals(history_sevenDayMortalityRate, currLog.getFishNum())) {
                    detailItem.setSevenDayMortalityRate(currLog.getFishNum());
                    needUpdate.add(detailItem);
                } else if(StringUtils.equals(addType, PondFishDetailAddTypeEnum.SPLIT.getAddType()) &&
                        !Objects.equals(history_splitAfterDead, currLog.getFishNum())) {
                    detailItem.setSplitAfterDead(currLog.getFishNum());
                    needUpdate.add(detailItem);
                }
            });
        }
        // 2. 有需要更新执行更新逻辑
        if(EasyListUtil.isNotEmpty(needUpdate)) {
            zkPondFishDetailService.customBatchUpdate(needUpdate);
        }
        return list;
    }
    public void enhancer_fishInfo(List<ZkPondFishDetailDO> list) {
        if(EasyListUtil.isEmpty(list)) return;
        list = list.stream().filter(Objects::nonNull).toList();
        // 1. 获取鱼type信息
        List<DictDataVo> dictDataList = dictDataService.getByDictTypes(List.of("zk_pond_fish_types"));
        // 2. 给鱼填充明细信息
        for(ZkPondFishDetailDO item : list) {
            if(item == null) continue;
            for(DictDataVo dict : dictDataList) {
                if(StringUtils.equals(item.getFishTypes(), dict.getValue())) {
                    item.setFishName(dict.getLabel());
                    break;
                }
            }
        }
        // 3. 找到 这个存塘信息，填充当前鱼塘还有多少批次
        Set<Long> pondIdSet = list.stream().map(ZkPondFishDetailDO::getPondId).collect(Collectors.toSet());
        List<ZkPondFishDO> oList = zkPondFishService.selectByPondIdSet(pondIdSet);
        CommonUtil.origins2Targets4(oList, ZkPondFishDO::getPondId, list, ZkPondFishDetailDO::getPondId, (ZkPondFishDO o, ZkPondFishDetailDO t) -> {
            t.setZkPondFishDO(o);
        });
    }


    @GetMapping("/export-excel")
    @Operation(summary = "导出存塘鱼苗明细 Excel")
    // @OperateLog(type = EXPORT)
    public void exportZkPondFishDetailExcel(@Valid ZkPondFishDetailExportReqVO exportReqVO,
              HttpServletResponse response) throws IOException {
        List<ZkPondFishDetailDO> list = zkPondFishDetailService.getZkPondFishDetailList(exportReqVO);
        enhancer_fishInfo(list);
        // 导出 Excel
        List<ZkPondFishDetailExcelVO> datas = BeanUtils.toBean(list, ZkPondFishDetailExcelVO.class);
        ExcelUtils.write(response, "存塘鱼苗明细.xls", "数据", ZkPondFishDetailExcelVO.class, datas);
    }

}
