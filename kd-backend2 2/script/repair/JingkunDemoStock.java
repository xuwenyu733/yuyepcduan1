import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.schedule.SyncPondFishTypeSchedule;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Objects;

/**
 * 京昆 2026-12-29 本地开发库专用。仅在历史对账完成后，为 6 系统的两次进鱼建立同一个模拟批次。
 * 默认演练回滚。不会调用审批、支付、外部系统或改动原有采购订单。
 */
public class JingkunDemoStock {
    private static final String BATCH = "CGRK2026120592";
    private static final String PRODUCT = "P2026120536801";
    private static final String NAME = "大西洋鲑种鱼（模拟）";
    private static final String NOTE = "开发模拟数据 · 跑道池6系统1号池 · 同批分两次投放 · 不计价";
    private static final String POND = "tenant_id=1 AND dept_id=121 AND deleted=0 AND pond_id=368";
    private final JdbcTemplate db;
    private final SyncPondFishTypeSchedule snapshots;

    public static void main(String[] args) {
        boolean apply = args.length == 1 && "--apply-demo".equals(args[0]);
        if (args.length > 0 && !apply) throw new IllegalArgumentException("无参数演练，--apply-demo 写入本地开发库");
        var ds = new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/yudao1?serverTimezone=Asia/Shanghai",
                Objects.requireNonNull(System.getenv("DB_USER")), Objects.requireNonNull(System.getenv("DB_PASSWORD")));
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var task = new JingkunDemoStock(ds, tx);
        tx.executeWithoutResult(status -> {
            task.run();
            if (!apply) status.setRollbackOnly();
        });
        System.out.println(apply ? "模拟批次验证通过，事务已提交" : "模拟批次验证通过，演练已回滚");
    }

    private JingkunDemoStock(DriverManagerDataSource ds, TransactionTemplate tx) {
        db = new JdbcTemplate(ds);
        snapshots = new SyncPondFishTypeSchedule(null,ds,tx);
    }

    private void check(String name, long expected, String query, Object... args) {
        Long actual = db.queryForObject(query, Long.class, args);
        if (actual == null || actual != expected) {
            throw new IllegalStateException(name + " 校验失败，期望 " + expected + " 实得 " + actual);
        }
        System.out.println(name + " = " + actual);
    }

    private long insert(String sql, Object... args) {
        if (db.update(sql,args) != 1) throw new IllegalStateException("插入行数异常");
        return db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private void run() {
        db.queryForObject("SELECT id FROM system_tenant WHERE id=1 FOR UPDATE", Long.class);
        db.queryForObject("""
                SELECT id FROM zk_pond WHERE id=368 AND tenant_id=1 AND dept_id=121 AND deleted=0
                  AND pond_detail_num='跑道池6系统-1号池' AND pond_system_id=34 AND fish_num=221 FOR UPDATE
                """,Long.class);
        db.queryForObject("SELECT id FROM zk_pond_fish WHERE " + POND
                + " AND id=912 AND fish_num=221 AND push_fish_num=231 AND dead_fish_num=10 FOR UPDATE",Long.class);
        db.queryForList("SELECT id FROM zk_pond_fish_detail WHERE " + POND + " FOR UPDATE");
        check("原始投放和死亡行数",7,"SELECT COUNT(*) FROM zk_pond_fish_detail WHERE "+POND);
        check("原始死亡数",10,"SELECT SUM(fish_num) FROM zk_pond_fish_detail WHERE "+POND+" AND add_type='-2'");
        check("原有跑道池4投放数",14000,"""
                SELECT SUM(fish_num) FROM zk_pond_fish_detail WHERE tenant_id=1 AND dept_id=121 AND deleted=0
                AND pond_id IN (364,365) AND batch_number='CGRK2026120802' AND add_type='1'
                """);
        int done = db.queryForObject("SELECT COUNT(*) FROM erp_product WHERE tenant_id=1 AND dept_id=121 "
                + "AND deleted=0 AND product_no=? AND name=? AND remark=?", Integer.class,PRODUCT,NAME,NOTE);
        if (done == 0) {
            check("待补模拟来源",7,"SELECT COUNT(*) FROM zk_pond_fish_detail WHERE "+POND+"""
                     AND batch_number IS NULL AND fish_types IS NULL AND product_no IS NULL AND fish_spec='种鱼'
                     AND id BETWEEN 3348 AND 3354 AND remark LIKE '%来源待核实%'
                     AND ((id=3348 AND add_type='1' AND fish_num=40 AND DATE(create_time)='2026-12-05')
                       OR (id=3351 AND add_type='2' AND fish_num=191 AND DATE(create_time)='2026-12-19')
                       OR (add_type='-2' AND id NOT IN(3348,3351)))
                    """);
            check("空主档",1,"SELECT COUNT(*) FROM zk_pond WHERE id=368 AND COALESCE(batch_number,'')=''");
            check("空存塘来源",1,"SELECT COUNT(*) FROM zk_pond_fish WHERE id=912 AND batch_number IS NULL AND fish_types IS NULL");
            check("编号冲突",0,"""
                    SELECT (SELECT COUNT(*) FROM erp_product WHERE product_no=? OR bar_code=?)
                      +(SELECT COUNT(*) FROM erp_purchase_order WHERE no='CGDD2026120591')
                      +(SELECT COUNT(*) FROM erp_purchase_in WHERE no IN ('CGRK2026120591','CGRK2026120592'))
                      +(SELECT COUNT(*) FROM erp_purchase_in_items WHERE relation_order_no IN ('CGRK2026120591','CGRK2026120592'))
                      +(SELECT COUNT(*) FROM zk_pond_fish WHERE batch_number=?)
                      +(SELECT COUNT(*) FROM zk_pond_fish_detail WHERE batch_number=?)
                    """, PRODUCT,PRODUCT,BATCH,BATCH);
            check("库房及供应商参考",1,"""
                    SELECT COUNT(*) FROM erp_purchase_in h JOIN erp_purchase_in_items i ON i.in_id=h.id
                    JOIN erp_supplier s ON s.id=h.supplier_id AND s.deleted=0 AND s.tenant_id=h.tenant_id
                    WHERE h.tenant_id=1 AND h.dept_id=121 AND h.id=143 AND h.account_id=208 AND h.supplier_id=2060
                      AND i.warehouse_id=211 AND i.relation_order_no='CGRK2026120802' AND h.deleted=0 AND i.deleted=0
                    """);
            createDemoBatch();
        }
        verify();
    }

    private void createDemoBatch() {
        long product=insert("""
                INSERT INTO erp_product
                  (name,bar_code,category_id,unit_id,status,standard,remark,purchase_price,product_brand,fish_types,
                   product_no,tenant_id,dept_id,user_id,creator,updater)
                VALUES(?,?,7,3,0,'种鱼',?,0,'模拟','3',?,1,121,180,'180','180')
                """,NAME,PRODUCT,NOTE,PRODUCT);
        long order=insert("""
                INSERT INTO erp_purchase_order
                  (no,status,supplier_id,account_id,order_time,total_count,total_price,total_product_price,total_tax_price,
                   discount_percent,discount_price,deposit_price,in_count,return_count,remark,tenant_id,dept_id,user_id,creator,updater)
                VALUES('CGDD2026120591',20,2060,208,'2026-12-05 08:00:00',231,0,0,0,0,0,0,231,0,?,1,121,180,'180','180')
                """,NOTE);
        long orderItem=insert("""
                INSERT INTO erp_purchase_order_items
                  (order_id,product_id,product_unit_id,product_price,count,total_price,tax_percent,tax_price,
                   in_count,return_count,gift_num,standard,remark,tenant_id,dept_id,user_id,creator,updater)
                VALUES(?,?,3,0,231,0,0,0,231,0,0,'种鱼',?,1,121,180,'180','180')
                """,order,product,NOTE);
        long receipt=insert("""
                INSERT INTO erp_purchase_in
                  (no,status,supplier_id,account_id,in_time,order_id,order_no,total_count,total_price,payment_price,
                   total_product_price,total_tax_price,discount_percent,discount_price,other_price,remark,
                   tenant_id,dept_id,user_id,creator,updater)
                VALUES('CGRK2026120591',20,2060,208,'2026-12-05 09:00:00',?,'CGDD2026120591',231,0,0,0,0,0,0,0,
                       ?,1,121,180,'180','180')
                """,order,NOTE);
        long batch=insert("""
                INSERT INTO erp_purchase_in_items
                  (in_id,order_item_id,warehouse_id,product_id,product_unit_id,product_price,count,total_price,tax_percent,
                   tax_price,remark,tenant_id,purchase_in_no,relation_order_no,remaining_inventory,product_name,
                   product_brand,supplier_name,product_no,sync_to_cost_status,category_id,supplier_id,dept_id,user_id,
                   gift_num,standard,creator,updater)
                VALUES(?,?,211,?,3,0,231,0,0,0,?,1,'CGRK2026120591',?,0,?,'模拟','大西洋鲑苗种厂',?,0,7,2060,121,180,0,'种鱼','180','180')
                """,receipt,orderItem,product,NOTE,BATCH,NAME,PRODUCT);
        // 本系统的库存流水记录采购入库，投放余量另记在入库明细。没有付款或销售。
        insert("""
                INSERT INTO erp_stock(product_id,warehouse_id,count,tenant_id,dept_id,user_id,creator,updater)
                VALUES(?,211,231,1,121,180,'180','180')
                """,product);
        insert("""
                INSERT INTO erp_stock_record(product_id,warehouse_id,count,total_count,biz_type,biz_id,biz_item_id,
                    biz_no,remark,tenant_id,dept_id,user_id,creator,updater)
                VALUES(?,211,231,231,70,?,?,'CGRK2026120591',?,1,121,180,'180','180')
                """,product,receipt,batch,NOTE);
        db.update("UPDATE zk_pond SET batch_number=? WHERE tenant_id=1 AND dept_id=121 AND id=368 AND deleted=0",BATCH);
        db.update("""
                UPDATE zk_pond_fish pf JOIN zk_pond p ON p.id=pf.pond_id AND p.tenant_id=pf.tenant_id
                SET pf.batch_number=?,pf.fish_types='3',pf.workshop_id=p.workshop_id,pf.workshop_name=p.workshop_name,
                    pf.pond_detail_num=p.pond_detail_num,pf.pond_num=p.pond_num,pf.pond_name=p.pond_name,
                    pf.pond_system_name=p.pond_system_name,
                    pf.detail_json=JSON_OBJECT('detailJson',JSON_ARRAY(JSON_OBJECT('fishName',?,'fishNum',pf.fish_num,
                        'fishSpec','种鱼','fishType','3','productNo',?)))
                WHERE pf.id=912 AND pf.pond_id=368 AND pf.tenant_id=1 AND pf.dept_id=121 AND pf.deleted=0
                """,BATCH,NAME,PRODUCT);
        insert("""
                INSERT INTO zk_pond_fish (pond_id,batch_number,fish_types,fish_num,push_fish_num,dead_fish_num,
                    split_add_num,split_reduce_num,sale_fish_num,tenant_id,dept_id,user_id,creator,updater)
                VALUES(NULL,?,'3',221,231,10,0,0,0,1,121,180,'180','180')
                """,BATCH);
        db.update("""
                UPDATE zk_pond_fish_detail
                SET batch_number=?,fish_types='3',product_no=?,fish_name=?,supplier_id=2060,supplier='大西洋鲑苗种厂',
                    add_type=IF(id=3351,'1',add_type),
                    remark=CONCAT(IF(id=3351,'新进191尾种鱼，作为同批第二次投放',SUBSTRING_INDEX(remark,'；',1)),
                                  '；开发模拟批次',?)
                WHERE tenant_id=1 AND dept_id=121 AND pond_id=368 AND deleted=0 AND id BETWEEN 3348 AND 3354
                """,BATCH,PRODUCT,NAME,BATCH);
        db.update("""
                UPDATE zk_fish_operation_log
                SET batch_number=?,fish_types='3',product_no=?,fish_spec='种鱼',fish_price=0,biology_cost=0,
                    push_fish_num=IF(log_day<'2026-12-19',40,231)
                WHERE tenant_id=1 AND dept_id=121 AND pond_id=368 AND log_type='-2.4' AND deleted=0
                  AND log_day>='2026-12-05' AND batch_number IS NULL AND fish_types IS NULL
                """,BATCH,PRODUCT);
        snapshots.refreshToday(1L,List.of(368L));
    }

    private void verify() {
        check("已关联模拟采购",1,"""
                SELECT COUNT(*) FROM erp_purchase_in_items i
                JOIN erp_purchase_in h ON h.id=i.in_id AND h.tenant_id=i.tenant_id AND h.status=20 AND h.deleted=0
                JOIN erp_purchase_order o ON o.id=h.order_id AND o.no=h.order_no AND o.status=20 AND o.deleted=0
                JOIN erp_purchase_order_items d ON d.id=i.order_item_id AND d.order_id=o.id AND d.product_id=i.product_id
                JOIN erp_product p ON p.id=i.product_id AND p.product_no=i.product_no AND p.deleted=0
                JOIN erp_stock_record s ON s.biz_id=h.id AND s.biz_item_id=i.id AND s.product_id=p.id AND s.deleted=0
                JOIN erp_stock k ON k.product_id=p.id AND k.warehouse_id=i.warehouse_id AND k.deleted=0
                WHERE i.tenant_id=1 AND i.dept_id=121 AND i.deleted=0 AND i.relation_order_no=? AND p.product_no=?
                  AND i.count=231 AND i.remaining_inventory=0 AND s.count=231 AND k.count=231 AND p.fish_types='3'
                """,BATCH,PRODUCT);
        check("两次投放合计",231,"SELECT SUM(fish_num) FROM zk_pond_fish_detail WHERE "+POND+" AND add_type='1' AND batch_number=?",BATCH);
        check("存塘与批次存量",2,"""
                SELECT COUNT(*) FROM zk_pond_fish WHERE tenant_id=1 AND dept_id=121 AND deleted=0
                 AND (pond_id=368 OR pond_id IS NULL) AND batch_number=? AND fish_types='3'
                 AND fish_num=221 AND dead_fish_num=10 AND push_fish_num=231
                """,BATCH);
        check("进鱼及死亡明细",7,"SELECT COUNT(*) FROM zk_pond_fish_detail WHERE "+POND+" AND batch_number=? AND product_no=? AND fish_spec='种鱼' AND fish_types='3'",BATCH,PRODUCT);
        check("未关联的按池记录",0,"SELECT COUNT(*) FROM zk_fish_operation_log WHERE "+POND
                +" AND log_type='-2.4' AND log_day>='2026-12-05' AND NOT (batch_number<=>? AND fish_types<=>'3' AND fish_spec<=>'种鱼')",BATCH);
        check("当日快照",221,"SELECT SUM(fish_num) FROM zk_pond_fish_type WHERE "+POND+" AND batch_number=? AND fish_type='3' "
                +"AND fish_spec='种鱼' AND static_year=YEAR(CURRENT_DATE) AND static_month=MONTH(CURRENT_DATE) AND static_day=DAY(CURRENT_DATE)",BATCH);
        check("京昆总尾数",49735,"SELECT SUM(fish_num) FROM zk_pond WHERE deleted=0 AND tenant_id=1 AND dept_id=121");
    }
}
