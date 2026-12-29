package cn.iocoder.yudao.module.fish.dal.mysql.daping;

import cn.iocoder.yudao.module.fish.controller.admin.daping.to.*;
import cn.iocoder.yudao.module.fish.utils.DeptSqlFragments;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkfishoperationlog.ZkFishOperationLogDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfishdetail.ZkPondFishDetailDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseInItemDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Set;

@Mapper
public interface DaPingMapper {

    /**
     * 生物资产按品种汇总：与生物资产评估页 dashboard 同口径——
     * 重量用快照行 zpft.fish_spec（非鱼池主档 zp.fish_spec），单价取字典 remark（缺省 50）。
     */
    @Select("<script>SELECT " +
            "    t1.fish_type AS fishType, " +
            "    COALESCE(sdd.`label`, CAST(t1.fish_type AS CHAR)) AS fishName, " +
            "    SUM(t1.row_worth) AS worth " +
            "FROM ( " +
            "    SELECT " +
            "        zpft.fish_type, " +
            "        (COALESCE(zpft.fish_num, 0) * COALESCE( " +
            "            CAST(NULLIF(REPLACE(REPLACE(REPLACE(IFNULL(zpft.fish_spec,''), 'g/尾', ''), 'g', ''), ' ', ''), '') AS DECIMAL(20,4)), " +
            "            0) / 1000 " +
            "         * COALESCE(CAST(sdd.remark AS DECIMAL(10,2)), 50)) AS row_worth " +
            "    FROM zk_pond_fish_type zpft " +
            "    INNER JOIN zk_pond zp ON zp.id = zpft.pond_id AND zp.deleted = b'0' " +
            "    LEFT JOIN system_dict_data sdd ON CONVERT(sdd.value USING utf8mb4) = CONVERT(zpft.fish_type USING utf8mb4) " +
            "        AND sdd.dict_type = 'zk_pond_fish_types' AND sdd.deleted = b'0' " +
            "    WHERE zpft.deleted = b'0' " +
            DeptSqlFragments.AND_ZP_DEPT_ID_IN +
            DeptSqlFragments.AND_ZP_WORKSHOP_ID +
            "      AND ( " +
            "        (zpft.static_year = YEAR(NOW()) AND zpft.static_month = MONTH(NOW()) AND zpft.static_day = DAY(NOW())) " +
            "        OR ( " +
            "          NOT EXISTS ( " +
            "            SELECT 1 FROM zk_pond_fish_type t " +
            "            WHERE t.deleted = b'0' " +
            "              AND t.static_year = YEAR(NOW()) " +
            "              AND t.static_month = MONTH(NOW()) " +
            "              AND t.static_day = DAY(NOW()) " +
            "          ) " +
            "          AND (zpft.static_year, zpft.static_month, zpft.static_day) = ( " +
            "            SELECT static_year, static_month, static_day " +
            "            FROM zk_pond_fish_type " +
            "            WHERE deleted = b'0' AND static_year &gt;= 2000 " +
            "            ORDER BY static_year DESC, static_month DESC, static_day DESC " +
            "            LIMIT 1 " +
            "          ) " +
            "        ) " +
            "      ) " +
            ") t1 " +
            "LEFT JOIN system_dict_data sdd ON CONVERT(sdd.value USING utf8mb4) = CONVERT(t1.fish_type USING utf8mb4) " +
            "    AND sdd.dict_type = 'zk_pond_fish_types' AND sdd.deleted = b'0' " +
            "GROUP BY t1.fish_type, sdd.label " +
            "ORDER BY worth DESC</script>")
    List<BiologicalAssetWorthVO> selectBiologicalAssetWorthList(@Param("deptIds") List<Long> deptIds,
                                                                @Param("workshopId") Long workshopId);

    @Select("<script>SELECT " +
            "    zph.pond_id AS pondId, " +
            "    CONCAT(zp.workshop_name, '-', zp.pond_system_name, '-', zp.pond_name) AS pondName, " +
            "    CASE " +
            "        WHEN zph.number_of_exceptions = 0 THEN '健康' " +
            "        WHEN zph.number_of_exceptions &gt; 0 THEN '不健康' " +
            "    END AS healthStatus " +
            "FROM zk_pond_health zph " +
            "LEFT JOIN zk_pond zp ON zp.id = zph.pond_id " +
            "WHERE zph.id IN ( " +
            "    SELECT MAX(id) FROM zk_pond_health GROUP BY pond_id " +
            ") AND zp.id IS NOT NULL " +
            DeptSqlFragments.AND_ZP_DEPT_ID_IN +
            DeptSqlFragments.AND_ZP_WORKSHOP_ID +
            "</script>")
    List<PondHealthStatusVO> selectPondHealthStatusList(@Param("deptIds") List<Long> deptIds,
                                                        @Param("workshopId") Long workshopId);

    /**
     * 死亡率：分母用累计放苗量（add_type=1），排除软删除死亡/鱼池；
     * 今日死亡率同样除以放苗量，不用当前存塘尾数。
     */
    @Select("<script>SELECT " +
            "    t1.dayDead, " +
            "    CASE WHEN t2.fishSum IS NULL OR t2.fishSum = 0 THEN 0 ELSE t1.dayDead / t2.fishSum END AS dayDeadPer, " +
            "    t1.sumDead, " +
            "    CASE WHEN t2.fishSum IS NULL OR t2.fishSum = 0 THEN 0 ELSE t1.sumDead / t2.fishSum END AS sumDeadPer, " +
            "    t2.fishSum " +
            "FROM ( " +
            "    SELECT " +
            "        (SELECT 1) AS id, " +
            "        COALESCE(SUM(CASE WHEN DATE(zpfd.create_time) = CURDATE() THEN zpfd.fish_num ELSE 0 END), 0) AS dayDead, " +
            "        COALESCE(SUM(zpfd.fish_num), 0) AS sumDead " +
            "    FROM zk_pond_fish_detail zpfd " +
            "    INNER JOIN zk_pond zp ON zp.id = zpfd.pond_id AND zp.deleted = b'0' " +
            "    WHERE zpfd.add_type = '-2' AND zpfd.deleted = b'0' " +
            "      AND zpfd.pond_id IS NOT NULL AND zpfd.pond_id &gt; 0 " +
            DeptSqlFragments.AND_ZP_DEPT_ID_IN +
            DeptSqlFragments.AND_ZP_WORKSHOP_ID +
            ") t1 " +
            "LEFT JOIN ( " +
            "    SELECT (SELECT 1) AS id, COALESCE(SUM(zpfd.fish_num), 0) AS fishSum " +
            "    FROM zk_pond_fish_detail zpfd " +
            "    INNER JOIN zk_pond zp ON zp.id = zpfd.pond_id AND zp.deleted = b'0' " +
            "    WHERE zpfd.add_type = '1' AND zpfd.deleted = b'0' " +
            "      AND zpfd.pond_id IS NOT NULL AND zpfd.pond_id &gt; 0 " +
            DeptSqlFragments.AND_ZP_DEPT_ID_IN +
            DeptSqlFragments.AND_ZP_WORKSHOP_ID +
            ") t2 ON t1.id = t2.id " +
            "LIMIT 1</script>")
    MortalityStatsVO selectMortalityStats(@Param("deptIds") List<Long> deptIds,
                                          @Param("workshopId") Long workshopId);

