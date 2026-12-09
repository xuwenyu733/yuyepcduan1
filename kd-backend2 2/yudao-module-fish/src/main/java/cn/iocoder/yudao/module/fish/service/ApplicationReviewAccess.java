package cn.iocoder.yudao.module.fish.service;

import cn.iocoder.yudao.framework.common.biz.system.permission.dto.DeptDataPermissionRespDTO;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.*;

/** 离职、转正的列表、详情和审批待办共用同一套申请人及审批范围。 */
@Component
public class ApplicationReviewAccess {
    public enum Form {
        LEAVE("zk_leave_apply", "pl:leave-apply"), TRANSFER("zk_transfer_apply", "pl:transfer-apply");
        final String table;
        final String permission;
        Form(String table, String permission) {
            this.table = table;
            this.permission = permission;
        }
    }

    private final JdbcTemplate jdbc;
    private final PermissionApi permissions;
    private final FishManagementScope management;

    public ApplicationReviewAccess(DataSource source, PermissionApi permissions, FishManagementScope management) {
        this.jdbc = new JdbcTemplate(source);
        this.permissions = permissions;
        this.management = management;
    }

    private record Selection(String sql, List<Object> args, long userId) {}

    private Selection select(Form form, boolean pendingApprovals) {
        Long uid = SecurityFrameworkUtils.getLoginUserId();
        if (uid == null) throw new ServiceException(403, "请登录后查看申请");
        List<Object> args = new ArrayList<>();
        args.add(TenantContextHolder.getRequiredTenantId());
        String owner = "COALESCE(a.user_id, u.id)";
        String sql = " FROM " + form.table + " a LEFT JOIN system_users u ON u.tenant_id=a.tenant_id AND " +
                "u.id=COALESCE(a.user_id,CASE WHEN a.creator REGEXP '^[0-9]{1,19}$' THEN CAST(a.creator AS UNSIGNED) END)" +
                " WHERE a.tenant_id=? AND a.deleted=0 AND (";
        if (!pendingApprovals) {
            sql += owner + "=? OR ";
            args.add(uid);
        }
        String review = "1=0";
        if (management.hasMenuPermission(form.permission + ":query")
                && management.hasMenuPermission(form.permission + ":update")) {
            boolean manager = management.hasManagementRole(uid);
            Set<Long> allowed = new HashSet<>();
            boolean all = false;
            if (manager) {
                DeptDataPermissionRespDTO scope = permissions.getDeptDataPermission(uid);
                all = Boolean.TRUE.equals(scope.getAll());
                if (scope.getDeptIds() != null) allowed.addAll(scope.getDeptIds());
            } else {
                allowed.addAll(management.ledDepartments(uid));
            }
            allowed.remove(null);
            if (all || !allowed.isEmpty()) {
                // 申请人只能经办自己的申请，审批由另一位具备权限的人执行。
                review = "(" + owner + " IS NULL OR " + owner + "<>?)";
                args.add(uid);
                if (!all) {
                    review += " AND u.dept_id IN (" + String.join(",", Collections.nCopies(allowed.size(), "?")) + ")";
                    args.addAll(allowed);
                }
            }
        }
        return new Selection(sql + review + ")", args, uid);
    }

    private RowMapper<Map<String, Object>> withActions(RowMapper<Map<String, Object>> mapper, long uid) {
        return (rs, index) -> {
            Map<String, Object> row = mapper.mapRow(rs, index);
            boolean own = Objects.equals(rs.getObject("owner_id", Long.class), uid);
            boolean pending = rs.getInt("status") == 0;
            row.put("canEdit", own && pending);
            row.put("canDelete", own);
            row.put("canApprove", !own && pending);
            return row;
        };
    }

    public Map<String, Object> page(Form form, int pageNo, int pageSize, String applicant, Integer status,
                                    RowMapper<Map<String, Object>> mapper) {
        Selection selection = select(form, false);
        String sql = selection.sql();
        List<Object> args = selection.args();
        if (applicant != null && !applicant.isBlank()) {
            sql += " AND a.applicant_name LIKE ?";
            args.add("%" + applicant.trim() + "%");
        }
        if (status != null) {
            sql += " AND a.status=?";
            args.add(status);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + sql, Long.class, args.toArray());
        int limit = pageSize >= 1 && pageSize <= 100 ? pageSize : 10;
        args.add(limit);
        args.add((long) (Math.max(1, pageNo) - 1) * limit);
        List<Map<String, Object>> rows = jdbc.query("SELECT a.*,COALESCE(a.user_id,u.id) AS owner_id" + sql +
                " ORDER BY a.id DESC LIMIT ? OFFSET ?", withActions(mapper, selection.userId()), args.toArray());
        return Map.of("list", rows, "total", total == null ? 0L : total);
    }

    public Map<String, Object> get(Form form, long id, boolean lock, RowMapper<Map<String, Object>> mapper) {
        Selection selection = select(form, false);
        selection.args().add(id);
        List<Map<String, Object>> rows = jdbc.query("SELECT a.*,COALESCE(a.user_id,u.id) AS owner_id" +
                selection.sql() + " AND a.id=?" + (lock ? " FOR UPDATE" : ""),
                withActions(mapper, selection.userId()), selection.args().toArray());
        if (rows.isEmpty()) throw new ServiceException(404, "申请不存在或不在可查看范围内");
        return rows.get(0);
    }

    public List<Map<String, Object>> pending(Form form) {
        Selection selection = select(form, true);
        String date = form == Form.LEAVE ? "a.expected_leave_date,a.leave_type" : "a.expected_regular_date";
        return jdbc.queryForList("SELECT a.id,a.applicant_name,a.create_time," + date + selection.sql() +
                " AND a.status=0 ORDER BY a.id DESC", selection.args().toArray());
    }
}
