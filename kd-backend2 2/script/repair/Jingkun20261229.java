import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.schedule.SyncPondFishTypeSchedule;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Objects;

/**
 * 仅适用于 2026-12-29 京昆快照。默认演练并回滚，--apply 提交。
 * 在备份后执行。只允许连接本地 yudao1，不启动应用或定时任务，不重放 ERP 出入库。
 */
public class Jingkun20261229 {
    static final List<Long> PONDS = List.of(355L,356L,357L,364L,365L,368L);
    static final String SCOPE = "tenant_id=1 AND dept_id=121 AND deleted=0 AND pond_id IN (355,356,357,364,365,368)";
    static final String RACEWAY = "tenant_id=1 AND dept_id=121 AND deleted=0 AND id BETWEEN 3291 AND 3354 "
            + "AND pond_id IN (364,365,368) AND remark LIKE 'Excel%'";
    static final String MIXED = "CGRK2026120802,CGRK2026120305";
    static final String STOCK = "355:8556,356:13417,357:10979,364:7730,365:8832,368:221";
    final JdbcTemplate db;
    final SyncPondFishTypeSchedule snapshots;

    Jingkun20261229(DriverManagerDataSource ds, TransactionTemplate tx) {
        db = new JdbcTemplate(ds);
        snapshots = new SyncPondFishTypeSchedule(null, ds, tx);
    }