    /**
     * 精准投喂概览：今日投喂量只统计真正的「今天」，
     * 不再回退到最近有投喂的历史日（否则首页 79kg、详情页今日 0 不一致）。
     */
    @Select("<script>SELECT " +
            "    totalWeight, " +
            "    dayFeedCount, " +
            "    CASE WHEN totalWeight IS NULL OR totalWeight = 0 THEN 0 ELSE dayFeedCount / totalWeight END AS feedRate " +
            "FROM ( " +
            "    SELECT ( " +
            "        SELECT COALESCE(SUM(total_weight), 0) FROM zk_pond WHERE deleted = b'0' " +
            DeptSqlFragments.AND_DEPT_ID_IN +
            DeptSqlFragments.AND_WORKSHOP_ID +
            "    ) AS totalWeight, ( " +
            "        SELECT COALESCE(SUM(fl.feed_count), 0) FROM zk_feeding_log fl " +
            "        INNER JOIN zk_pond zp ON zp.id = fl.pond_id AND zp.deleted = b'0' " +
            "        WHERE fl.deleted = b'0' " +
            "          AND fl.feed_time &gt;= CURDATE() AND fl.feed_time &lt; CURDATE() + INTERVAL 1 DAY " +
            DeptSqlFragments.AND_ZP_DEPT_ID_IN +
            DeptSqlFragments.AND_ZP_WORKSHOP_ID +
            "    ) AS dayFeedCount " +
            ") t1</script>")
    PrecisionFeedingVO selectPrecisionFeeding(@Param("deptIds") List<Long> deptIds,
                                              @Param("workshopId") Long workshopId);

    /**
     * 生长曲线：真实打样且关联未删除鱼池；排除 SEED 与孤儿池（池不存在/已删）。
     */
    @Select("<script>SELECT " +
            "    g.static_day AS staticDay, " +
            "    SUM(g.fish_gain_count) AS fishGainCount " +
            "FROM zk_pond_gain_log g " +
            "INNER JOIN zk_pond zp ON zp.id = g.pond_id AND zp.deleted = b'0' " +
            "WHERE g.deleted = b'0' " +
            "  AND g.pond_id IS NOT NULL AND g.pond_id &gt; 0 " +
            "  AND (g.batch_number IS NULL OR g.batch_number NOT LIKE 'SEED%') " +
            "  AND (g.creator IS NULL OR g.creator &lt;&gt; 'seed') " +
            DeptSqlFragments.AND_ZP_DEPT_ID_IN +
            DeptSqlFragments.AND_ZP_WORKSHOP_ID +
            " GROUP BY g.static_day " +
            "ORDER BY g.static_day ASC</script>")
    List<GrowthCurveItemVO> selectGrowthCurveList(@Param("deptIds") List<Long> deptIds,
                                                  @Param("workshopId") Long workshopId);

    /**
     * 无有效打样时的演示曲线（SEED），仅作总览占位，前端需标注「演示」。
     */
    @Select("SELECT " +
            "    g.static_day AS staticDay, " +
            "    SUM(g.fish_gain_count) AS fishGainCount " +
            "FROM zk_pond_gain_log g " +
            "WHERE g.deleted = b'0' " +
            "  AND (g.batch_number LIKE 'SEED%' OR g.creator = 'seed') " +
            "GROUP BY g.static_day " +
            "ORDER BY g.static_day ASC")
    List<GrowthCurveItemVO> selectGrowthCurveDemoList();

