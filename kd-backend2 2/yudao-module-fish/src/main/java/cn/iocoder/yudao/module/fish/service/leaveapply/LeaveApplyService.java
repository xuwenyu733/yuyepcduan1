package cn.iocoder.yudao.module.fish.service.leaveapply;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class LeaveApplyService {
    private final JdbcTemplate jdbc;

    public LeaveApplyService(DataSource source) {
        this.jdbc = new JdbcTemplate(source);
    }

    private long tenantId() {
        Long tid = TenantContextHolder.getTenantId();
        return tid != null ? tid : 1L;
    }

    private Long loginUserId() {
        var user = SecurityFrameworkUtils.getLoginUser();
        return user == null ? null : user.getId();
    }

    private String creator() {
        Long id = loginUserId();
        return id == null ? "" : String.valueOf(id);
    }

    private String nextApplyNo() {
        String prefix = "LZ" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        Long cnt = jdbc.queryForObject(
                "SELECT COUNT(*) FROM zk_leave_apply WHERE tenant_id=? AND apply_no LIKE ?",
                Long.class, tenantId(), prefix + "%");
        return prefix + String.format("%04d", (cnt == null ? 0 : cnt) + 1);
    }

    private static String s(Object v, int max) {
        if (v == null) return "";
        String t = String.valueOf(v).trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static Date toSqlDate(Object v) {
        if (v == null || String.valueOf(v).isBlank()) return null;
        String t = String.valueOf(v).trim();
        if (t.length() >= 10) t = t.substring(0, 10);
        return Date.valueOf(LocalDate.parse(t));
    }

    private Map<String, Object> row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", rs.getLong("id"));
        m.put("applyNo", rs.getString("apply_no"));
        m.put("applicantName", rs.getString("applicant_name"));
        m.put("deptName", rs.getString("dept_name"));
        m.put("postName", rs.getString("post_name"));
        m.put("leaveType", rs.getString("leave_type"));
        Date ed = rs.getDate("entry_date");
        Date ld = rs.getDate("expected_leave_date");
        m.put("entryDate", ed == null ? null : ed.toString());
        m.put("expectedLeaveDate", ld == null ? null : ld.toString());
        m.put("reason", rs.getString("reason"));
        m.put("handoverNote", rs.getString("handover_note"));
        m.put("status", rs.getInt("status"));
        m.put("approveRemark", rs.getString("approve_remark"));
        m.put("createTime", rs.getTimestamp("create_time") == null ? null : rs.getTimestamp("create_time").toString());
        m.put("updateTime", rs.getTimestamp("update_time") == null ? null : rs.getTimestamp("update_time").toString());
        return m;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long create(Map<String, Object> body) {
        String applicant = s(body.get("applicantName"), 64);
        if (applicant.isEmpty()) throw new ServiceException(400, "请填写申请人");
        String leaveType = s(body.get("leaveType"), 32);
        if (leaveType.isEmpty()) throw new ServiceException(400, "请选择离职类型");
        String reason = s(body.get("reason"), 1000);
        if (reason.isEmpty()) throw new ServiceException(400, "请填写离职原因");
        Date leaveDate = toSqlDate(body.get("expectedLeaveDate"));
        if (leaveDate == null) throw new ServiceException(400, "请填写预计离职日期");

        String applyNo = nextApplyNo();
        long tid = tenantId();
        Long uid = loginUserId();
        String creator = creator();
        var key = new GeneratedKeyHolder();
        jdbc.update(conn -> {
            PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO zk_leave_apply (apply_no,applicant_name,dept_name,post_name,leave_type," +
                            "entry_date,expected_leave_date,reason,handover_note,status,user_id,tenant_id,creator,updater) " +
                            "VALUES (?,?,?,?,?,?,?,?,?,0,?,?,?,?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, applyNo);
            ps.setString(2, applicant);
            ps.setString(3, s(body.get("deptName"), 128));
            ps.setString(4, s(body.get("postName"), 64));
            ps.setString(5, leaveType);
            ps.setDate(6, toSqlDate(body.get("entryDate")));
            ps.setDate(7, leaveDate);
            ps.setString(8, reason);
            ps.setString(9, s(body.get("handoverNote"), 1000));
            if (uid == null) ps.setObject(10, null); else ps.setLong(10, uid);
            ps.setLong(11, tid);
            ps.setString(12, creator);
            ps.setString(13, creator);
            return ps;
        }, key);
        Number id = key.getKey();
        return id == null ? null : id.longValue();
    }

    public Map<String, Object> page(int pageNo, int pageSize, String applicantName, Integer status) {
        if (pageNo < 1) pageNo = 1;
        if (pageSize < 1 || pageSize > 100) pageSize = 10;
        long tid = tenantId();
        StringBuilder where = new StringBuilder(" WHERE tenant_id=? AND deleted=b'0'");
        List<Object> args = new ArrayList<>();
        args.add(tid);
        if (applicantName != null && !applicantName.isBlank()) {
            where.append(" AND applicant_name LIKE ?");
            args.add("%" + applicantName.trim() + "%");
        }
        if (status != null) {
            where.append(" AND status=?");
            args.add(status);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM zk_leave_apply" + where, Long.class, args.toArray());
        int offset = (pageNo - 1) * pageSize;
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(offset);
        pageArgs.add(pageSize);
        List<Map<String, Object>> list = jdbc.query(
                "SELECT * FROM zk_leave_apply" + where + " ORDER BY id DESC LIMIT ?,?",
                this::row, pageArgs.toArray());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("total", total == null ? 0 : total);
        return result;
    }

    public Map<String, Object> get(long id) {
        List<Map<String, Object>> rows = jdbc.query(
                "SELECT * FROM zk_leave_apply WHERE id=? AND tenant_id=? AND deleted=b'0'",
                this::row, id, tenantId());
        if (rows.isEmpty()) throw new ServiceException(404, "离职申请不存在");
        return rows.get(0);
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(long id, Map<String, Object> body) {
        Map<String, Object> cur = get(id);
        int st = ((Number) cur.get("status")).intValue();
        if (st != 0) throw new ServiceException(400, "仅待审批申请可修改");
        jdbc.update(
                "UPDATE zk_leave_apply SET applicant_name=?,dept_name=?,post_name=?,leave_type=?," +
                        "entry_date=?,expected_leave_date=?,reason=?,handover_note=?,updater=? " +
                        "WHERE id=? AND tenant_id=? AND deleted=b'0'",
                s(body.get("applicantName"), 64),
                s(body.get("deptName"), 128),
                s(body.get("postName"), 64),
                s(body.get("leaveType"), 32),
                toSqlDate(body.get("entryDate")),
                toSqlDate(body.get("expectedLeaveDate")),
                s(body.get("reason"), 1000),
                s(body.get("handoverNote"), 1000),
                creator(),
                id, tenantId());
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(long id) {
        get(id);
        jdbc.update("UPDATE zk_leave_apply SET deleted=b'1', updater=? WHERE id=? AND tenant_id=?",
                creator(), id, tenantId());
    }

    @Transactional(rollbackFor = Exception.class)
    public void approve(long id, int status, String remark) {
        if (status != 1 && status != 2) throw new ServiceException(400, "审批状态无效");
        Map<String, Object> cur = get(id);
        if (((Number) cur.get("status")).intValue() != 0) throw new ServiceException(400, "该申请已审批");
        jdbc.update(
                "UPDATE zk_leave_apply SET status=?, approve_remark=?, updater=? WHERE id=? AND tenant_id=? AND deleted=b'0'",
                status, s(remark, 500), creator(), id, tenantId());
    }
}
