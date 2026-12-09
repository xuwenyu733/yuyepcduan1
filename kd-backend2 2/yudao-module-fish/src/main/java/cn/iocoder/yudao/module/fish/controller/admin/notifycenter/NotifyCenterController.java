package cn.iocoder.yudao.module.fish.controller.admin.notifycenter;

import cn.iocoder.yudao.framework.apilog.core.annotation.ApiAccessLog;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.fish.service.notifycenter.NotifyCenterService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.*;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 统一通知中心")
@RestController
@RequestMapping("/fish/notify-center")
@Validated
public class NotifyCenterController {

    @Resource
    private NotifyCenterService notifyCenterService;

    @GetMapping("/unread-list")
    @Operation(summary = "获取聚合未读通知列表（含巡检/投喂任务、待审批任务、各项报警、站内信）")
    @ApiAccessLog(enable = false)
    public CommonResult<List<Map<String, Object>>> getUnreadList(
            @RequestParam(name = "size", defaultValue = "50") Integer size) {
        return success(notifyCenterService.getAggregatedList(false, size != null ? size : 50));
    }

    @GetMapping("/unread-count")
    @Operation(summary = "获取聚合未读通知数量")
    @ApiAccessLog(enable = false)
    public CommonResult<Long> getUnreadCount() {
        return success(notifyCenterService.getUnreadCount());
    }

    @GetMapping("/my-page")
    @Operation(summary = "获取我的全部通知分页（支持已读/未读筛选）")
    public CommonResult<Map<String, Object>> getMyPage(
            @RequestParam(name = "pageNo", defaultValue = "1") Integer pageNo,
            @RequestParam(name = "pageSize", defaultValue = "10") Integer pageSize,
            @RequestParam(name = "readStatus", required = false) Boolean readStatus,
            @RequestParam(name = "createTime", required = false) List<String> createTime) {
        return success(notifyCenterService.getMyPage(
                pageNo != null ? pageNo : 1,
                pageSize != null ? pageSize : 10,
                readStatus,
                createTime));
    }

    @PutMapping("/mark-read")
    @Operation(summary = "标记指定通知为已读")
    @SuppressWarnings("unchecked")
    public CommonResult<Boolean> markRead(@RequestBody(required = false) Map<String, Object> body,
                                          @RequestParam(name = "notifyKeys", required = false) List<String> queryKeys,
                                          @RequestParam(name = "ids", required = false) List<Long> queryIds) {
        List<String> keys = new ArrayList<>();
        List<Long> ids = new ArrayList<>();
        if (queryKeys != null) keys.addAll(queryKeys);
        if (queryIds != null) ids.addAll(queryIds);
        if (body != null) {
            Object bk = body.get("notifyKeys");
            if (bk instanceof Collection) {
                for (Object o : (Collection<Object>) bk) {
                    if (o != null) keys.add(o.toString());
                }
            }
            Object bi = body.get("ids");
            if (bi instanceof Collection) {
                for (Object o : (Collection<Object>) bi) {
                    if (o instanceof Number) {
                        ids.add(((Number) o).longValue());
                    } else if (o != null) {
                        try {
                            ids.add(Long.parseLong(o.toString()));
                        } catch (NumberFormatException ignored) {
                            keys.add(o.toString());
                        }
                    }
                }
            }
        }
        notifyCenterService.markRead(keys, ids);
        return success(Boolean.TRUE);
    }

    @PutMapping("/mark-all-read")
    @Operation(summary = "标记全部通知为已读")
    public CommonResult<Boolean> markAllRead() {
        notifyCenterService.markAllRead();
        return success(Boolean.TRUE);
    }
}