    /**
     * 饲料系数相关：
     * - 累计饲料：未删除投喂 ∧ 有效鱼池；
     * - 入池体重：有效鱼池正尾数批次；
     * - 净增重/FCR：按池(结束重量－入池重量)，排除规格倒挂池
     *   （当前规格 &lt; 入池规格×0.2，如 353）以及零/负增重池（总重≤入池重），
     *   不把负数抹成 0；上述池的投喂也不进入 FCR。
     */
    @Select("<script>SELECT " +
            "    t_feed.feedCount AS feedCount, " +
            "    t_fcr_feed.fcrFeedCount AS fcrFeedCount, " +
            "    t1.accumulated_weight_gain AS accumulatedWeightGain, " +
            "    t2.sumDead, " +
            "    t3.initFishWeight, " +
            "    t1.anomalyPondCount AS anomalyPondCount, " +
            "    CASE WHEN t1.anomalyPondCount &gt; 0 " +
            "         THEN CONCAT('已排除', t1.anomalyPondCount, " +
            "              '个规格倒挂或零增重鱼池后计算净增重/FCR（倒挂如2号池353：入池300g/当前5g；零增重池投喂不计入FCR）') " +
            "         WHEN t1.accumulated_weight_gain IS NULL " +
            "         THEN '有效鱼池净增重≤0，暂无可信FCR' " +
            "         ELSE NULL END AS dataNote " +
            "FROM ( " +
            "    SELECT (SELECT 1) AS id, " +
            "        CASE WHEN SUM(CASE WHEN ex.is_excluded = 0 " +
            "                           THEN COALESCE(ex.gain_kg, 0) ELSE 0 END) &gt; 0 " +
            "             THEN SUM(CASE WHEN ex.is_excluded = 0 " +
            "                           THEN COALESCE(ex.gain_kg, 0) ELSE 0 END) " +
            "             ELSE NULL END AS accumulated_weight_gain, " +
            "        SUM(CASE WHEN ex.is_excluded = 1 THEN 1 ELSE 0 END) AS anomalyPondCount " +
            "    FROM ( " +
            "        SELECT zp.id AS pond_id, " +
            "            COALESCE(zp.total_weight, 0) - COALESCE(i.init_kg, 0) AS gain_kg, " +
            "            CASE WHEN i.is_spec_anomaly = 1 " +
            "                  OR COALESCE(zp.total_weight, 0) - COALESCE(i.init_kg, 0) &lt;= 0 " +
            "                 THEN 1 ELSE 0 END AS is_excluded " +
            "        FROM zk_pond zp " +
            "        INNER JOIN ( " +
            "            SELECT zpf.pond_id, " +
            "                SUM(zpf.init_fish_spec * zpf.fish_num / 1000) AS init_kg, " +
            "                CASE WHEN AVG(zpf.init_fish_spec) &gt; 0 " +
            "                      AND AVG(NULLIF(zpf.curr_fish_spec, 0)) &gt; 0 " +
            "                      AND AVG(NULLIF(zpf.curr_fish_spec, 0)) &lt; AVG(zpf.init_fish_spec) * 0.2 " +
            "                     THEN 1 ELSE 0 END AS is_spec_anomaly " +
            "            FROM zk_pond_fish zpf " +
            "            WHERE zpf.deleted = b'0' AND zpf.pond_id IS NOT NULL AND zpf.pond_id &gt; 0 " +
            "              AND zpf.fish_num &gt; 0 " +
            DeptSqlFragments.AND_DEPT_ID_IN +
            DeptSqlFragments.AND_WORKSHOP_ID +
            "            GROUP BY zpf.pond_id " +
            "        ) i ON i.pond_id = zp.id " +
            "        WHERE zp.deleted = b'0' " +
            DeptSqlFragments.AND_ZP_DEPT_ID_IN +
            DeptSqlFragments.AND_ZP_WORKSHOP_ID +
            "    ) ex " +
            ") t1 " +
            "LEFT JOIN ( " +
            "    SELECT (SELECT 1) AS id, COALESCE(SUM(fl.feed_count), 0) AS feedCount " +
            "    FROM zk_feeding_log fl " +
            "    INNER JOIN zk_pond zp ON zp.id = fl.pond_id AND zp.deleted = b'0' " +
            "    WHERE fl.deleted = b'0' " +
            DeptSqlFragments.AND_ZP_DEPT_ID_IN +
            DeptSqlFragments.AND_ZP_WORKSHOP_ID +
            ") t_feed ON t1.id = t_feed.id " +
            "LEFT JOIN ( " +
            "    SELECT (SELECT 1) AS id, COALESCE(SUM(fl.feed_count), 0) AS fcrFeedCount " +
            "    FROM zk_feeding_log fl " +
            "    INNER JOIN zk_pond zp ON zp.id = fl.pond_id AND zp.deleted = b'0' " +
            "    INNER JOIN ( " +
            "        SELECT zpf.pond_id, " +
            "            SUM(zpf.init_fish_spec * zpf.fish_num / 1000) AS init_kg " +
            "        FROM zk_pond_fish zpf " +
            "        WHERE zpf.deleted = b'0' AND zpf.pond_id IS NOT NULL AND zpf.pond_id &gt; 0 " +
            "          AND zpf.fish_num &gt; 0 " +
            DeptSqlFragments.AND_DEPT_ID_IN +
            DeptSqlFragments.AND_WORKSHOP_ID +
            "        GROUP BY zpf.pond_id " +
            "        HAVING NOT (AVG(zpf.init_fish_spec) &gt; 0 " +
            "               AND AVG(NULLIF(zpf.curr_fish_spec, 0)) &gt; 0 " +
            "               AND AVG(NULLIF(zpf.curr_fish_spec, 0)) &lt; AVG(zpf.init_fish_spec) * 0.2) " +
            "    ) ok ON ok.pond_id = fl.pond_id " +
            "    WHERE fl.deleted = b'0' " +
            "      AND COALESCE(zp.total_weight, 0) - COALESCE(ok.init_kg, 0) &gt; 0 " +
            DeptSqlFragments.AND_ZP_DEPT_ID_IN +
            DeptSqlFragments.AND_ZP_WORKSHOP_ID +
            ") t_fcr_feed ON t1.id = t_fcr_feed.id " +
            "LEFT JOIN ( " +
            "    SELECT (SELECT 1) AS id, COALESCE(SUM(zpfd.fish_num), 0) AS sumDead " +
            "    FROM zk_pond_fish_detail zpfd " +
            "    INNER JOIN zk_pond zp ON zp.id = zpfd.pond_id AND zp.deleted = b'0' " +
            "    WHERE zpfd.add_type = '-2' AND zpfd.deleted = b'0' " +
            "      AND zpfd.pond_id IS NOT NULL AND zpfd.pond_id &gt; 0 " +
            DeptSqlFragments.AND_ZP_DEPT_ID_IN +
            DeptSqlFragments.AND_ZP_WORKSHOP_ID +
            ") t2 ON t1.id = t2.id " +
            "LEFT JOIN ( " +
            "    SELECT (SELECT 1) AS id, " +
            "        COALESCE(SUM(zpf.init_fish_spec * zpf.fish_num / 1000), 0) AS initFishWeight " +
            "    FROM zk_pond_fish zpf " +
            "    INNER JOIN zk_pond zp ON zp.id = zpf.pond_id AND zp.deleted = b'0' " +
            "    WHERE zpf.deleted = b'0' AND zpf.pond_id IS NOT NULL AND zpf.pond_id &gt; 0 " +
            "      AND zpf.fish_num &gt; 0 " +
            DeptSqlFragments.AND_ZP_DEPT_ID_IN +
            DeptSqlFragments.AND_ZP_WORKSHOP_ID +
            ") t3 ON t1.id = t3.id " +
            "LIMIT 1</script>")
    FeedCoefficientVO selectFeedCoefficient(@Param("deptIds") List<Long> deptIds,
                                            @Param("workshopId") Long workshopId);

    /** 水质页关注的固定 metric_id（精确匹配，避免 70 万行 LIKE 全表扫描） */
    String WATER_METRIC_IDS = "'do_temp_1','do_oxygen_1','ph_ph_1','do_nh4_1'," +
            "'ntu_ntu_1','orp_orp_1','TSs_TSs_1'," +
            "'alk_alk_1','hard_hard_1','no3_no3_1','wq_co2_1','tp_tp_1','tn_tn_1'";

    /** 传感器水质最近一条采样时间（按鱼池部门隔离） */
    @Select("<script>SELECT DATE_FORMAT(MAX(zdr.record_time), '%Y-%m-%d %H:%i:%s') FROM zk_device_record zdr "
            + DeptSqlFragments.JOIN_WATER_RECORD_POND
            + "WHERE zdr.deleted = 0 AND zdr.metric_id IN (" + WATER_METRIC_IDS + ") "
            + DeptSqlFragments.AND_WATER_RECORD_DEPT_SCOPE
            + "</script>")
    String selectWaterAsOf(@Param("deptIds") List<Long> deptIds);

