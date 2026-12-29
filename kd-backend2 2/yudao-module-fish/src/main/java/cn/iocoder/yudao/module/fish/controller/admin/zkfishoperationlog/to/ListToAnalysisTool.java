package cn.iocoder.yudao.module.fish.controller.admin.zkfishoperationlog.to;

import cn.iocoder.yudao.framework.common.util.collection.MapUtils;
import cn.iocoder.yudao.framework.common.util.easy.EasyBigDecimalUtil;
import cn.iocoder.yudao.framework.common.util.easy.EasyDateUtil;
import cn.iocoder.yudao.framework.common.util.easy.EasyListUtil;
import cn.iocoder.yudao.framework.common.util.easy.EmailUtil;
import cn.iocoder.yudao.framework.common.util.easy.StringUtil;
import cn.iocoder.yudao.framework.common.util.exception.ExceptionUtil;
import cn.iocoder.yudao.framework.common.util.obj.CommonUtil;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkfishoperationlog.ZkFishOperationLogDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpond.ZkPondDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfish.ZkPondFishDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfishdetail.ZkPondFishDetailDO;
import cn.iocoder.yudao.module.fish.dal.mysql.zkfishoperationlog.StaticDeadInfoVo3;
import cn.iocoder.yudao.module.fish.dal.mysql.zkfishoperationlog.ZkFishOperationLogMapper;
import cn.iocoder.yudao.module.fish.service.zkfeedinglog.ZkFeedingLogService;
import cn.iocoder.yudao.module.fish.service.zkfishoperationlog.ZkFishOperationLogService;
import cn.iocoder.yudao.module.fish.service.zkpond.ZkPondService;
import cn.iocoder.yudao.module.fish.service.zkpondfish.ZkPondFishService;
import cn.iocoder.yudao.module.fish.service.zkpondfishdetail.ZkPondFishDetailService;
import com.alibaba.fastjson.JSON;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import javax.sql.DataSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * 根据 死亡记录 得到 汇总结果
 * @创建人 lr
 * @创建时间 2025-07-17
 * @描述
 */
@Component
@Slf4j
public class ListToAnalysisTool {

    @Resource
    private ZkPondService zkPondService;
    @Resource
    private ZkFishOperationLogService zkFishOperationLogService;
    @Resource
    private ZkPondFishService zkPondFishService;

    @Resource
    private ZkFishOperationLogMapper zkFishOperationLogMapper;

    @Resource
    private ZkFeedingLogService zkFeedingLogService;

    @Resource
    private ZkPondFishDetailService zkPondFishDetailService;

    @Resource
    private DataSource dataSource;
    @Resource
    private TransactionTemplate transactions;

