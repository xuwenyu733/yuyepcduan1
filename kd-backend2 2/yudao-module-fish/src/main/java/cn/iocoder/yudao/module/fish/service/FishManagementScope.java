package cn.iocoder.yudao.module.fish.service;

import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.MenuDO;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.RoleDO;
import cn.iocoder.yudao.module.system.service.permission.MenuService;
import cn.iocoder.yudao.module.system.service.permission.RoleService;
import cn.iocoder.yudao.module.system.service.permission.PermissionService;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import java.util.Collections;
import java.util.stream.Collectors;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import cn.iocoder.yudao.module.system.dal.dataobject.dept.DeptDO;
import cn.iocoder.yudao.module.system.service.dept.DeptService;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

@Component
public class FishManagementScope {
    private final PermissionApi permissions;
    private final DeptService departments;

    private final RoleService roles;
    private final MenuService menus;
    private final PermissionService rolePermissions;

    public FishManagementScope(PermissionApi permissions, DeptService departments, RoleService roles,
                               MenuService menus, PermissionService rolePermissions) {
        this.roles = roles;
        this.menus = menus;
        this.rolePermissions = rolePermissions;
        this.permissions = permissions;
        this.departments = departments;
    }

    /** 和登录菜单使用相同的启用规则，单独遗留的按钮授权不能打开缺失的上级页面。 */
    public boolean hasMenuPermission(String... required) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        if (userId == null) return false;
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        String key = FishManagementScope.class.getName() + ":" + TenantContextHolder.getTenantId() + ":" + userId;
        Object cached = request == null ? null : request.getAttribute(key, RequestAttributes.SCOPE_REQUEST);
        Set<?> actions;
        if (cached instanceof Set<?> saved) {
            actions = saved;
        } else {
            Set<Long> roleIds = rolePermissions.getUserRoleIdListByUserIdFromCache(userId);
            Set<Long> enabled = roleIds.isEmpty() ? Collections.emptySet() : roles.getRoleListFromCache(roleIds).stream()
                    .filter(role -> Objects.equals(role.getStatus(), 0)).map(RoleDO::getId).collect(Collectors.toSet());
            actions = enabled.isEmpty() ? Collections.emptySet() :
                    menus.filterDisableMenus(menus.getMenuList(rolePermissions.getRoleMenuListByRoleId(enabled)))
                            .stream().map(MenuDO::getPermission).collect(Collectors.toSet());
            if (request != null) request.setAttribute(key, actions, RequestAttributes.SCOPE_REQUEST);
        }
        for (String permission : required) if (actions.contains(permission)) return true;
        return false;
    }

    public boolean hasManagementRole(long userId) {
        return permissions.hasAnyRoles(userId, "super_admin", "admin", "tenant_admin", "ke_admin",
                "kede_group_leader", "fzr", "jdfzr", "base_leader", "workshop_leader");
    }

    public Set<Long> ledDepartments(long userId) {
        Set<Long> ids = new HashSet<>();
        for (DeptDO dept : departments.getDeptListByLeaderUserId(userId)) {
            if (!Objects.equals(dept.getStatus(), 0)) continue;
            ids.add(dept.getId());
            ids.addAll(departments.getChildDeptIdListFromCache(dept.getId()));
        }
        return ids;
    }

    /**
     * 基地/车间负责人可见部门：
     * - system_dept.leader_user_id 负责的部门及下级；
     * - 具备负责人角色但未挂 leader_user_id 时，按本人所属部门及下级兜底。
     */
    public Set<Long> managedDepartmentIds(long userId, Long ownDeptId) {
        Set<Long> ids = new HashSet<>(ledDepartments(userId));
        if (hasManagementRole(userId) && ownDeptId != null) {
            ids.add(ownDeptId);
            ids.addAll(departments.getChildDeptIdListFromCache(ownDeptId));
        }
        ids.remove(null);
        return ids;
    }

    public boolean isSupervisor(long userId) {
        return hasManagementRole(userId) || !ledDepartments(userId).isEmpty();
    }
}