    @Select("SELECT DATE_FORMAT(MAX(record_time), '%Y-%m-%d %H:%i:%s') FROM zk_device_record "
            + "WHERE deleted = 0 AND metric_id IN (" + WATER_METRIC_IDS + ") "
            + DeptSqlFragments.AND_DEPT_ID_IS_NULL)
    String selectWaterAsOfLegacyNull();

    /**
     * 各水质指标取部门范围内最新一条。
     * 通过 device→pond 用鱼池 dept_id 过滤，避免 record.dept_id 为空/错标导致无数据。
     */
    @Select("<script>SELECT metric_id AS metricId, metric_value AS metricValue FROM ("
            + "  SELECT zdr.metric_id, zdr.metric_value, "
            + "    ROW_NUMBER() OVER (PARTITION BY zdr.metric_id ORDER BY zdr.record_time DESC) AS rn "
            + "  FROM zk_device_record zdr "
            + DeptSqlFragments.JOIN_WATER_RECORD_POND
            + "  WHERE zdr.deleted = 0 AND zdr.metric_id IN (" + WATER_METRIC_IDS + ") "
            + DeptSqlFragments.AND_WATER_RECORD_DEPT_SCOPE
            + ") t WHERE rn = 1</script>")
    List<DaPingMonitorRowVO.WaterMetricRow> selectLatestWaterMetrics(@Param("deptIds") List<Long> deptIds);

    @Select("SELECT metric_id AS metricId, metric_value AS metricValue FROM ("
            + "  SELECT metric_id, metric_value, "
            + "    ROW_NUMBER() OVER (PARTITION BY metric_id ORDER BY record_time DESC) AS rn "
            + "  FROM zk_device_record "
            + "  WHERE deleted = 0 AND metric_id IN (" + WATER_METRIC_IDS + ") "
            + DeptSqlFragments.AND_DEPT_ID_IS_NULL
            + ") t WHERE rn = 1")
    List<DaPingMonitorRowVO.WaterMetricRow> selectLatestWaterMetricsLegacyNull();

    /** 以库内最新采样日为锚的近 24h 小时趋势（按鱼池部门隔离） */
    @Select("<script>SELECT DATE_FORMAT(zdr.record_time, '%H:00') AS timeBucket, "
            + "  ROUND(AVG(CASE WHEN zdr.metric_id = 'do_temp_1' THEN zdr.metric_value END), 2) AS temp, "
            + "  ROUND(AVG(CASE WHEN zdr.metric_id = 'do_oxygen_1' THEN zdr.metric_value END), 2) AS oxygen, "
            + "  ROUND(AVG(CASE WHEN zdr.metric_id = 'ph_ph_1' THEN zdr.metric_value END), 2) AS ph "
            + "FROM zk_device_record zdr "
            + DeptSqlFragments.JOIN_WATER_RECORD_POND
            + "WHERE zdr.deleted = 0 "
            + "  AND zdr.record_time &gt;= DATE_SUB(("
            + "    SELECT MAX(z2.record_time) FROM zk_device_record z2 "
            + "    LEFT JOIN zk_device zd2 ON zd2.device_sn = z2.device_id "
            + "      AND (zd2.device_metric_id = z2.metric_id OR zd2.device_metric_id IS NULL OR zd2.device_metric_id = '') "
            + "      AND zd2.deleted = 0 "
            + "    LEFT JOIN zk_pond zp2 ON zp2.id = zd2.pond_id AND zp2.deleted = 0 "
            + "    WHERE z2.deleted = 0 AND z2.metric_id IN ('do_temp_1','do_oxygen_1','ph_ph_1') "
            + "    <if test='deptIds != null and deptIds.size() &gt; 0'> AND ("
            + "      zp2.dept_id IN <foreach collection='deptIds' item='did' open='(' separator=',' close=')'>#{did}</foreach>"
            + "      OR z2.dept_id IN <foreach collection='deptIds' item='did' open='(' separator=',' close=')'>#{did}</foreach>"
            + "    )</if>"
            + "  ), INTERVAL 24 HOUR) "
            + "  AND zdr.metric_id IN ('do_temp_1','do_oxygen_1','ph_ph_1') "
            + DeptSqlFragments.AND_WATER_RECORD_DEPT_SCOPE
            + "GROUP BY DATE_FORMAT(zdr.record_time, '%H:00') "
            + "ORDER BY timeBucket</script>")
    List<DaPingMonitorRowVO.WaterTrendRow> selectWaterTrend24h(@Param("deptIds") List<Long> deptIds);

    @Select("SELECT DATE_FORMAT(record_time, '%H:00') AS timeBucket, " +
            "  ROUND(AVG(CASE WHEN metric_id = 'do_temp_1' THEN metric_value END), 2) AS temp, " +
            "  ROUND(AVG(CASE WHEN metric_id = 'do_oxygen_1' THEN metric_value END), 2) AS oxygen, " +
            "  ROUND(AVG(CASE WHEN metric_id = 'ph_ph_1' THEN metric_value END), 2) AS ph " +
            "FROM zk_device_record " +
            "WHERE deleted = 0 " +
            "  AND record_time >= DATE_SUB((" +
            "    SELECT MAX(record_time) FROM zk_device_record " +
            "    WHERE deleted = 0 AND metric_id IN ('do_temp_1','do_oxygen_1','ph_ph_1') " +
            DeptSqlFragments.AND_DEPT_ID_IS_NULL +
            "  ), INTERVAL 24 HOUR) " +
            "  AND metric_id IN ('do_temp_1','do_oxygen_1','ph_ph_1') " +
            DeptSqlFragments.AND_DEPT_ID_IS_NULL +
            "GROUP BY DATE_FORMAT(record_time, '%H:00') " +
            "ORDER BY timeBucket")
    List<DaPingMonitorRowVO.WaterTrendRow> selectWaterTrend24hLegacyNull();

    @Select("<script>SELECT device_name AS name, status, workshop_name AS workshop, " +
            "  curr_value AS currValue, device_unit AS unit, pond_detail_num AS pondDetailNum " +
            "FROM zk_device WHERE deleted = 0 " +
            DeptSqlFragments.AND_DEPT_ID_IN +
            " ORDER BY id ASC LIMIT 80</script>")
    List<DaPingMonitorRowVO.DeviceStatusRow> selectDeviceStatusList(@Param("deptIds") List<Long> deptIds);

