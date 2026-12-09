package cn.iocoder.yudao.module.fish.controller.admin.leaveapply;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.fish.service.leaveapply.LeaveApplyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 离职申请")
@RestController
@RequestMapping("/fish/leave-apply")
@Validated
public class LeaveApplyController {

    @Resource
    private LeaveApplyService leaveApplyService;

    @PostMapping("/create")
    @Operation(summary = "创建离职申请")
    @PreAuthorize("@fishManagementScope.hasMenuPermission('pl:leave-apply:create')")
    public CommonResult<Long> create(@RequestBody Map<String, Object> body) {
        return success(leaveApplyService.create(body));
    }

    @PutMapping("/update")
    @Operation(summary = "更新离职申请")
    @PreAuthorize("@fishManagementScope.hasMenuPermission('pl:leave-apply:update')")
    public CommonResult<Boolean> update(@RequestBody Map<String, Object> body) {
        Object idObj = body.get("id");
        if (idObj == null) return success(false);
        leaveApplyService.update(Long.parseLong(String.valueOf(idObj)), body);
        return success(true);
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除离职申请")
    @PreAuthorize("@fishManagementScope.hasMenuPermission('pl:leave-apply:delete')")
    public CommonResult<Boolean> delete(@RequestParam("id") Long id) {
        leaveApplyService.delete(id);
        return success(true);
    }

    @GetMapping("/get")
    @Operation(summary = "获得离职申请")
    @PreAuthorize("@fishManagementScope.hasMenuPermission('pl:leave-apply:query')")
    public CommonResult<Map<String, Object>> get(@RequestParam("id") Long id) {
        return success(leaveApplyService.get(id));
    }

    @GetMapping("/page")
    @Operation(summary = "获得离职申请分页")
    @PreAuthorize("@fishManagementScope.hasMenuPermission('pl:leave-apply:query')")
    public CommonResult<Map<String, Object>> page(@RequestParam(defaultValue = "1") int pageNo,
                                                   @RequestParam(defaultValue = "10") int pageSize,
                                                   @RequestParam(required = false) String applicantName,
                                                   @RequestParam(required = false) Integer status) {
        return success(leaveApplyService.page(pageNo, pageSize, applicantName, status));
    }

    @PutMapping("/approve")
    @Operation(summary = "审批离职申请")
    @PreAuthorize("@fishManagementScope.hasMenuPermission('pl:leave-apply:update')")
    public CommonResult<Boolean> approve(@RequestBody Map<String, Object> body) {
        long id = Long.parseLong(String.valueOf(body.get("id")));
        int status = Integer.parseInt(String.valueOf(body.get("status")));
        String remark = body.get("approveRemark") == null ? "" : String.valueOf(body.get("approveRemark"));
        leaveApplyService.approve(id, status, remark);
        return success(true);
    }
}
