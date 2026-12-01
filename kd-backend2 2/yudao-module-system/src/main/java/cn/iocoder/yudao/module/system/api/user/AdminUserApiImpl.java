package cn.iocoder.yudao.module.system.api.user;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjUtil;
import cn.iocoder.yudao.framework.common.exception.CommonException;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.module.system.api.dept.dto.DeptRespDTO;
import cn.iocoder.yudao.module.system.api.user.dto.AdminUserRespDTO;
import cn.iocoder.yudao.module.system.convert.user.UserConvert;
import cn.iocoder.yudao.module.system.dal.dataobject.dept.DeptDO;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.RoleDO;
import cn.iocoder.yudao.module.system.dal.dataobject.user.AdminUserDO;
import cn.iocoder.yudao.module.system.dal.mysql.permission.RoleMapper;
import cn.iocoder.yudao.module.system.service.dept.DeptService;
import cn.iocoder.yudao.module.system.service.permission.RoleService;
import cn.iocoder.yudao.module.system.service.user.AdminUserService;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertSet;

/**
 * Admin 用户 API 实现类
 *
 * @author 芋道源码
 */
@Service
public class AdminUserApiImpl implements AdminUserApi {

    private static final Logger log = LoggerFactory.getLogger(AdminUserApiImpl.class);

    @Resource
    private AdminUserService userService;
    @Resource
    private DeptService deptService;
    @Resource
    private RoleService roleService;
    @Autowired
    private RoleMapper roleMapper;

    @Override
    public AdminUserRespDTO getUser(Long id) {
        // 1. 获取用户信息
        AdminUserDO user = userService.getUser(id);
        if(user == null) {
            throw new CommonException(403, String.format("当前用户:%s已被删除，请联系系统运维人员",id));
        }
        // 2. 获取当前部门信息（缺失时不抛错：避免 BPM 审批/候选人解析被脏数据卡死）
        DeptDO dept = user.getDeptId() != null ? deptService.getDept(user.getDeptId()) : null;
        AdminUserRespDTO adminUserRespDTO = BeanUtils.toBean(user, AdminUserRespDTO.class);
        List<Long> deptIds = Collections.emptyList();
        if (dept != null) {
            deptIds = deptService.getSonDeptIdsByParentId(dept.getId());
            adminUserRespDTO.setDept(BeanUtils.toBean(dept, DeptRespDTO.class));
        } else {
            // 常见原因：用户未分配部门，或部门 tenant_id 与用户不一致导致租户拦截查不到
            log.warn("[getUser][userId({}) nickname({}) deptId({}) 无有效部门，返回空部门范围]",
                    id, user.getNickname(), user.getDeptId());
        }
        List<RoleDO> roles = roleMapper.getRoleByUserId(id);
        if(!org.springframework.util.CollectionUtils.isEmpty(roles)) {
            String roleCodes = roles.stream().map(obj -> obj.getCode()).collect(Collectors.joining(","));
            adminUserRespDTO.setRoleCodes(roleCodes);
        }
        adminUserRespDTO.setDeptIds(deptIds);
        return adminUserRespDTO;
    }

    @Override
    public List<AdminUserRespDTO> getUserListBySubordinate(Long id) {
        // 1.1 获取用户负责的部门
        List<DeptDO> depts = deptService.getDeptListByLeaderUserId(id);
        if (CollUtil.isEmpty(depts)) {
            return Collections.emptyList();
        }
        // 1.2 获取所有子部门
        Set<Long> deptIds = convertSet(depts, DeptDO::getId);
        List<DeptDO> childDeptList = deptService.getChildDeptList(deptIds);
        if (CollUtil.isNotEmpty(childDeptList)) {
            deptIds.addAll(convertSet(childDeptList, DeptDO::getId));
        }

        // 2. 获取部门对应的用户信息
        List<AdminUserDO> users = userService.getUserListByDeptIds(deptIds);
        users.removeIf(item -> ObjUtil.equal(item.getId(), id)); // 排除自己
        return BeanUtils.toBean(users, AdminUserRespDTO.class);
    }

    @Override
    public List<AdminUserRespDTO> getUserList(Collection<Long> ids) {
        return DataPermissionUtils.executeIgnore(() -> { // 禁用数据权限。原因是，一般基于指定 id 的 API 查询，都是数据拼接为主
            List<AdminUserDO> users = userService.getUserList(ids);
            return BeanUtils.toBean(users, AdminUserRespDTO.class);
        });
    }

    @Override
    public List<AdminUserRespDTO> getUserListByDeptIds(Collection<Long> deptIds) {
        List<AdminUserDO> users = userService.getUserListByDeptIds(deptIds);
        return BeanUtils.toBean(users, AdminUserRespDTO.class);
    }

    @Override
    public List<AdminUserRespDTO> getUserListByPostIds(Collection<Long> postIds) {
        List<AdminUserDO> users = userService.getUserListByPostIds(postIds);
        return BeanUtils.toBean(users, AdminUserRespDTO.class);
    }

    @Override
    public void validateUserList(Collection<Long> ids) {
        userService.validateUserList(ids);
    }

}