    @Select("<script>SELECT COALESCE(NULLIF(TRIM(warn_device), ''), '未命名设备') AS name, COUNT(*) AS cnt " +
            "FROM zk_device_alarm WHERE deleted = 0 " +
            "  AND create_time &gt;= DATE_SUB(NOW(), INTERVAL 90 DAY) " +
            DeptSqlFragments.AND_DEPT_ID_IN +
            "GROUP BY COALESCE(NULLIF(TRIM(warn_device), ''), '未命名设备') " +
            "ORDER BY cnt DESC LIMIT 10</script>")
    List<DaPingMonitorRowVO.NameCountRow> selectFaultTop90d(@Param("deptIds") List<Long> deptIds);

    /**
     * 能耗/费用分项：优先经营成本表；无数据时用净化成本明细（电费等）。
     * value 单位为元（费用），前端 energyNote 会说明。
     */
    @Select("SELECT name, value, color FROM (" +
            "  SELECT '电费' AS name, ROUND(SUM(IFNULL(energy_cost,0)), 2) AS value, '#36b8ff' AS color, 1 AS ord " +
            "  FROM zk_operating_cost WHERE deleted = 0 " +
            "  UNION ALL " +
            "  SELECT '饲料' AS name, ROUND(SUM(IFNULL(feed_cost,0)), 2) AS value, '#2e8b57' AS color, 2 AS ord " +
            "  FROM zk_operating_cost WHERE deleted = 0 " +
            "  UNION ALL " +
            "  SELECT '人工' AS name, ROUND(SUM(IFNULL(labor_cost,0)), 2) AS value, '#e8a020' AS color, 3 AS ord " +
            "  FROM zk_operating_cost WHERE deleted = 0 " +
            "  UNION ALL " +
            "  SELECT '渔需' AS name, ROUND(SUM(IFNULL(fish_supplies_cost,0)), 2) AS value, '#e86aa8' AS color, 4 AS ord " +
            "  FROM zk_operating_cost WHERE deleted = 0 " +
            "  UNION ALL " +
            "  SELECT '设备' AS name, ROUND(SUM(IFNULL(equipment_cost,0)), 2) AS value, '#9b6dff' AS color, 5 AS ord " +
            "  FROM zk_operating_cost WHERE deleted = 0 " +
            "  UNION ALL " +
            "  SELECT '动保' AS name, ROUND(SUM(IFNULL(animal_health_cost,0)), 2) AS value, '#d4783a' AS color, 6 AS ord " +
            "  FROM zk_operating_cost WHERE deleted = 0 " +
            "  UNION ALL " +
            "  SELECT '管理' AS name, ROUND(SUM(IFNULL(management_cost,0)), 2) AS value, '#6fd6a0' AS color, 7 AS ord " +
            "  FROM zk_operating_cost WHERE deleted = 0 " +
            ") t WHERE value IS NOT NULL AND value > 0 ORDER BY ord")
    List<DaPingMonitorRowVO.EnergyRow> selectEnergyFromOperatingCost();

    @Select("SELECT " +
            "  CASE cost_type " +
            "    WHEN 'electricity' THEN '电费' " +
            "    WHEN 'feed' THEN '饲料' " +
            "    WHEN 'labor' THEN '人工' " +
            "    WHEN 'health' THEN '动保' " +
            "    ELSE cost_type END AS name, " +
            "  ROUND(SUM(amount), 2) AS value, " +
            "  CASE cost_type " +
            "    WHEN 'electricity' THEN '#36b8ff' " +
            "    WHEN 'feed' THEN '#2e8b57' " +
            "    WHEN 'labor' THEN '#e8a020' " +
            "    WHEN 'health' THEN '#d4783a' " +
            "    ELSE '#9b6dff' END AS color " +
            "FROM zk_purify_cost_detail WHERE deleted = 0 " +
            "GROUP BY cost_type HAVING SUM(amount) > 0 ORDER BY value DESC")
    List<DaPingMonitorRowVO.EnergyRow> selectEnergyFromPurifyCost();

    /** 近 7 天水质趋势：按 6 小时分桶（以水质指标最新采样时间为锚，避免被其它 metric 的 MAX 带偏） */
    @Select("<script>SELECT CONCAT(DATE_FORMAT(record_time, '%m-%d '), " +
            "  LPAD(FLOOR(HOUR(record_time) / 6) * 6, 2, '0'), 'h') AS timeBucket, " +
            "  ROUND(AVG(CASE WHEN metric_id LIKE 'do_temp%' THEN metric_value END), 2) AS temp, " +
            "  ROUND(AVG(CASE WHEN metric_id LIKE 'do_oxygen%' THEN metric_value END), 2) AS oxygen, " +
            "  ROUND(AVG(CASE WHEN metric_id LIKE 'ph_ph%' THEN metric_value END), 2) AS ph " +
            "FROM zk_device_record " +
            "WHERE deleted = 0 " +
            "  AND record_time &gt;= DATE_SUB((" +
            "    SELECT MAX(record_time) FROM zk_device_record " +
            "    WHERE deleted = 0 AND (metric_id LIKE 'do_temp%' OR metric_id LIKE 'do_oxygen%' OR metric_id LIKE 'ph_ph%') " +
            DeptSqlFragments.AND_DEPT_ID_IN +
            "  ), INTERVAL 7 DAY) " +
            "  AND (metric_id LIKE 'do_temp%' OR metric_id LIKE 'do_oxygen%' OR metric_id LIKE 'ph_ph%') " +
            DeptSqlFragments.AND_DEPT_ID_IN +
            "GROUP BY CONCAT(DATE_FORMAT(record_time, '%m-%d '), LPAD(FLOOR(HOUR(record_time) / 6) * 6, 2, '0'), 'h') " +
            "ORDER BY MIN(record_time)</script>")
    List<DaPingMonitorRowVO.WaterTrendRow> selectWaterTrend7d(@Param("deptIds") List<Long> deptIds);

