package cn.iocoder.yudao.module.fish.utils;

import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.system.api.user.dto.AdminUserRespDTO;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * @创建人 lr
 * @描述 按角色精确匹配做数据范围过滤（勿用 String.contains，否则 super_admin 会误命中 admin）
 */
public class QueryUtil2<T> {

    public static List<String> roles = Arrays.asList("admin", "fzr", "yy", "ke_admin", "kede_group_leader", "kede_caiwu");

    public void filterQuery(LambdaQueryWrapperX<T> queryWrapper, AdminUserRespDTO adminUserRespDTO,
                            SFunction<T, ?> userIdP, SFunction<T, ?> deptIdP) {
        String raw = adminUserRespDTO.getRoleCodes();
        if (raw == null || raw.trim().isEmpty()) {
            queryWrapper.eq(userIdP, adminUserRespDTO.getId());
            return;
        }
        Set<String> codeSet = Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
        // 超管看全量
        if (codeSet.contains("super_admin")) {
            return;
        }
        boolean isManager = roles.stream().anyMatch(codeSet::contains);
        if (isManager) {
            queryWrapper.in(deptIdP, adminUserRespDTO.getDeptIds());
        } else {
            queryWrapper.eq(userIdP, adminUserRespDTO.getId());
        }
    }

}