    /**
     * 根据 死亡记录 从 批次、车间、系统、存塘 几个维度得到汇总结果
     * @param list
     * @return
     */
    public List<ZkFishOperationLogDO> execute(List<ZkPondFishDetailDO> list) {
        List<ZkFishOperationLogDO> res = new ArrayList<>();
        // 1. 按时间维度 分开
        Map<String, List<ZkPondFishDetailDO>> day2list = list.stream()
                .map(ZkPondFishDetailDO::build_createStr)
                .filter(obj -> obj.getCreateStr() != null)
                .collect(Collectors.groupingBy(ZkPondFishDetailDO::getCreateStr));
        // 明细只存系统编号，按池汇总必须保留实际系统 ID，否则新记的死亡在系统筛选下不可见。
        Set<Long> pondIds = list.stream().map(ZkPondFishDetailDO::getPondId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Long> systemIds = new HashMap<>();
        for (ZkPondDO pond : zkPondService.getZkPondList(pondIds)) {
            if (!Boolean.TRUE.equals(pond.getDeleted())) systemIds.put(pond.getId(), pond.getPondSystemId());
        }
        // 2. 执行统计
        for(String dayStr : day2list.keySet()) {
            // 2.1 分析
            List<ZkPondFishDetailDO> tempList = day2list.get(dayStr);
            List<ZkFishOperationLogDO> batchRes = batchAnalysisExecute(dayStr, tempList);
            List<ZkFishOperationLogDO> workshopRes = workshopAnalysisExecute(dayStr, tempList);
            List<ZkFishOperationLogDO> systemRes = systemAnalysisExecute(dayStr, tempList);
            List<ZkFishOperationLogDO> pondRes = pondAnalysisExecute(dayStr, tempList);
            pondRes.forEach(row -> row.setPondSystemId(systemIds.get(row.getPondId())));
            // 2.2 汇总
            res.addAll(batchRes);
            res.addAll(workshopRes);
            res.addAll(systemRes);
            res.addAll(pondRes);
        }
        // 3. 填充 权限信息
        zkFishOperationLogService.fillInfoByList(res);

        return res;
    }

    public List<ZkFishOperationLogDO> batchAnalysisExecute(String dayStr, List<ZkPondFishDetailDO> list) {
        // 1. 批次维度
        List<ZkFishOperationLogDO> res = new ArrayList<>();
        Map<String, List<ZkPondFishDetailDO>> collect = list.stream().filter(obj -> StringUtil.isNotEmptyWith0(obj.getBatchNumber()))
                .collect(Collectors.groupingBy(obj -> obj.getBatchNumber()));
        for(String item : collect.keySet()) {
            List<ZkPondFishDetailDO> tempList = collect.get(item);
            ZkFishOperationLogDO temp = new ZkFishOperationLogDO(item, dayStr);
            for(ZkPondFishDetailDO detail : tempList) {
                temp.add_dayFishNum(detail.getFishNum());
            }
            ZkPondFishDetailDO first = tempList.get(0);
            temp.build_info(first.getProductNo(), first.getFishTypes(), first.getFishSpec(), FishOperationLogTypeEnum.BATCH.getLogType())
                    .setTenantId(first.getTenantId()).setDeptId(first.getDeptId()).setUserId(first.getUserId());
            res.add(temp);
        }

        return res;
    }

    public List<ZkFishOperationLogDO> workshopAnalysisExecute(String dayStr, List<ZkPondFishDetailDO> list) {
        // 1. 车间维度
        List<ZkFishOperationLogDO> res = new ArrayList<>();
        // 2. 时间已经分好，按存塘分组
        Map<Long, List<ZkPondFishDetailDO>> collect = list.stream()
                .filter(obj -> obj.getWorkshopId() != null)
                .collect(Collectors.groupingBy(ZkPondFishDetailDO::getWorkshopId));
        for(Long item : collect.keySet()) {
            // 2.1 构建基础汇总信息对象
            List<ZkPondFishDetailDO> tempList = collect.get(item);
            ZkPondFishDetailDO first = tempList.get(0);
            // Long workshopId, Long pondSystemId, String pondNum, Long pondId, String workshopName, String pondSystemName, String pondName, String logDay, String logType
            ZkFishOperationLogDO temp = new ZkFishOperationLogDO(first.getWorkshopId(), null, null, null, first.getWorkshopName(), null, null, dayStr,
                    FishOperationLogTypeEnum.WORKSHOP.getLogType());
            // 2.2 汇总 死亡数量
            for(ZkPondFishDetailDO detail : tempList) {
                temp.add_dayFishNum(detail.getFishNum());
            }
            temp.build_info(first.getProductNo(), first.getFishTypes(), first.getFishSpec(), FishOperationLogTypeEnum.WORKSHOP.getLogType())
                    .setTenantId(first.getTenantId()).setDeptId(first.getDeptId()).setUserId(first.getUserId());
            res.add(temp);
        }

        return res;
    }

    public List<ZkFishOperationLogDO> systemAnalysisExecute(String dayStr, List<ZkPondFishDetailDO> list) {
        // 1. 系统维度
        List<ZkFishOperationLogDO> res = new ArrayList<>();
        // 2. 时间已经分好，按存塘分组
        Map<String, List<ZkPondFishDetailDO>> collect = list.stream()
                .filter(obj -> StringUtil.isNotEmptyWith0(obj.getPondNum()))
                .collect(Collectors.groupingBy(ZkPondFishDetailDO::getPondNum));
        for(String item : collect.keySet()) {
            // 2.1 构建基础汇总信息对象
            List<ZkPondFishDetailDO> tempList = collect.get(item);
            ZkPondFishDetailDO first = tempList.get(0);
            // Long workshopId, Long pondSystemId, String pondNum, Long pondId, String workshopName, String pondSystemName, String pondName, String logDay, String logType
            ZkFishOperationLogDO temp = new ZkFishOperationLogDO(first.getWorkshopId(), null, first.getPondNum(), null, first.getWorkshopName(), first.getPondSystemName(), null, dayStr,
                    FishOperationLogTypeEnum.SYSTEM.getLogType()).build_pondDetailNum(first.getPondDetailNum());
            // 2.2 汇总 死亡数量
            for(ZkPondFishDetailDO detail : tempList) {
                temp.add_dayFishNum(detail.getFishNum());
            }
            temp.build_info(first.getProductNo(), first.getFishTypes(), first.getFishSpec(), FishOperationLogTypeEnum.SYSTEM.getLogType())
                    .setTenantId(first.getTenantId()).setDeptId(first.getDeptId()).setUserId(first.getUserId());
            res.add(temp);
        }

        return res;
    }

    public List<ZkFishOperationLogDO> pondAnalysisExecute(String dayStr, List<ZkPondFishDetailDO> list) {
        // 1. 存塘维度（按 pondId 分组，避免历史数据 pondDetailNum 为空时漏算进死亡记录）
        List<ZkFishOperationLogDO> res = new ArrayList<>();
        Map<Long, List<ZkPondFishDetailDO>> collect = list.stream()
                .filter(obj -> obj.getPondId() != null)
                .collect(Collectors.groupingBy(ZkPondFishDetailDO::getPondId));
        for(Long pondId : collect.keySet()) {
            // 2.1 构建基础汇总信息对象
            List<ZkPondFishDetailDO> tempList = collect.get(pondId);
            ZkPondFishDetailDO first = tempList.get(0);
            ZkFishOperationLogDO temp = new ZkFishOperationLogDO(first.getWorkshopId(), null, first.getPondNum(), pondId, first.getWorkshopName(), first.getPondSystemName(), first.getPondName(), dayStr,
                    FishOperationLogTypeEnum.POND.getLogType()).build_pondDetailNum(first.getPondDetailNum());
            // 2.2 汇总 死亡数量
            for(ZkPondFishDetailDO detail : tempList) {
                temp.add_dayFishNum(detail.getFishNum());
            }
            temp.build_info(first.getProductNo(), first.getFishTypes(), first.getFishSpec(), FishOperationLogTypeEnum.POND.getLogType())
                    .setBatchNumber(first.getBatchNumber())
                    .setTenantId(first.getTenantId()).setDeptId(first.getDeptId()).setUserId(first.getUserId());
            res.add(temp);
        }

        return res;
    }

    public Integer syncNewData(List<ZkFishOperationLogDO> res) {
        // 今日的密度、成本、投喂和规格不能回写到补算的历史记录。
        if (EasyListUtil.isNotEmpty(res)) {
            String today = LocalDate.now().toString();
            res = res.stream().filter(row -> today.equals(row.getLogDay())).toList();
        }
        if(EasyListUtil.isEmpty(res)) {
            reconcilePondDeathLogs();
            return 0;
        }
        // 1.1 从 zk_pond、zk_specs_log、zk_biology_capital 中获取实际饵料系数、预估饵料系数、累计投喂、当前投喂、当前成本、生物资产
        Set<Long> pondSet = res.stream().map(ZkFishOperationLogDO::getPondId).collect(Collectors.toSet());
        Map<Long, ZkPondDO> pondMap = zkPondService.selectMapByPondIds(pondSet);
        // System.out.println(String.format("syncNewData 1=====================>ZkPondDO:%s", JSON.toJSONString(pondMap)));
        // 1.2. 从 zk_pond_fish 获取 信息
        Map<Long, ZkPondFishDO> fishMap = zkPondFishService.selectMapByPondIdSet(pondSet);
        // System.out.println(String.format("syncNewData 2=====================>ZkPondFishDO:%s", JSON.toJSONString(fishMap)));
        // 1.3 获取鱼苗成本信息
        List<Map<String, Object>> mapList = zkFishOperationLogMapper.staticCost();
        List<ZkFishOperationLogDO> needUpdate = new ArrayList<>();
        for(ZkFishOperationLogDO detail : res) {
            AtomicReference<Boolean> flag = new AtomicReference<>(false);
            // 1.3 存塘 信息 补充
            MapUtils.findAndThen(pondMap, detail.getPondId(), curr -> {
                detail.build_fishDensity(curr.getPondScale(), Long.parseLong(curr.getFishNum()+""), curr.getFishSpec());
                // 主档的 0 代表未录入克重，不能覆盖明细中“种鱼”等文字规格。
                if (curr.getFishSpec() != null && curr.getFishSpec().signum() > 0
                        && missingSpec(detail.getFishSpec())) {
                    detail.setFishSpec(curr.getFishSpec().toPlainString());
                }
                detail.build_other3(curr.getAccumulateFeedCount(), curr.selectRadio(), curr.getBiologyCost()).setPondDetailNum(curr.getPondDetailNum());
                flag.set(true);
            });
            MapUtils.findAndThen(fishMap, detail.getPondId(), fish -> {
                detail.build_pondFish(fish);
                flag.set(true);
            });
            if(!flag.get()) continue;
            needUpdate.add(detail);
        }
        CommonUtil.originList2Targets3(mapList, "pondId", needUpdate, "pondId", (Map<String, Object> o, ZkFishOperationLogDO t) -> {
            t.build_map(o);
        });
        // 2. 更新 使用 sql统计的信息，部分数据因为 反复错误操作 导致 zk_fish_operation_log 统计数据不正确，使用SQL统计更加准确，添加自动修复功能
        useSqlStaticValue(needUpdate);

        // 3. 执行更新
        zkFishOperationLogService.customUpdateBatch(needUpdate);

        // 4. 全量对齐死亡日志(zk_pond_fish_detail add_type='-2')、存塘记录(zk_pond/zk_pond_fish)与死亡记录(zk_fish_operation_log log_type='-2.4')
        reconcilePondDeathLogs();

        return res.size();
    }

    /**
     * 更新 使用 sql统计的信息，部分数据因为 反复错误操作 导致 zk_fish_operation_log 统计数据不正确，使用SQL统计更加准确，添加自动修复功能
     * @param needUpdate 需要更新的 统计值
     */
    public void useSqlStaticValue(List<ZkFishOperationLogDO> needUpdate) {
        if(EasyListUtil.isEmpty(needUpdate)) return;
        // 1. 查询当前的投喂统计(当日、累计)，注意当日投喂仅覆盖 log_day == 当天 的行，避免覆盖历史日期行
        handFeed(needUpdate);
        // 2. 查询 7日死亡统计（不再使用 CURDATE() 的 today_death 覆盖历史 log_day 的 dayFishNum）
        handleDead(needUpdate);
    }

    private void handFeed(List<ZkFishOperationLogDO> needUpdate) {
        try {
            String todayStr = LocalDate.now().toString();
            List<Map<String, Object>> feedMapList = zkFeedingLogService.staticFeedInfo();
            for(Map<String, Object> o : feedMapList) {
                Long pondId = (Long) o.get("pond_id");
                BigDecimal curr_feed_count = (BigDecimal) o.get("curr_feed_count");
                BigDecimal accumulate_feed_count = (BigDecimal) o.get("accumulate_feed_count");
                for(ZkFishOperationLogDO item : needUpdate) {
                    if(!Objects.equals(item.getPondId(), pondId)) continue;
                    item.setAccumulateFeedCount(accumulate_feed_count);
                    if (StringUtils.equals(item.getLogDay(), todayStr)) {
                        item.setCurrFeedCount(curr_feed_count);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("统计投喂自动对齐跳过: {}", e.getMessage());
        }
    }

    private void handleDead(List<ZkFishOperationLogDO> needUpdate) {
        try {
            String todayStr = LocalDate.now().toString();
            List<StaticDeadInfoVo3> deadMapList = zkPondFishDetailService.staticDeadInfo3();
            for(StaticDeadInfoVo3 o : deadMapList) {
                Long pondId = o.getPondId();
                for(ZkFishOperationLogDO curr : needUpdate) {
                    if(!Objects.equals(curr.getPondId(), pondId)) continue;
                    long fish_num = o.getPondFishNum();
                    BigDecimal recentDayMortalityRatePer = EasyBigDecimalUtil.divide(
                            new BigDecimal(o.getSevenDayDeath()),
                            EasyBigDecimalUtil.add(new BigDecimal(o.getSevenDayDeath()), new BigDecimal(fish_num)));
                    curr.setRecentDayMortalityRate(o.getSevenDayDeath())
                            .setRecentDayMortalityRatePer(recentDayMortalityRatePer);
                    // 仅当该行确实是今天(todayStr)时，才写入今日死亡与最新总累计，绝不把 CURDATE() 的 0 覆盖到历史日期行！
                    if (StringUtils.equals(curr.getLogDay(), todayStr)) {
                        BigDecimal day_rate = EasyBigDecimalUtil.divide(
                                new BigDecimal(o.getTodayDeath()),
                                EasyBigDecimalUtil.add(new BigDecimal(o.getTodayDeath()), new BigDecimal(fish_num)));
                        BigDecimal accumulate_rate = EasyBigDecimalUtil.divide(
                                new BigDecimal(o.getTotalDeath()),
                                EasyBigDecimalUtil.add(new BigDecimal(o.getTotalDeath()), new BigDecimal(fish_num)));
                        curr.setDayFishNum(o.getTodayDeath())
                                .setAccumulateFishNum(o.getTotalDeath())
                                .setSurvivalRate(EasyBigDecimalUtil.subtract(new BigDecimal(1), accumulate_rate))
                                .setDayRate(day_rate)
                                .setAccumulateRate(accumulate_rate);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("统计7日死亡率自动对齐跳过: {}", e.getMessage());
        }
    }

    /**
     * 权威对账：保证死亡记录(zk_fish_operation_log -2.4)、死亡日志(zk_pond_fish_detail -2)与存塘记录(zk_pond/zk_pond_fish)逐池逐日严格一致。
     * 使用 JdbcTemplate 绕过当前登录人的部门拦截裁剪，避免因不同角色访问导致统计口径漂移，同时自动补齐历史缺失字段。
     */
    public void reconcilePondDeathLogs() {
        Long tenantId = TenantContextHolder.getTenantId();
        if (tenantId == null) return;
        transactions.executeWithoutResult(status -> reconcileTenantDeathLogs(tenantId));
    }

    private void reconcileTenantDeathLogs(long tenantId) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        // 同一租户的并发刷新须串行补行，否则两次刷新可同时判定同一池日缺失。
        if (jdbc.queryForList("SELECT id FROM system_tenant WHERE id=? FOR UPDATE", Long.class, tenantId).isEmpty()) return;

        // 1. 补齐 zk_pond_fish_detail 中历史缺失的 dept_id / pond_detail_num / pond_name / workshop_name / pond_system_name / pond_num
        jdbc.update(
                "UPDATE zk_pond_fish_detail d " +
                        "INNER JOIN zk_pond p ON p.id = d.pond_id AND p.deleted = b'0' " +
                        "SET d.dept_id = IFNULL(d.dept_id, p.dept_id), " +
                        "    d.tenant_id = IFNULL(d.tenant_id, p.tenant_id), " +
                        "    d.pond_detail_num = IF(d.pond_detail_num IS NULL OR d.pond_detail_num = '', p.pond_detail_num, d.pond_detail_num), " +
                        "    d.pond_name = IF(d.pond_name IS NULL OR d.pond_name = '', p.pond_name, d.pond_name), " +
                        "    d.pond_num = IF(d.pond_num IS NULL OR d.pond_num = '', p.pond_num, d.pond_num), " +
                        "    d.pond_system_name = IF(d.pond_system_name IS NULL OR d.pond_system_name = '', p.pond_system_name, d.pond_system_name), " +
                        "    d.workshop_id = IFNULL(d.workshop_id, p.workshop_id), " +
                        "    d.workshop_name = IF(d.workshop_name IS NULL OR d.workshop_name = '', p.workshop_name, d.workshop_name), " +
                        "    d.batch_number = IF(d.batch_number IS NULL OR d.batch_number = '', p.batch_number, d.batch_number) " +
                        "WHERE p.tenant_id=? AND (d.tenant_id=p.tenant_id OR d.tenant_id IS NULL) AND d.deleted = b'0' AND (d.tenant_id IS NULL OR d.dept_id IS NULL OR d.pond_detail_num IS NULL OR d.pond_detail_num = '')", tenantId
        );

        // 2. 对齐 zk_pond_fish.dead_fish_num 与死亡日志真实累计死亡量（注意不篡改已人工修正的当前存塘鱼数 fish_num）
        jdbc.update(
                "UPDATE zk_pond_fish pf " +
                        "LEFT JOIN (" +
                        "    SELECT pond_id, SUM(fish_num) AS real_dead " +
                        "    FROM zk_pond_fish_detail " +
                        "    WHERE tenant_id=? AND deleted = b'0' AND add_type = '-2' AND pond_id IS NOT NULL " +
                        "    GROUP BY pond_id" +
                        ") dt ON dt.pond_id = pf.pond_id " +
                        "SET pf.dead_fish_num = IFNULL(dt.real_dead, 0) " +
                        "WHERE pf.tenant_id=? AND pf.deleted = b'0' AND pf.pond_id IS NOT NULL " +
                        "  AND IFNULL(pf.dead_fish_num, -1) <> IFNULL(dt.real_dead, 0)", tenantId, tenantId
        );

        // 3. 清理同池同日同类型(-2.4)重复生成的死亡记录，保留最新一条
        jdbc.update(
                "UPDATE zk_fish_operation_log a " +
                        "INNER JOIN (" +
                        "    SELECT pond_id, log_day, MAX(id) AS keep_id " +
                        "    FROM zk_fish_operation_log " +
                        "    WHERE tenant_id=? AND deleted = b'0' AND log_type = '-2.4' AND pond_id IS NOT NULL AND log_day IS NOT NULL " +
                        "    GROUP BY pond_id, log_day HAVING COUNT(*) > 1" +
                        ") dup ON a.pond_id = dup.pond_id AND a.log_day = dup.log_day AND a.id < dup.keep_id " +
                        "SET a.deleted = b'1' " +
                        "WHERE a.tenant_id=? AND a.deleted = b'0' AND a.log_type = '-2.4'", tenantId, tenantId
        );

        // 4. 加载全部未删除鱼池与存塘统计
        List<Map<String, Object>> pondRows = jdbc.queryForList(
                "SELECT p.id AS pond_id, p.workshop_id, p.workshop_name, p.pond_system_id, p.pond_system_name, " +
                        "p.pond_num, p.pond_name, p.pond_detail_num, IFNULL(p.fish_num, 0) AS curr_pond_fish_num, " +
                        "p.fish_spec, p.batch_number, p.user_id, p.dept_id, p.tenant_id, " +
                        "IFNULL(pf.push_fish_num, 0) AS pf_push_num, pf.batch_number AS pf_batch, pf.fish_types AS pf_fish_types " +
                        "FROM zk_pond p " +
                        "LEFT JOIN zk_pond_fish pf ON pf.pond_id = p.id AND pf.tenant_id=p.tenant_id AND pf.deleted = b'0' " +
                        "WHERE p.tenant_id=? AND p.deleted = b'0'", tenantId
        );
        if (pondRows.isEmpty()) return;
        Map<Long, Map<String, Object>> pondInfoMap = new HashMap<>();
        for (Map<String, Object> r : pondRows) {
            pondInfoMap.put(((Number) r.get("pond_id")).longValue(), r);
        }

        // 5. 加载每日各类明细变动：用于推算历史某日结束时的批次存量 + 每日真实死亡量
        // 含补苗盘点调增(2)/盘点调减(-4)，否则明细外变动无法对上真实「当日存鱼量」
        List<Map<String, Object>> dailyMovements = jdbc.queryForList(
                "SELECT pond_id, DATE_FORMAT(create_time, '%Y-%m-%d') AS d_day, " +
                        "SUM(CASE WHEN add_type = '-2' THEN IFNULL(fish_num, 0) ELSE 0 END) AS dead_num, " +
                        "SUM(CASE WHEN add_type = '1' THEN IFNULL(fish_num, 0) ELSE 0 END) AS push_num, " +
                        "SUM(CASE WHEN add_type = '2' THEN IFNULL(fish_num, 0) ELSE 0 END) AS adjust_up_num, " +
                        "SUM(CASE WHEN add_type = '-1' THEN IFNULL(fish_num, 0) ELSE 0 END) AS sale_num, " +
                        "SUM(CASE WHEN add_type = '-4' THEN IFNULL(fish_num, 0) ELSE 0 END) AS adjust_down_num, " +
                        "SUM(CASE WHEN add_type = '-3' AND (target_pond_id IS NULL OR target_pond_id <> pond_id) THEN IFNULL(fish_num, 0) ELSE 0 END) AS split_out_num, " +
                        "MAX(CASE WHEN add_type = '-2' THEN fish_spec ELSE NULL END) AS dead_spec, " +
                        "MAX(CASE WHEN add_type = '-2' THEN fish_types ELSE NULL END) AS dead_types, " +
                        "MAX(CASE WHEN add_type = '-2' THEN product_no ELSE NULL END) AS dead_product_no, " +
                        "MAX(CASE WHEN add_type = '-2' THEN batch_number ELSE NULL END) AS dead_batch, " +
                        "CASE WHEN COUNT(DISTINCT batch_number) = 1 AND COUNT(batch_number) = COUNT(*) THEN MAX(batch_number) END AS single_batch, " +
                        "CASE WHEN COUNT(DISTINCT fish_types) = 1 THEN MAX(fish_types) END AS single_types, " +
                        "CASE WHEN COUNT(DISTINCT fish_spec) = 1 THEN MAX(fish_spec) END AS single_spec, " +
                        "CASE WHEN COUNT(DISTINCT curr_fish_num) = 1 THEN MAX(curr_fish_num) END AS single_stock, " +
                        "MAX(CASE WHEN add_type = '-2' THEN inventory_fish_num ELSE NULL END) AS inventory_num " +
                        "FROM zk_pond_fish_detail " +
                        "WHERE tenant_id=? AND deleted = b'0' AND pond_id IS NOT NULL AND create_time IS NOT NULL " +
                        "GROUP BY pond_id, DATE_FORMAT(create_time, '%Y-%m-%d')", tenantId
        );

        // 分池转入
        List<Map<String, Object>> splitInRows = jdbc.queryForList(
                "SELECT target_pond_id AS pond_id, DATE_FORMAT(create_time, '%Y-%m-%d') AS d_day, " +
                        "SUM(IFNULL(fish_num, 0)) AS split_in_num " +
                        "FROM zk_pond_fish_detail " +
                        "WHERE tenant_id=? AND deleted = b'0' AND add_type = '-3' AND target_pond_id IS NOT NULL " +
                        "  AND (pond_id IS NULL OR target_pond_id <> pond_id) AND create_time IS NOT NULL " +
                        "GROUP BY target_pond_id, DATE_FORMAT(create_time, '%Y-%m-%d')", tenantId
        );

        // pondId -> TreeMap<day, long[]{dead, netDelta}>
        Map<Long, TreeMap<String, long[]>> pondDayDelta = new HashMap<>();
        Map<Long, TreeMap<String, Long>> stockingByDay = new HashMap<>();
        Map<String, Map<String, Object>> deathMetaByPondDay = new HashMap<>();
        Map<String, Map<String, Object>> movementByPondDay = new HashMap<>();
        // 权威盘点：pondId_day -> 当日盘点存鱼量（操作前）
        Map<String, Long> inventoryByPondDay = new HashMap<>();

        for (Map<String, Object> m : dailyMovements) {
            Long pid = ((Number) m.get("pond_id")).longValue();
            String day = Objects.toString(m.get("d_day"), "");
            if (day.isEmpty()) continue;
            long dead = toLongVal(m.get("dead_num"));
            long push = toLongVal(m.get("push_num"));
            long adjustUp = toLongVal(m.get("adjust_up_num"));
            long sale = toLongVal(m.get("sale_num"));
            long adjustDown = toLongVal(m.get("adjust_down_num"));
            long splitOut = toLongVal(m.get("split_out_num"));
            long inventory = toLongVal(m.get("inventory_num"));
            if (push > 0) {
                stockingByDay.computeIfAbsent(pid, k -> new TreeMap<>()).merge(day, push, Long::sum);
            }
            if (inventory > 0) {
                inventoryByPondDay.put(pid + "_" + day, inventory);
            }
            long[] arr = pondDayDelta.computeIfAbsent(pid, k -> new TreeMap<>())
                    .computeIfAbsent(day, k -> new long[]{0L, 0L});
            arr[0] += dead;
            arr[1] += (push + adjustUp - dead - sale - adjustDown - splitOut);
            movementByPondDay.put(pid + "_" + day, m);
            if (dead > 0) {
                deathMetaByPondDay.put(pid + "_" + day, m);
            }
        }
        for (Map<String, Object> s : splitInRows) {
            Long pid = ((Number) s.get("pond_id")).longValue();
            String day = Objects.toString(s.get("d_day"), "");
            if (day.isEmpty()) continue;
            long splitIn = toLongVal(s.get("split_in_num"));
            long[] arr = pondDayDelta.computeIfAbsent(pid, k -> new TreeMap<>())
                    .computeIfAbsent(day, k -> new long[]{0L, 0L});
            arr[1] += splitIn;
            // 分池转入后，原池最后一条明细已不能单独证明新存量的归属。
            if (splitIn > 0) movementByPondDay.remove(pid + "_" + day);
        }

        // 6. 查询现有全部 -2.4 死亡记录
        List<Map<String, Object>> existingLogs = jdbc.queryForList(
                "SELECT id, pond_id, log_day, day_fish_num, accumulate_fish_num, push_fish_num, curr_fish_num, " +
                        "batch_number, pond_system_id, pond_detail_num, fish_types, fish_spec, dept_id " +
                        "FROM zk_fish_operation_log " +
                        "WHERE tenant_id=? AND deleted = b'0' AND log_type = '-2.4' AND pond_id IS NOT NULL AND log_day IS NOT NULL", tenantId
        );
        Set<String> existingPondDays = new HashSet<>();
        for (Map<String, Object> row : existingLogs) {
            existingPondDays.add(row.get("pond_id") + "_" + row.get("log_day"));
        }

        // 7. 若死亡日志中某池某日有死亡记录，但死亡记录表缺失该池该日行，自动补齐插入！
        List<Object[]> toInsert = new ArrayList<>();
        for (Map.Entry<String, Map<String, Object>> entry : deathMetaByPondDay.entrySet()) {
            if (existingPondDays.contains(entry.getKey())) continue;
            Map<String, Object> meta = entry.getValue();
            Long pid = ((Number) meta.get("pond_id")).longValue();
            String day = Objects.toString(meta.get("d_day"), "");
            Map<String, Object> pInfo = pondInfoMap.get(pid);
            if (pInfo == null) continue;

            long dayDead = toLongVal(meta.get("dead_num"));
            long cumDead = sumDeadUpTo(pondDayDelta.get(pid), day);
            long pushNum = resolvePushNum(pInfo, stockingByDay.get(pid), day);
            long currStock = resolveStockAtEndOfDay(pInfo, pondDayDelta.get(pid), day,
                    inventoryByPondDay.get(pid + "_" + day), dayDead);
            BigDecimal[] rates = calcRates(dayDead, cumDead, currStock);

            String batchNo = firstNonBlank(
                    Objects.toString(meta.get("dead_batch"), null),
                    Objects.toString(pInfo.get("batch_number"), null),
                    Objects.toString(pInfo.get("pf_batch"), null));
            String fishTypes = firstNonBlank(
                    Objects.toString(meta.get("dead_types"), null),
                    Objects.toString(pInfo.get("pf_fish_types"), null));
            String fishSpec = firstNonBlank(
                    Objects.toString(meta.get("dead_spec"), null),
                    Objects.toString(pInfo.get("fish_spec"), null),
                    "0");
            fishSpec = fishSpec.replace("g/尾", "");

            toInsert.add(new Object[]{
                    batchNo,
                    pInfo.get("workshop_id"),
                    pInfo.get("pond_system_id"),
                    pInfo.get("pond_num"),
                    pid,
                    pInfo.get("pond_detail_num"),
                    pInfo.get("workshop_name"),
                    pInfo.get("pond_system_name"),
                    pInfo.get("pond_name"),
                    day,
                    meta.get("dead_product_no"),
                    fishTypes,
                    fishSpec,
                    dayDead,
                    cumDead,
                    pushNum,
                    currStock,
                    rates[0],
                    rates[1],
                    rates[2],
                    "-2.4",
                    pInfo.get("user_id"),
                    pInfo.get("dept_id"),
                    tenantId
            });
        }

        if (!toInsert.isEmpty()) {
            jdbc.batchUpdate(
                    "INSERT INTO zk_fish_operation_log (" +
                            "batch_number, workshop_id, pond_system_id, pond_num, pond_id, pond_detail_num, " +
                            "workshop_name, pond_system_name, pond_name, log_day, product_no, fish_types, fish_spec, " +
                            "day_fish_num, accumulate_fish_num, push_fish_num, curr_fish_num, " +
                            "day_rate, accumulate_rate, survival_rate, log_type, user_id, dept_id, tenant_id, " +
                            "new_day_fish_num, new_accumulate_fish_num, new_push_fish_num, creator, updater" +
                            ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?, 0, 0, 0, '1', '1')",
                    toInsert
            );
            log.info("【死亡记录对账】补齐缺失的按日死亡记录 {} 条", toInsert.size());
        }

        // 8. 校验并修正现有全部 -2.4 行的当日死亡量、截至当日累计死亡量、投放数量、当日存量、批次与部门信息
        List<Object[]> toUpdate = new ArrayList<>();
        for (Map<String, Object> row : existingLogs) {
            Long id = ((Number) row.get("id")).longValue();
            Long pid = ((Number) row.get("pond_id")).longValue();
            String day = Objects.toString(row.get("log_day"), "");
            Map<String, Object> pInfo = pondInfoMap.get(pid);
            if (pInfo == null) continue;

            TreeMap<String, long[]> tm = pondDayDelta.get(pid);
            long expectedDayDead = (tm != null && tm.containsKey(day)) ? tm.get(day)[0] : 0L;
            long expectedCumDead = sumDeadUpTo(tm, day);
            long expectedPush = resolvePushNum(pInfo, stockingByDay.get(pid), day);
            long expectedCurr = resolveStockAtEndOfDay(pInfo, tm, day,
                    inventoryByPondDay.get(pid + "_" + day), expectedDayDead);

            String curBatch = Objects.toString(row.get("batch_number"), null);
            String curFishTypes = Objects.toString(row.get("fish_types"), null);
            String curSpec = Objects.toString(row.get("fish_spec"), null);
            String lastDay = tm == null ? null : tm.floorKey(day);
            Map<String, Object> movement = lastDay == null ? null : movementByPondDay.get(pid + "_" + lastDay);
            PondMetadata metadata = resolveMetadata(row, pInfo, movement, expectedCurr);
            Object curSystemId = row.get("pond_system_id");
            Object expectedSystemId = curSystemId != null ? curSystemId : pInfo.get("pond_system_id");
            String curDetailNum = Objects.toString(row.get("pond_detail_num"), null);
            String expectedDetailNum = firstNonBlank(curDetailNum, Objects.toString(pInfo.get("pond_detail_num"), null));
            Object curDeptId = row.get("dept_id");
            Object expectedDeptId = curDeptId != null ? curDeptId : pInfo.get("dept_id");

            boolean changed = toLongVal(row.get("day_fish_num")) != expectedDayDead
                    || toLongVal(row.get("accumulate_fish_num")) != expectedCumDead
                    || toLongVal(row.get("push_fish_num")) != expectedPush
                    || toLongVal(row.get("curr_fish_num")) != expectedCurr
                    || !Objects.equals(curBatch, metadata.batch())
                    || !Objects.equals(curSystemId, expectedSystemId)
                    || !Objects.equals(curDetailNum, expectedDetailNum)
                    || !Objects.equals(curFishTypes, metadata.types())
                    || !Objects.equals(curSpec, metadata.spec())
                    || !Objects.equals(curDeptId, expectedDeptId);

            if (changed) {
                BigDecimal[] rates = calcRates(expectedDayDead, expectedCumDead, expectedCurr);
                toUpdate.add(new Object[]{
                        expectedDayDead,
                        expectedCumDead,
                        expectedPush,
                        expectedCurr,
                        rates[0],
                        rates[1],
                        rates[2],
                        metadata.batch(),
                        expectedSystemId,
                        expectedDetailNum,
                        metadata.types(),
                        metadata.spec(),
                        expectedDeptId,
                        id, tenantId
                });
            }
        }

        if (!toUpdate.isEmpty()) {
            jdbc.batchUpdate(
                    "UPDATE zk_fish_operation_log " +
                            "SET day_fish_num = ?, accumulate_fish_num = ?, push_fish_num = ?, curr_fish_num = ?, " +
                            "    day_rate = ?, accumulate_rate = ?, survival_rate = ?, " +
                            "    batch_number = ?, pond_system_id = ?, pond_detail_num = ?, fish_types = ?, fish_spec = ?, dept_id = ? " +
                            "WHERE id = ? AND tenant_id = ? AND deleted = b'0'",
                    toUpdate
            );
            log.info("【死亡记录对账】自动校准历史不一致死亡记录 {} 条", toUpdate.size());
        }
    }

    record PondMetadata(String batch, String types, String spec) {}

    private static boolean missingSpec(String spec) {
        return firstNonBlank(spec) == null || spec.trim().matches("0+(\\.0+)?");
    }

    // 只在同池截至记录日的最后一次变动能对应日终存量时补缺，绝不按批次跨池取规格。
    static PondMetadata resolveMetadata(Map<String, Object> row, Map<String, Object> pond,
                                        Map<String, Object> movement, long stock) {
        String batch = firstNonBlank(Objects.toString(row.get("batch_number"), null),
                Objects.toString(pond.get("batch_number"), null), Objects.toString(pond.get("pf_batch"), null));
        String types = firstNonBlank(Objects.toString(row.get("fish_types"), null),
                Objects.toString(pond.get("pf_fish_types"), null));
        String spec = Objects.toString(row.get("fish_spec"), null);
        // 同日投放、补苗再死亡会产生多个操作后存量，但当日唯一规格仍可直接采用。
        boolean sameDayDeath = movement != null && toLongVal(movement.get("dead_num")) > 0
                && Objects.equals(row.get("log_day"), movement.get("d_day"));
        if (stock > 0 && movement != null && (sameDayDeath || stock == toLongVal(movement.get("single_stock")))) {
            String detailBatch = firstNonBlank(Objects.toString(movement.get("single_batch"), null));
            String detailTypes = firstNonBlank(Objects.toString(movement.get("single_types"), null));
            // 只知文字规格（如“种鱼”）时，允许保留该事实，不能由此推算采购批次或品种。
            if (batch == null && types == null && detailBatch == null && detailTypes == null) {
                String detailSpec = firstNonBlank(Objects.toString(movement.get("single_spec"), null));
                if (missingSpec(spec) && detailSpec != null && !StringUtils.containsAny(detailSpec, "0123456789")) {
                    spec = detailSpec;
                }
            } else if (detailBatch != null && !detailBatch.contains(",") && !detailBatch.contains("，")
                    && (batch == null || batch.equals(detailBatch))
                    && (types == null || types.equals(detailTypes))) {
                batch = detailBatch;
                types = detailTypes;
                if (missingSpec(spec)) {
                    String detailSpec = firstNonBlank(Objects.toString(movement.get("single_spec"), null));
                    if (detailSpec != null) spec = detailSpec.replace("g/尾", "").trim();
                }
            }
        }
        return new PondMetadata(batch, types, spec);
    }

    private static long toLongVal(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        try {
            return v == null ? 0L : Long.parseLong(v.toString().trim());
        } catch (Exception e) {
            return 0L;
        }
    }

    private static long sumDeadUpTo(TreeMap<String, long[]> tm, String day) {
        if (tm == null || day == null) return 0L;
        long sum = 0L;
        for (Map.Entry<String, long[]> e : tm.headMap(day, true).entrySet()) {
            sum += e.getValue()[0];
        }
        return sum;
    }

    // 可完整追溯时，历史记录只累计截至该日的投放。旧池缺少投放流水时保留存塘口径。
    static long resolvePushNum(Map<String, Object> pInfo, TreeMap<String, Long> stocking, String day) {
        long pfPush = toLongVal(pInfo.get("pf_push_num"));
        if (stocking == null || stocking.isEmpty()) return Math.max(0L, pfPush);
        long total = stocking.values().stream().mapToLong(Long::longValue).sum();
        if (pfPush > 0 && total != pfPush) return pfPush;
        return stocking.headMap(day, true).values().stream().mapToLong(Long::longValue).sum();
    }

    /**
     * 当日结束后存量。
     * 优先用盘点存鱼量：curr = inventory - dayDead（真实「当日存鱼量」含明细外变动，不能只靠累减）。
     * 否则按明细净变动正向累计（含补苗调增/盘点调减）。
     */
    private static long resolveStockAtEndOfDay(Map<String, Object> pInfo, TreeMap<String, long[]> tm, String day,
                                              Long inventoryFishNum, long dayDead) {
        if (inventoryFishNum != null && inventoryFishNum > 0) {
            return Math.max(0L, inventoryFishNum - Math.max(0L, dayDead));
        }
        if (tm != null && day != null && !tm.isEmpty()) {
            long forward = 0L;
            for (Map.Entry<String, long[]> e : tm.headMap(day, true).entrySet()) {
                forward += e.getValue()[1];
            }
            if (forward > 0) {
                return forward;
            }
            long pushFallback = toLongVal(pInfo.get("pf_push_num"));
            if (pushFallback > 0) {
                return Math.max(0L, pushFallback - sumDeadUpTo(tm, day));
            }
        }
        return Math.max(0L, toLongVal(pInfo.get("curr_pond_fish_num")));
    }

    private static BigDecimal[] calcRates(long dayDead, long cumDead, long currStock) {
        BigDecimal dayDenom = new BigDecimal(dayDead + currStock);
        BigDecimal cumDenom = new BigDecimal(cumDead + currStock);
        BigDecimal dayRate = dayDenom.compareTo(BigDecimal.ZERO) > 0
                ? EasyBigDecimalUtil.divide(new BigDecimal(dayDead), dayDenom)
                : BigDecimal.ZERO;
        BigDecimal accRate = cumDenom.compareTo(BigDecimal.ZERO) > 0
                ? EasyBigDecimalUtil.divide(new BigDecimal(cumDead), cumDenom)
                : BigDecimal.ZERO;
        BigDecimal survRate = EasyBigDecimalUtil.subtract(BigDecimal.ONE, accRate);
        return new BigDecimal[]{dayRate, accRate, survRate};
    }

    private static String firstNonBlank(String... vals) {
        if (vals == null) return null;
        for (String v : vals) {
            if (v != null && !v.trim().isEmpty() && !"null".equalsIgnoreCase(v.trim())) {
                return v.trim();
            }
        }
        return null;
    }

}