    /** 近 30 天水质趋势：按日分桶（锚点同 7d） */
    @Select("<script>SELECT DATE_FORMAT(record_time, '%m-%d') AS timeBucket, " +
            "  ROUND(AVG(CASE WHEN metric_id LIKE 'do_temp%' THEN metric_value END), 2) AS temp, " +
            "  ROUND(AVG(CASE WHEN metric_id LIKE 'do_oxygen%' THEN metric_value END), 2) AS oxygen, " +
            "  ROUND(AVG(CASE WHEN metric_id LIKE 'ph_ph%' THEN metric_value END), 2) AS ph " +
            "FROM zk_device_record " +
            "WHERE deleted = 0 " +
            "  AND record_time &gt;= DATE_SUB((" +
            "    SELECT MAX(record_time) FROM zk_device_record " +
            "    WHERE deleted = 0 AND (metric_id LIKE 'do_temp%' OR metric_id LIKE 'do_oxygen%' OR metric_id LIKE 'ph_ph%') " +
            DeptSqlFragments.AND_DEPT_ID_IN +
            "  ), INTERVAL 30 DAY) " +
            "  AND (metric_id LIKE 'do_temp%' OR metric_id LIKE 'do_oxygen%' OR metric_id LIKE 'ph_ph%') " +
            DeptSqlFragments.AND_DEPT_ID_IN +
            "GROUP BY DATE_FORMAT(record_time, '%m-%d') " +
            "ORDER BY MIN(record_time)</script>")
    List<DaPingMonitorRowVO.WaterTrendRow> selectWaterTrend30d(@Param("deptIds") List<Long> deptIds);

    /** @deprecated 保留兼容；请使用 selectWaterTrend7d / selectWaterTrend30d */
    @Select("SELECT DATE_FORMAT(record_time, '%m-%d') AS timeBucket, " +
            "  ROUND(AVG(CASE WHEN metric_id LIKE 'do_temp%' THEN metric_value END), 2) AS temp, " +
            "  ROUND(AVG(CASE WHEN metric_id LIKE 'do_oxygen%' THEN metric_value END), 2) AS oxygen, " +
            "  ROUND(AVG(CASE WHEN metric_id LIKE 'ph_ph%' THEN metric_value END), 2) AS ph " +
            "FROM zk_device_record " +
            "WHERE deleted = 0 " +
            "  AND record_time &gt;= DATE_SUB((" +
            "    SELECT MAX(record_time) FROM zk_device_record " +
            "    WHERE deleted = 0 AND (metric_id LIKE 'do_temp%' OR metric_id LIKE 'do_oxygen%' OR metric_id LIKE 'ph_ph%')" +
            "  ), INTERVAL #{days} DAY) " +
            "  AND (metric_id LIKE 'do_temp%' OR metric_id LIKE 'do_oxygen%' OR metric_id LIKE 'ph_ph%') " +
            "GROUP BY DATE_FORMAT(record_time, '%m-%d') " +
            "ORDER BY MIN(record_time)")
    List<DaPingMonitorRowVO.WaterTrendRow> selectWaterTrendByDays(@org.apache.ibatis.annotations.Param("days") int days);

    /** 电度表：按设备类型汇总 delta_kWh（子查询规避 ONLY_FULL_GROUP_BY） */
    @Select("SELECT name, value, " +
            "  CASE name " +
            "    WHEN '水泵' THEN '#36b8ff' WHEN '增氧机' THEN '#2e8b57' WHEN '温控器' THEN '#e8a020' " +
            "    WHEN '投饵机' THEN '#e86aa8' WHEN '微滤机' THEN '#9b6dff' WHEN '风机' THEN '#d4783a' " +
            "    WHEN '臭氧发生器' THEN '#6fd6a0' WHEN '紫外线消毒器' THEN '#d946a8' " +
            "    WHEN '碱度调节系统' THEN '#a8d930' WHEN '反硝化系统' THEN '#5eb8ff' " +
            "    ELSE '#3b82f6' END AS color " +
            "FROM (" +
            "  SELECT COALESCE(NULLIF(TRIM(device_type), ''), '未分类') AS name, " +
            "    ROUND(SUM(IFNULL(delta_kwh, 0)), 2) AS value " +
            "  FROM zk_energy_meter_reading WHERE deleted = 0 " +
            "  GROUP BY COALESCE(NULLIF(TRIM(device_type), ''), '未分类') " +
            "  HAVING SUM(IFNULL(delta_kwh, 0)) > 0" +
            ") t ORDER BY value DESC")
    List<DaPingMonitorRowVO.EnergyRow> selectEnergyFromMeterReading();

    /** 电度按日趋势（以最新读数时间为锚的近 30 天，与水质趋势口径一致） */
    @Select("SELECT DATE_FORMAT(reading_time, '%m-%d') AS timeBucket, " +
            "  COALESCE(NULLIF(TRIM(device_type), ''), '未分类') AS deviceType, " +
            "  ROUND(SUM(IFNULL(delta_kwh, 0)), 2) AS value " +
            "FROM zk_energy_meter_reading WHERE deleted = 0 " +
            "  AND reading_time >= DATE_SUB((" +
            "    SELECT MAX(reading_time) FROM zk_energy_meter_reading WHERE deleted = 0" +
            "  ), INTERVAL 30 DAY) " +
            "GROUP BY DATE_FORMAT(reading_time, '%m-%d'), COALESCE(NULLIF(TRIM(device_type), ''), '未分类') " +
            "ORDER BY timeBucket")
    List<DaPingMonitorRowVO.EnergyTrendRow> selectEnergyTrendFromMeter();

    /**
     * 反冲洗/排污类：优先监控面板落库表；无数据再回退设备名模糊匹配。
     */
    @Select("SELECT pool, metric_value AS count, status, device_name AS device, " +
            "  IFNULL(workshop_name,'') AS workshop, IFNULL(system_name,'') AS `system` " +
            "FROM zk_device_monitor_panel WHERE deleted = 0 AND panel_type = 'backwash' " +
            "ORDER BY sort_no ASC, id ASC LIMIT 40")
    List<DaPingMonitorRowVO.BackwashRow> selectBackwashFromPanel();

    @Select("<script>SELECT COALESCE(NULLIF(TRIM(pond_detail_num), ''), device_name) AS pool, " +
            "  ROUND(IFNULL(curr_value, 0), 1) AS count, " +
            "  CASE WHEN status = '1' THEN 'normal' ELSE 'fault' END AS status, " +
            "  device_name AS device, " +
            "  IFNULL(workshop_name, '') AS workshop, " +
            "  IFNULL(pond_detail_num, '') AS `system` " +
            "FROM zk_device WHERE deleted = 0 " +
            "  AND (device_name LIKE '%微滤%' OR device_name LIKE '%反冲%' " +
            "       OR device_name LIKE '%底排%' OR device_name LIKE '%进排%') " +
            DeptSqlFragments.AND_DEPT_ID_IN +
            "ORDER BY id ASC LIMIT 40</script>")
    List<DaPingMonitorRowVO.BackwashRow> selectBackwashFromDevices(@Param("deptIds") List<Long> deptIds);