    public static void main(String[] args) {
        boolean apply = args.length == 1 && "--apply".equals(args[0]);
        if (args.length > 0 && !apply) throw new IllegalArgumentException("只支持无参数演练或 --apply");
        var ds = new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/yudao1?serverTimezone=Asia/Shanghai",
                Objects.requireNonNull(System.getenv("DB_USER")), Objects.requireNonNull(System.getenv("DB_PASSWORD")));
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var repair = new Jingkun20261229(ds, tx);
        tx.executeWithoutResult(status -> {
            repair.run();
            if (!apply) status.setRollbackOnly();
        });
        System.out.println(apply ? "验证通过，已提交" : "验证通过，演练已回滚");
    }

    void expect(String label, Object expected, String sql) {
        String actual = db.queryForObject(sql, String.class);
        if (!String.valueOf(expected).equals(actual)) {
            throw new IllegalStateException(label + " 不符，停止并回滚。当前值 " + actual);
        }
        System.out.println(label + " = " + actual);
    }

    void run() {
        // 与死亡对账、当日存量任务按相同顺序加锁。遇到不同版本或新增流水不自动套用。
        db.queryForObject("SELECT id FROM system_tenant WHERE id=1 FOR UPDATE", Long.class);
        db.queryForList("SELECT id FROM zk_pond WHERE tenant_id=1 AND dept_id=121 AND deleted=0 "
                + "AND id IN (355,356,357,364,365,368) ORDER BY id FOR UPDATE");
        db.queryForList("SELECT id FROM zk_pond_fish_detail WHERE " + SCOPE + " FOR UPDATE");
        expect("六池主档", STOCK, "SELECT GROUP_CONCAT(CONCAT(id,':',fish_num) ORDER BY id) FROM zk_pond "
                + "WHERE tenant_id=1 AND dept_id=121 AND deleted=0 AND fish_num>0");
        expect("六池存塘", STOCK, "SELECT GROUP_CONCAT(CONCAT(pond_id,':',fish_num) ORDER BY pond_id) FROM zk_pond_fish WHERE " + SCOPE);
        expect("有效业务明细",187,"SELECT COUNT(*) FROM zk_pond_fish_detail WHERE " + SCOPE);
        expect("待核对明细",64,"SELECT COUNT(*) FROM zk_pond_fish_detail WHERE " + RACEWAY);
        expect("原始投放证据",3,"""
                SELECT COUNT(*) FROM zk_pond_fish_detail d
                JOIN erp_purchase_in_items e ON e.tenant_id=d.tenant_id AND e.dept_id=d.dept_id
                  AND e.relation_order_no=d.batch_number AND e.product_no=d.product_no
                JOIN zk_fish_system_log l ON l.tenant_id=d.tenant_id
                  AND JSON_UNQUOTE(JSON_EXTRACT(l.origin_data,'$.id'))=d.id
                  AND JSON_UNQUOTE(JSON_EXTRACT(l.origin_data,'$.fishNum'))=d.fish_num
                  AND JSON_UNQUOTE(JSON_EXTRACT(l.origin_data,'$.batchNumber'))=d.batch_number
                WHERE d.tenant_id=1 AND d.dept_id=121 AND d.deleted=1 AND d.add_type='1'
                  AND e.deleted=0 AND e.product_id=284 AND e.remaining_inventory=0
                  AND d.product_no='P1796088707571' AND d.fish_types='3' AND d.supplier_id=2060
                  AND ((d.id=3106 AND d.pond_id=364 AND d.fish_num=6000 AND e.id=137 AND e.count=6000 AND l.id=1175)
                    OR (d.id=3138 AND d.pond_id=364 AND d.fish_num=4000 AND e.id=143 AND e.count=14000 AND l.id=1173)
                    OR (d.id=3139 AND d.pond_id=365 AND d.fish_num=10000 AND e.id=143 AND e.count=14000 AND l.id=1174))
                """);
        expect("跑道池 6 无分池来源",0,"SELECT COUNT(*) FROM zk_pond_fish_detail WHERE tenant_id=1 AND deleted=0 AND target_pond_id=368");
        expect("回填投放及补苗",5,"SELECT COUNT(*) FROM zk_pond_fish_detail WHERE " + RACEWAY + """
                 AND ((id=3291 AND pond_id=364 AND add_type='1' AND fish_num=6000)
                   OR (id=3297 AND pond_id=364 AND add_type IN ('1','2') AND fish_num=4000)
                   OR (id=3299 AND pond_id=365 AND add_type='1' AND fish_num=10000)
                   OR (id=3348 AND pond_id=368 AND add_type='1' AND fish_num=40)
                   OR (id=3351 AND pond_id=368 AND add_type='2' AND fish_num=191))
                """);
        int old = db.queryForObject("SELECT COUNT(*) FROM zk_pond_fish_detail WHERE " + RACEWAY + """
                 AND fish_types='4' AND product_no='P1796088276182' AND supplier_id=2059
                 AND ((pond_id=364 AND batch_number='CGRK2026120305' AND fish_spec='52')
                   OR (pond_id=365 AND batch_number='CGRK2026120802' AND fish_spec='52')
                   OR (pond_id=368 AND batch_number='CGRK2026120802' AND fish_spec='种鱼'))
                """, Integer.class);
        if (old == 64) {
            // 保留 Excel 的业务日期、实录规格、数量及盘点值。仅恢复原投放对应的商品和批次。
            db.update("""
                    UPDATE zk_pond_fish_detail
                    SET batch_number=CASE WHEN id=3297 OR pond_id=365 THEN 'CGRK2026120802'
                                          WHEN create_time<'2026-12-05' THEN 'CGRK2026120305' ELSE ? END,
                        add_type=IF(id=3297,'1',add_type),
                        remark=IF(id=3297,CONCAT(remark,'；根据投放日志1173恢复为投放，未重复扣减入库'),remark),
                        product_no='P1796088707571', fish_types='3', fish_name='大西洋鲑鱼苗',
                        supplier_id=2060, supplier='大西洋鲑苗种厂', pond_scale='50'
                    WHERE pond_id IN (364,365) AND
                    """ + RACEWAY, MIXED);
            db.update("""
                    UPDATE zk_pond_fish_detail SET
                        remark=CONCAT(remark,'；来源待核实，原回填批次',batch_number,'，商品',product_no,
                                      '，品种编码',fish_types,'，供应商',supplier_id,' ',supplier),
                        batch_number=NULL, product_no=NULL, fish_types=NULL, supplier=NULL,
                        supplier_id=NULL, supplier_address=NULL, pond_scale='50'
                    WHERE pond_id=368 AND
                    """ + RACEWAY);
            // 只处理这些回填明细产生的按池汇总，保留历史有效盘点值和养殖规格。
            // 旧版把回填的鲈鱼商品单价及已作废投放的成本写给了种鱼。仅清理已证实的错误派生值。
            db.update("""
                    UPDATE zk_fish_operation_log SET fish_price=NULL, biology_cost=NULL
                    WHERE tenant_id=1 AND dept_id=121 AND pond_id=368 AND log_type='-2.4' AND deleted=0
                      AND log_day BETWEEN '2026-12-05' AND '2026-12-29' AND batch_number='CGRK2026120802'
                      AND fish_price=4.50 AND biology_cost=360
                    """);
            db.update("""
                    UPDATE zk_fish_operation_log l JOIN zk_pond_fish_detail d
                      ON d.tenant_id=l.tenant_id AND d.dept_id=l.dept_id AND d.pond_id=l.pond_id
                     AND d.deleted=0 AND d.id BETWEEN 3291 AND 3354 AND d.add_type='-2'
                     AND DATE(d.create_time)=l.log_day
                    SET l.batch_number=d.batch_number, l.fish_types=d.fish_types,
                        l.fish_spec=d.fish_spec, l.product_no=d.product_no, l.pond_scale=50,
                        l.fish_price=IF(l.pond_id IN (364,365) AND l.fish_price IN (10.17,7.33),NULL,l.fish_price),
                        l.biology_cost=IF(l.pond_id IN (364,365) AND l.biology_cost IN (184000,220000),NULL,l.biology_cost)
                    WHERE l.tenant_id=1 AND l.dept_id=121 AND l.deleted=0 AND l.log_type='-2.4'
                      AND l.pond_id IN (364,365,368) AND l.product_no='P1796088276182'
                    """);
            db.update("""
                    UPDATE zk_fish_operation_log SET batch_number=NULL,fish_types=NULL,product_no=NULL,fish_spec='种鱼'
                    WHERE tenant_id=1 AND dept_id=121 AND pond_id=368 AND log_type='-2.4' AND deleted=0
                      AND log_day BETWEEN '2026-12-05' AND '2026-12-29' AND batch_number='CGRK2026120802'
                      AND (fish_types='4' OR fish_types IS NULL)
                    """);
            // 单品种的存塘缓存与已盘点的鱼数对齐，不改变存塘主数量或采购数量。
            db.update("""
                    UPDATE zk_pond_fish SET detail_json=JSON_SET(detail_json,'$.detailJson[0].fishNum',fish_num)
                    WHERE tenant_id=1 AND dept_id=121 AND deleted=0 AND id IN (873,875,877,879,910)
                      AND pond_id IN (355,356,357,364,365) AND JSON_LENGTH(detail_json,'$.detailJson')=1
                      AND JSON_UNQUOTE(JSON_EXTRACT(detail_json,'$.detailJson[0].fishType'))=fish_types
                      AND JSON_EXTRACT(detail_json,'$.detailJson[0].fishNum')<>fish_num
                    """);
        } else if (old != 0) {
            throw new IllegalStateException("回填记录已改变，停止并回滚");
        }
        expect("种鱼待核实",7,"SELECT COUNT(*) FROM zk_pond_fish_detail WHERE " + RACEWAY
                + " AND pond_id=368 AND batch_number IS NULL AND product_no IS NULL AND fish_types IS NULL"
                + " AND supplier_id IS NULL AND fish_spec='种鱼' AND remark LIKE '%来源待核实%'");
        expect("跑道池4来源",57,"SELECT COUNT(*) FROM zk_pond_fish_detail WHERE " + RACEWAY
                + " AND pond_id IN(364,365) AND product_no='P1796088707571' AND fish_types='3' AND fish_spec='52'");
        expect("采购批次投入数","CGRK2026120305:6000,CGRK2026120802:14000","""
                SELECT GROUP_CONCAT(CONCAT(batch_number,':',n) ORDER BY batch_number)
                FROM (SELECT batch_number,SUM(fish_num) n FROM zk_pond_fish_detail
                      WHERE tenant_id=1 AND dept_id=121 AND deleted=0 AND add_type='1'
                        AND pond_id IN(364,365,368) GROUP BY batch_number) b
                """);
        expect("有效明细结存",STOCK,"SELECT GROUP_CONCAT(CONCAT(pond_id,':',n) ORDER BY pond_id) FROM "
                + "(SELECT pond_id,SUM(IF(add_type IN ('1','2'),fish_num,-fish_num)) n FROM zk_pond_fish_detail WHERE "
                + SCOPE + " GROUP BY pond_id) b");
        expect("死亡数量",3722,"SELECT SUM(fish_num) FROM zk_pond_fish_detail WHERE " + SCOPE
                + " AND add_type='-2' AND create_time>='2026-12-01' AND create_time<'2026-12-26'");
        snapshots.refreshToday(1L, PONDS);
        expect("当日存量快照",STOCK,"SELECT GROUP_CONCAT(CONCAT(pond_id,':',fish_num) ORDER BY pond_id) FROM "
                + "zk_pond_fish_type WHERE " + SCOPE + " AND static_year=YEAR(CURRENT_DATE) "
                + "AND static_month=MONTH(CURRENT_DATE) AND static_day=DAY(CURRENT_DATE)");
    }
}
