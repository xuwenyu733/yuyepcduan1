package cn.iocoder.yudao.module.system.api.user.dto;

import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.framework.common.util.easy.StringUtil;
import cn.iocoder.yudao.module.system.api.dept.dto.DeptRespDTO;
import lombok.Data;

import java.util.List;
import java.util.Set;

/**
 * Admin 用户 Response DTO
 *
 * @author 芋道源码
 */
@Data
public class AdminUserRespDTO {

    /**
     * 用户ID
     */
    private Long id;
    private String username;
    /**
     * 用户昵称
     */
    private String nickname;
    /**
     * 用户邮箱
     */
    private String email;
    /**
     * 帐号状态
     *
     * 枚举 {@link CommonStatusEnum}
     */
    private Integer status;

    /**
     * 部门ID
     */
    private Long deptId;
    private List<Long> deptIds;
    /**
     * 部门
     */
    private DeptRespDTO dept;
    /**
     * 岗位编号数组
     */
    private Set<Long> postIds;
    /**
     * 手机号码
     */
    private String mobile;
    /**
     * 用户头像
     */
    private String avatar;

    private String roleCodes;

    /**
     * 是否按「部门范围」检索。按逗号拆分后精确匹配角色码，避免 {@code super_admin} 被 {@code contains("admin")} 误伤。
     * 超管返回 false：不走部门收窄（全量由调用方 / QueryUtil2 单独放行）。
     */
    public Boolean userDeptIdsSearch() {
        if (StringUtil.isEmpty(roleCodes)) {
            return false;
        }
        java.util.Set<String> codeSet = java.util.Arrays.stream(roleCodes.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(java.util.stream.Collectors.toSet());
        if (codeSet.contains("super_admin")) {
            return false;
        }
        return codeSet.contains("fzr")
                || codeSet.contains("admin")
                || codeSet.contains("ke_admin")
                || codeSet.contains("负责人")
                || codeSet.contains("财务")
                || codeSet.contains("kede_caiwu")
                || codeSet.contains("kede_group_leader");
    }

}