    @Select("SELECT pool, metric_value AS share, IFNULL(workshop_name,'') AS workshop, IFNULL(system_name,'') AS `system` " +
            "FROM zk_device_monitor_panel WHERE deleted = 0 AND panel_type = 'aerator' " +
            "ORDER BY sort_no ASC, id ASC LIMIT 40")
    List<DaPingMonitorRowVO.AeratorRow> selectAeratorFromPanel();

    /** 增氧开启占比：均衡增氧 / 溶氧相关设备 curr_value * 100 */
    @Select("<script>SELECT COALESCE(NULLIF(TRIM(pond_detail_num), ''), device_name) AS pool, " +
            "  ROUND(LEAST(100, GREATEST(0, IFNULL(curr_value, 0) * " +
            "    CASE WHEN IFNULL(curr_value,0) &lt;= 1 THEN 100 ELSE 1 END)), 1) AS share, " +
            "  IFNULL(workshop_name, '') AS workshop, " +
            "  IFNULL(pond_detail_num, '') AS `system` " +
            "FROM zk_device WHERE deleted = 0 " +
            "  AND (device_name LIKE '%增氧%' OR device_name LIKE '%溶氧%') " +
            DeptSqlFragments.AND_DEPT_ID_IN +
            "ORDER BY id ASC LIMIT 40</script>")
    List<DaPingMonitorRowVO.AeratorRow> selectAeratorFromDevices(@Param("deptIds") List<Long> deptIds);

    @Select("SELECT device_name AS device, start_time AS startHm, end_time AS endHm, " +
            "  IFNULL(workshop_name,'') AS workshop, IFNULL(system_name,'') AS `system`, IFNULL(module_name,'') AS module " +
            "FROM zk_device_monitor_panel WHERE deleted = 0 AND panel_type = 'co2' " +
            "ORDER BY sort_no ASC, id ASC LIMIT 24")
    List<DaPingMonitorRowVO.Co2SegRow> selectCo2FromPanel();

    /**
     * CO₂ 运行时段：airC_co2 近 24h 按小时平均，超过 600 视为开启段（起止同小时）。
     */
    @Select("SELECT 'CO₂传感器' AS device, " +
            "  DATE_FORMAT(record_time, '%H:00') AS startHm, " +
            "  DATE_FORMAT(DATE_ADD(record_time, INTERVAL 1 HOUR), '%H:00') AS endHm, " +
            "  '' AS workshop, '' AS `system`, 'CO₂吹脱' AS module " +
            "FROM (" +
            "  SELECT DATE_FORMAT(record_time, '%Y-%m-%d %H:00:00') AS hr, " +
            "    AVG(metric_value) AS avgv, MIN(record_time) AS record_time " +
            "  FROM zk_device_record " +
            "  WHERE deleted = 0 AND metric_id LIKE 'airC_co2%' " +
            "    AND record_time >= DATE_SUB((SELECT MAX(record_time) FROM zk_device_record WHERE deleted = 0), INTERVAL 24 HOUR) " +
            "  GROUP BY DATE_FORMAT(record_time, '%Y-%m-%d %H:00:00') " +
            "  HAVING AVG(metric_value) >= 600 " +
            ") t ORDER BY startHm LIMIT 24")
    List<DaPingMonitorRowVO.Co2SegRow> selectCo2Segments();

    @Select("SELECT pool AS name, metric_value AS flow, IFNULL(workshop_name,'') AS workshop, IFNULL(system_name,'') AS `system` " +
            "FROM zk_device_monitor_panel WHERE deleted = 0 AND panel_type = 'water' " +
            "ORDER BY sort_no ASC, id ASC LIMIT 20")
    List<DaPingMonitorRowVO.WaterFlowRow> selectWaterFlowFromPanel();

    /** 水位/浊度等作为「水系统」流量代理展示 */
    @Select("<script>SELECT device_name AS name, ROUND(IFNULL(curr_value, 0), 2) AS flow, " +
            "  IFNULL(workshop_name, '') AS workshop, IFNULL(pond_detail_num, '') AS `system` " +
            "FROM zk_device WHERE deleted = 0 " +
            "  AND (device_name LIKE '%水位%' OR device_name LIKE '%进排%' OR device_name LIKE '%循环%') " +
            DeptSqlFragments.AND_DEPT_ID_IN +
            "ORDER BY id ASC LIMIT 20</script>")
    List<DaPingMonitorRowVO.WaterFlowRow> selectWaterFlowFromDevices(@Param("deptIds") List<Long> deptIds);

    @Select("SELECT device_name AS name, ROUND(metric_value, 0) AS cnt " +
            "FROM zk_device_monitor_panel WHERE deleted = 0 AND panel_type = 'fault' " +
            "ORDER BY metric_value DESC, sort_no ASC LIMIT 10")
    List<DaPingMonitorRowVO.NameCountRow> selectFaultFromPanel();

    @Select("SELECT payload FROM zk_fish_health_snapshot WHERE deleted = 0 AND snapshot_key = #{key} LIMIT 1")
    String selectFishHealthSnapshot(@org.apache.ibatis.annotations.Param("key") String key);

    @Select("SELECT payload FROM zk_chart_seed WHERE deleted = 0 AND chart_key = #{key} LIMIT 1")
    String selectChartSeed(@org.apache.ibatis.annotations.Param("key") String key);

    @Select("SELECT category, hour_of_day AS hourOfDay, event_text AS eventText, " +
            "  CASE WHEN completed THEN 1 ELSE 0 END AS completed " +
            "FROM zk_overview_schedule_event WHERE deleted = 0 ORDER BY category, hour_of_day")
    List<DaPingMonitorRowVO.ScheduleEventRow> selectOverviewScheduleEvents();

    String ALARM_DEPT_FILTER = "<if test='depts != null'> AND dept_id IN " +
            "<foreach collection='depts' item='dept' open='(' separator=',' close=')'>#{dept}</foreach></if> ";

    @Select("<script>SELECT id, dept_id AS deptId, 'fish' AS category, IFNULL(title, alarm_type) AS title, " +
            "  IFNULL(message, '') AS message, IFNULL(suggestion, '') AS suggestion, " +
            "  IFNULL(alarm_level, 'priority') AS level, IFNULL(alarm_status, 'pending') AS status, " +
            "  COALESCE(NULLIF(TRIM(pond_name), ''), pond_detail_num, workshop_name, '') AS location, " +
            "  '' AS owner, DATE_FORMAT(IFNULL(alarm_time, create_time), '%Y-%m-%d %H:%i:%s') AS alarmTime " +
            "FROM zk_fish_vision_alarm WHERE deleted = 0 AND tenant_id=#{tenantId} " +
            ALARM_DEPT_FILTER + "<if test='id != null'> AND id=#{id} </if>" +
            "ORDER BY IFNULL(alarm_time, create_time) DESC LIMIT 100</script>")
    List<DaPingMonitorRowVO.ExtendedAlarmRow> selectFishVisionAlarms(@Param("tenantId") long tenantId, @Param("depts") List<Long> depts, @Param("id") Long id);

    @Select("<script>SELECT id, dept_id AS deptId, 'person' AS category, IFNULL(title, alarm_type) AS title, " +
            "  IFNULL(message, '') AS message, IFNULL(suggestion, '') AS suggestion, " +
            "  IFNULL(alarm_level, 'priority') AS level, IFNULL(alarm_status, 'pending') AS status, " +
            "  IFNULL(location, '') AS location, IFNULL(owner_name, '') AS owner, " +
            "  DATE_FORMAT(IFNULL(alarm_time, create_time), '%Y-%m-%d %H:%i:%s') AS alarmTime " +
            "FROM zk_access_alarm WHERE deleted = 0 AND tenant_id=#{tenantId} " +
            ALARM_DEPT_FILTER + "<if test='id != null'> AND id=#{id} </if>" +
            "ORDER BY IFNULL(alarm_time, create_time) DESC LIMIT 100</script>")
    List<DaPingMonitorRowVO.ExtendedAlarmRow> selectAccessAlarms(@Param("tenantId") long tenantId, @Param("depts") List<Long> depts, @Param("id") Long id);

    @Update("<script>UPDATE zk_access_alarm SET alarm_status = #{status}, " +
            "owner_name = CASE WHEN #{ownerName} IS NULL OR #{ownerName} = '' THEN owner_name ELSE #{ownerName} END, " +
            "update_time = NOW() WHERE id = #{id} AND deleted = 0 AND tenant_id=#{tenantId} " + ALARM_DEPT_FILTER + "</script>")
    int updateAccessAlarmStatus(@Param("id") Long id, @Param("status") String status, @Param("ownerName") String ownerName, @Param("tenantId") long tenantId, @Param("depts") List<Long> depts);

    @Update("<script>UPDATE zk_fish_vision_alarm SET alarm_status = #{status}, " +
            "update_time = NOW() WHERE id = #{id} AND deleted = 0 AND tenant_id=#{tenantId} " + ALARM_DEPT_FILTER + "</script>")
    int updateFishVisionAlarmStatus(@Param("id") Long id, @Param("status") String status, @Param("tenantId") long tenantId, @Param("depts") List<Long> depts);

    /** 投放与分池共用一个可见范围。历史明细没填部门时以鱼池为准，分池两端都要可见。 */
    @Select("""
            <script>
            SELECT d.* FROM zk_pond_fish_detail d
            JOIN zk_pond p ON p.id=d.pond_id AND p.tenant_id=d.tenant_id AND p.deleted=0
            LEFT JOIN zk_pond t ON t.id=d.target_pond_id AND t.tenant_id=d.tenant_id AND t.deleted=0
            WHERE d.deleted=0 AND d.tenant_id=#{tenantId}
              AND (d.create_time IS NULL OR d.create_time &lt; CURRENT_DATE + INTERVAL '1' DAY)
              AND (d.add_type IN ('1','2') OR (d.add_type='-3' AND t.id IS NOT NULL))
              <if test="deptIds != null">
                AND p.dept_id IN
                <foreach collection="deptIds" item="dep" open="(" separator="," close=")">#{dep}</foreach>
                AND (d.dept_id IS NULL OR d.dept_id &lt;= 0 OR d.dept_id IN
                <foreach collection="deptIds" item="dep" open="(" separator="," close=")">#{dep}</foreach>)
                AND (d.add_type!='-3' OR t.dept_id IN
                <foreach collection="deptIds" item="dep" open="(" separator="," close=")">#{dep}</foreach>)
              </if>
            ORDER BY d.pond_id, d.create_time, d.id
            </script>
            """)
    List<ZkPondFishDetailDO> selectStockMovements(@Param("tenantId") long tenantId,
                                                  @Param("deptIds") List<Long> deptIds);

    /** 只返回同租户、同授权范围的有效入库明细，批次号是入库项编号。 */
    @Select("""
            <script>
            SELECT i.id, i.relation_order_no, i.product_no, i.product_name, i.supplier_name, i.standard,
                   i.count, i.create_time
            FROM erp_purchase_in_items i
            JOIN erp_purchase_in h ON h.id=i.in_id AND h.tenant_id=i.tenant_id AND h.deleted=0
            WHERE i.tenant_id=#{tenantId} AND i.deleted=0 AND i.relation_order_no IN
              <foreach collection="batches" item="batch" open="(" separator="," close=")">#{batch}</foreach>
              <if test="deptIds != null">
                AND COALESCE(NULLIF(i.dept_id,0), h.dept_id) IN
                <foreach collection="deptIds" item="dep" open="(" separator="," close=")">#{dep}</foreach>
                AND (h.dept_id IS NULL OR h.dept_id=0 OR h.dept_id IN
                <foreach collection="deptIds" item="dep" open="(" separator="," close=")">#{dep}</foreach>)
              </if>
            ORDER BY i.id
            </script>
            """)
    List<ErpPurchaseInItemDO> selectStockPurchases(@Param("tenantId") long tenantId,
                                                  @Param("deptIds") List<Long> deptIds,
                                                  @Param("batches") Set<String> batches);

    /** 先排除作废日志，再按池取最新的有效存塘快照。 */
    @Select("""
            <script>
            SELECT ranked.* FROM (
                SELECT l.*, ROW_NUMBER() OVER (PARTITION BY l.pond_id ORDER BY l.log_day DESC,l.id DESC) AS rn
                FROM zk_fish_operation_log l
                WHERE l.tenant_id=#{tenantId} AND l.deleted=0 AND l.log_type='-2.4'
                  AND l.log_day &lt;= CURRENT_DATE AND l.pond_id IN
                  <foreach collection="pondIds" item="pid" open="(" separator="," close=")">#{pid}</foreach>
            ) ranked WHERE ranked.rn=1
            </script>
            """)
    List<ZkFishOperationLogDO> selectLatestStockLogs(@Param("tenantId") long tenantId,
                                                     @Param("pondIds") Set<Long> pondIds);

}
