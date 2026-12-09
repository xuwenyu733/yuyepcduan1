package cn.iocoder.yudao.module.fish.service.notifycenter;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.datapermission.core.annotation.DataPermission;
import cn.iocoder.yudao.framework.redis.core.PlusRedisService;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.system.dal.dataobject.notify.NotifyMessageDO;
import cn.iocoder.yudao.module.system.service.notify.NotifyMessageService;
import com.alibaba.fastjson.JSON;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 统一通知中心聚合服务：
 * 聚合站内信、上级下发的巡检/投喂/待办任务、待审批事项（流程待办/离职/转正/请假/采购/用药）、以及各项报警，
 * 并返回可直接跳转的前端路由 targetUrl。
 */
@Service
@Slf4j
public class NotifyCenterService {

    private static final String READ_KEY_PREFIX = "notify:center:read:%d:%d";
    private static final long READ_EXPIRE_SECONDS = TimeUnit.DAYS.toSeconds(30);

    private final JdbcTemplate jdbc;

    @Resource
    private NotifyMessageService notifyMessageService;

    @Resource
    private PlusRedisService plusRedisService;

    public NotifyCenterService(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    private long currentTenantId() {
        Long tid = TenantContextHolder.getTenantId();
        return tid != null ? tid : 1L;
    }

    private Long currentUserId() {
        return SecurityFrameworkUtils.getLoginUserId();
    }

    private String redisReadKey(long tenantId, long userId) {
        return String.format(READ_KEY_PREFIX, tenantId, userId);
    }

    private Set<String> loadReadKeys(long tenantId, long userId) {
        try {
            List<String> arr = plusRedisService.selectArr(redisReadKey(tenantId, userId), String.class);
            if (arr != null) {
                return new HashSet<>(arr);
            }
        } catch (Exception e) {
            log.debug("读取通知已读缓存失败: {}", e.getMessage());
        }
        return new HashSet<>();
    }

    private void saveReadKeys(long tenantId, long userId, Set<String> keys) {
        if (keys == null) {
            return;
        }
        try {
            List<String> list = new ArrayList<>(keys);
            if (list.size() > 2000) {
                list = list.subList(list.size() - 2000, list.size());
            }
            plusRedisService.insertStr(redisReadKey(tenantId, userId), JSON.toJSONString(list), READ_EXPIRE_SECONDS);
        } catch (Exception e) {
            log.warn("写入通知已读缓存失败: {}", e.getMessage());
        }
    }

    /**
     * 解析当前用户角色与可见部门范围（含本部门、子部门、以及担任负责人的基地/部门及其子部门）
     */
    private UserScope resolveUserScope(long tenantId, long userId) {
        UserScope scope = new UserScope();
        scope.userId = userId;
        scope.tenantId = tenantId;
        try {
            List<Map<String, Object>> users = jdbc.queryForList(
                    "SELECT id, nickname, dept_id FROM system_users WHERE id = ? AND deleted = b'0'",
                    userId);
            if (!users.isEmpty()) {
                Object d = users.get(0).get("dept_id");
                if (d instanceof Number) {
                    scope.userDeptId = ((Number) d).longValue();
                }
                scope.nickname = Objects.toString(users.get(0).get("nickname"), "");
            }

            List<Map<String, Object>> roles = jdbc.queryForList(
                    "SELECT sr.code, sr.data_scope, sr.data_scope_dept_ids " +
                            "FROM system_user_role sur " +
                            "INNER JOIN system_role sr ON sr.id = sur.role_id " +
                            "WHERE sur.user_id = ? AND sur.deleted = b'0' AND sr.deleted = b'0' AND sr.status = 0",
                    userId);
            for (Map<String, Object> r : roles) {
                String code = Objects.toString(r.get("code"), "").trim().toLowerCase();
                if (!code.isEmpty()) {
                    scope.roleCodes.add(code);
                }
                Object dsObj = r.get("data_scope");
                int ds = dsObj instanceof Number ? ((Number) dsObj).intValue() : 0;
                if (ds == 1) {
                    scope.allScope = true;
                }
            }

            if (scope.roleCodes.contains("super_admin")
                    || scope.roleCodes.contains("tenant_admin")
                    || scope.roleCodes.contains("admin")) {
                scope.allScope = true;
                scope.approver = true;
            }
            if (scope.roleCodes.contains("ke_admin")
                    || scope.roleCodes.contains("kede_group_leader")
                    || scope.roleCodes.contains("fzr")) {
                scope.approver = true;
            }
            if ((scope.roleCodes.contains("ke_admin") || scope.roleCodes.contains("kede_caiwu"))
                    && (scope.userDeptId == null || scope.userDeptId == 100L)) {
                scope.allScope = true;
            }

            // 加载租户全部未删除部门，展开子部门与负责人部门
            List<Map<String, Object>> allDepts = jdbc.queryForList(
                    "SELECT id, parent_id, leader_user_id FROM system_dept WHERE deleted = b'0'");
            Set<Long> seedDepts = new HashSet<>();
            if (scope.userDeptId != null && scope.userDeptId > 0) {
                seedDepts.add(scope.userDeptId);
            }
            for (Map<String, Object> d : allDepts) {
                Object lid = d.get("leader_user_id");
                Object idObj = d.get("id");
                if (lid instanceof Number && idObj instanceof Number && ((Number) lid).longValue() == userId) {
                    seedDepts.add(((Number) idObj).longValue());
                    scope.approver = true;
                    scope.deptLeader = true;
                }
            }

            if (!seedDepts.isEmpty()) {
                scope.deptIds.addAll(expandChildDepts(allDepts, seedDepts));
            }
        } catch (Exception e) {
            log.warn("解析通知中心用户数据范围异常: {}", e.getMessage());
        }
        return scope;
    }

    private Set<Long> expandChildDepts(List<Map<String, Object>> allDepts, Set<Long> roots) {
        Set<Long> result = new HashSet<>(roots);
        boolean added = true;
        int guard = 0;
        while (added && guard++ < 15) {
            added = false;
            for (Map<String, Object> d : allDepts) {
                Object idObj = d.get("id");
                Object pidObj = d.get("parent_id");
                if (idObj instanceof Number && pidObj instanceof Number) {
                    long id = ((Number) idObj).longValue();
                    long pid = ((Number) pidObj).longValue();
                    if (result.contains(pid) && !result.contains(id)) {
                        result.add(id);
                        added = true;
                    }
                }
            }
        }
        return result;
    }

    @DataPermission(enable = false)
    public List<Map<String, Object>> getAggregatedList(boolean includeRead, int maxSize) {
        Long userId = currentUserId();
        if (userId == null) {
            return Collections.emptyList();
        }
        long tenantId = currentTenantId();
        UserScope scope = resolveUserScope(tenantId, userId);
        Set<String> readKeys = loadReadKeys(tenantId, userId);

        List<Map<String, Object>> items = new ArrayList<>();
        Set<String> dedupSignatures = new HashSet<>();

        // 1. 原有站内信 system_notify_message
        collectStationMessages(scope, readKeys, includeRead, items, dedupSignatures);

        // 2. 上级下发的巡检任务、投喂任务及其他待执行任务 (zk_task + zk_scheduling)
        collectDispatchedTasks(scope, readKeys, includeRead, items, dedupSignatures);

        // 3. 需要审批的任务 (BPM 待办 + 离职申请 + 转正申请 + 请假管理 + 采购申请 + 用药申请)
        collectPendingApprovals(scope, readKeys, includeRead, items, dedupSignatures);

        // 4. 各项未处理报警 (zk_device_alarm 设备/水质/鱼类/人员 + zk_pond_warn)
        collectActiveAlarms(scope, readKeys, includeRead, items, dedupSignatures);

        // 排序：未读优先 -> 紧急程度（urgent > priority > normal）-> 时间倒序
        items.sort((a, b) -> {
            boolean ra = Boolean.TRUE.equals(a.get("readStatus"));
            boolean rb = Boolean.TRUE.equals(b.get("readStatus"));
            if (ra != rb) {
                return ra ? 1 : -1;
            }
            int ua = urgencyRank(Objects.toString(a.get("urgency"), "normal"));
            int ub = urgencyRank(Objects.toString(b.get("urgency"), "normal"));
            if (ua != ub) {
                return Integer.compare(ub, ua);
            }
            long ta = toEpochMillis(a.get("createTime"));
            long tb = toEpochMillis(b.get("createTime"));
            return Long.compare(tb, ta);
        });

        if (maxSize > 0 && items.size() > maxSize) {
            return new ArrayList<>(items.subList(0, maxSize));
        }
        return items;
    }

    @DataPermission(enable = false)
    public long getUnreadCount() {
        return getAggregatedList(false, 200).size();
    }

    @DataPermission(enable = false)
    public Map<String, Object> getMyPage(int pageNo, int pageSize, Boolean readStatus, List<String> createTimeRange) {
        if (pageNo < 1) pageNo = 1;
        if (pageSize < 1 || pageSize > 200) pageSize = 10;

        boolean includeRead = readStatus == null || Boolean.TRUE.equals(readStatus);
        List<Map<String, Object>> all = getAggregatedList(includeRead, 500);

        Long startMs = null;
        Long endMs = null;
        if (createTimeRange != null && createTimeRange.size() >= 2) {
            startMs = parseDateTimeMs(createTimeRange.get(0));
            endMs = parseDateTimeMs(createTimeRange.get(1));
        }
        final Long fStart = startMs;
        final Long fEnd = endMs;

        List<Map<String, Object>> filtered = all.stream().filter(item -> {
            if (readStatus != null) {
                boolean itemRead = Boolean.TRUE.equals(item.get("readStatus"));
                if (readStatus != itemRead) {
                    return false;
                }
            }
            if (fStart != null && fEnd != null) {
                long ts = toEpochMillis(item.get("createTime"));
                if (ts < fStart || ts > fEnd) {
                    return false;
                }
            }
            return true;
        }).collect(Collectors.toList());

        int total = filtered.size();
        int from = Math.min((pageNo - 1) * pageSize, total);
        int to = Math.min(from + pageSize, total);

        Map<String, Object> page = new LinkedHashMap<>();
        page.put("list", filtered.subList(from, to));
        page.put("total", total);
        return page;
    }

    @DataPermission(enable = false)
    public void markRead(List<String> notifyKeys, List<Long> messageIds) {
        Long userId = currentUserId();
        if (userId == null) {
            return;
        }
        long tenantId = currentTenantId();
        Set<String> readKeys = loadReadKeys(tenantId, userId);
        List<Long> dbMsgIds = new ArrayList<>();
        if (messageIds != null) {
            for (Long id : messageIds) {
                if (id != null && id > 0) {
                    dbMsgIds.add(id);
                    readKeys.add("MSG:" + id);
                }
            }
        }
        if (notifyKeys != null) {
            for (String key : notifyKeys) {
                if (StringUtils.isBlank(key)) continue;
                String trimmed = key.trim();
                readKeys.add(trimmed);
                if (trimmed.startsWith("MSG:")) {
                    try {
                        long mid = Long.parseLong(trimmed.substring(4));
                        if (mid > 0) dbMsgIds.add(mid);
                    } catch (NumberFormatException ignored) {
                    }
                } else if (StringUtils.isNumeric(trimmed)) {
                    try {
                        long mid = Long.parseLong(trimmed);
                        if (mid > 0) {
                            dbMsgIds.add(mid);
                            readKeys.add("MSG:" + mid);
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        if (!dbMsgIds.isEmpty()) {
            try {
                notifyMessageService.updateNotifyMessageRead(dbMsgIds, userId, UserTypeEnum.ADMIN.getValue());
            } catch (Exception e) {
                log.warn("更新站内信已读状态失败: {}", e.getMessage());
            }
        }
        saveReadKeys(tenantId, userId, readKeys);
    }

    @DataPermission(enable = false)
    public void markAllRead() {
        Long userId = currentUserId();
        if (userId == null) {
            return;
        }
        long tenantId = currentTenantId();
        List<Map<String, Object>> unread = getAggregatedList(false, 500);
        Set<String> readKeys = loadReadKeys(tenantId, userId);
        for (Map<String, Object> item : unread) {
            String key = Objects.toString(item.get("notifyKey"), "");
            if (!key.isEmpty()) {
                readKeys.add(key);
            }
        }
        try {
            notifyMessageService.updateAllNotifyMessageRead(userId, UserTypeEnum.ADMIN.getValue());
        } catch (Exception e) {
            log.warn("全部站内信标记已读失败: {}", e.getMessage());
        }
        saveReadKeys(tenantId, userId, readKeys);
    }

    private void collectStationMessages(UserScope scope, Set<String> readKeys, boolean includeRead,
                                        List<Map<String, Object>> out, Set<String> dedup) {
        try {
            String sql = "SELECT id, template_code, template_nickname, template_content, template_type, " +
                    "read_status, read_time, create_time, notice_url " +
                    "FROM system_notify_message " +
                    "WHERE deleted = b'0' AND tenant_id = ? AND user_id = ? AND user_type = ? " +
                    (includeRead ? "" : "AND read_status = b'0' ") +
                    "ORDER BY id DESC LIMIT 60";
            List<Map<String, Object>> rows = jdbc.queryForList(
                    sql, scope.tenantId, scope.userId, UserTypeEnum.ADMIN.getValue());
            for (Map<String, Object> r : rows) {
                Long id = ((Number) r.get("id")).longValue();
                String key = "MSG:" + id;
                boolean isRead = toBoolean(r.get("read_status")) || readKeys.contains(key);
                if (!includeRead && isRead) continue;

                String content = cleanText(Objects.toString(r.get("template_content"), ""));
                if (content.isEmpty()) continue;
                String sig = "CONTENT:" + content;
                if (!dedup.add(sig)) continue;

                String rawUrl = Objects.toString(r.get("notice_url"), "").trim();
                String targetUrl = !rawUrl.isEmpty() ? rawUrl : inferTargetUrlFromText(content);
                String categoryLabel = inferCategoryLabelFromText(content, "站内通知");
                String urgency = inferUrgencyFromText(content, "normal");

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", id);
                item.put("notifyKey", key);
                item.put("sourceType", "station");
                item.put("categoryLabel", categoryLabel);
                item.put("templateNickname", defaultIfBlank(Objects.toString(r.get("template_nickname"), ""), "系统通知"));
                item.put("templateContent", content);
                item.put("templateType", r.get("template_type") != null ? r.get("template_type") : 2);
                item.put("templateCode", Objects.toString(r.get("template_code"), ""));
                item.put("urgency", urgency);
                item.put("readStatus", isRead);
                item.put("readTime", toEpochMillisOrNull(r.get("read_time")));
                item.put("createTime", toEpochMillis(r.get("create_time")));
                item.put("noticeUrl", targetUrl);
                item.put("targetUrl", targetUrl);
                out.add(item);
            }
        } catch (Exception e) {
            log.warn("聚合站内信失败: {}", e.getMessage());
        }
    }

    private void collectDispatchedTasks(UserScope scope, Set<String> readKeys, boolean includeRead,
                                        List<Map<String, Object>> out, Set<String> dedup) {
        try {
            // 仅无归属部门且非超管时，不展示跨部门任务
            if (!scope.allScope && scope.deptIds.isEmpty()) {
                return;
            }
            StringBuilder sql = new StringBuilder(
                    "SELECT t.id, t.task_name, t.task_content, t.task_point, t.task_type, t.status, " +
                            "t.scheduling_id, t.task_config_ids, t.priority, t.user_id, t.user_name, " +
                            "t.creator, t.create_time, su.nickname AS creator_name " +
                            "FROM zk_task t " +
                            "LEFT JOIN system_users su ON CAST(su.id AS CHAR) = t.creator AND su.deleted = b'0' " +
                            "WHERE t.deleted = b'0' AND t.tenant_id = ? AND t.status IN ('0', '1', '2') ");
            List<Object> args = new ArrayList<>();
            args.add(scope.tenantId);

            if (scope.allScope) {
                // 超管优先看指派给自己或全厂最新待办任务
            } else if (scope.approver && !scope.deptIds.isEmpty()) {
                sql.append("AND (t.user_id = ? OR t.dept_id IN (")
                        .append(joinLongs(scope.deptIds))
                        .append(")) ");
                args.add(scope.userId);
            } else {
                sql.append("AND t.user_id = ? ");
                args.add(scope.userId);
            }
            sql.append("ORDER BY CASE WHEN t.user_id = ? THEN 0 ELSE 1 END, t.id DESC LIMIT 30");
            args.add(scope.userId);

            List<Map<String, Object>> rows = jdbc.queryForList(sql.toString(), args.toArray());
            for (Map<String, Object> r : rows) {
                Long id = ((Number) r.get("id")).longValue();
                String key = "TASK:" + id;
                boolean isRead = readKeys.contains(key);
                if (!includeRead && isRead) continue;

                String taskName = cleanText(Objects.toString(r.get("task_name"), ""));
                String rawContent = Objects.toString(r.get("task_content"), "");
                String plainContent = stripHtml(rawContent);
                String taskConfigIds = Objects.toString(r.get("task_config_ids"), "").trim();
                Object schedulingId = r.get("scheduling_id");
                String combined = taskName + " " + plainContent;

                // 若任务是由报警自动生成的工单，仍归类清晰并跳任务页或巡检页
                String categoryLabel;
                String targetUrl = "/task/zk-task?taskId=" + id;
                if (combined.matches(".*[投喂|喂料|饲喂|饵料].*") && (combined.contains("投喂") || combined.contains("喂料") || combined.contains("饲喂"))) {
                    categoryLabel = "投喂任务";
                } else if (!taskConfigIds.isEmpty() || schedulingId != null
                        || combined.contains("巡检") || combined.contains("巡查") || combined.contains("点检")) {
                    categoryLabel = "巡检任务";
                } else {
                    categoryLabel = "下发任务";
                }

                String status = Objects.toString(r.get("status"), "1");
                String statusLabel = "2".equals(status) ? "待完成" : "待接收";
                String assignee = Objects.toString(r.get("user_name"), "").trim();
                String point = cleanText(Objects.toString(r.get("task_point"), ""));
                String summary = "【" + categoryLabel + "·" + statusLabel + "】" + defaultIfBlank(taskName, "未命名任务");
                if (!point.isEmpty() && !summary.contains(point)) {
                    summary += "（" + point + "）";
                } else if (!assignee.isEmpty() && !Objects.equals(toLong(r.get("user_id")), scope.userId)) {
                    summary += "（执行人：" + assignee + "）";
                }

                String sig = "TASK_SIG:" + summary;
                if (!dedup.add(sig)) continue;

                String taskType = Objects.toString(r.get("task_type"), "");
                String prio = Objects.toString(r.get("priority"), "").toLowerCase();
                String urgency = ("1".equals(taskType) || "urgent".equals(prio) || combined.contains("紧急"))
                        ? "urgent" : "priority";

                String sender = defaultIfBlank(
                        Objects.toString(r.get("creator_name"), ""),
                        defaultIfBlank(Objects.toString(r.get("creator"), ""), "上级派发"));
                if (StringUtils.isNumeric(sender)) {
                    sender = "上级派发";
                }

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", id);
                item.put("notifyKey", key);
                item.put("sourceType", "task");
                item.put("categoryLabel", categoryLabel);
                item.put("templateNickname", sender);
                item.put("templateContent", summary);
                item.put("templateType", 1);
                item.put("urgency", urgency);
                item.put("readStatus", isRead);
                item.put("createTime", toEpochMillis(r.get("create_time")));
                item.put("noticeUrl", targetUrl);
                item.put("targetUrl", targetUrl);
                out.add(item);
            }

            // 补充排班巡检计划（若排班表中有启用但尚未出现在上方任务的巡检项）
            StringBuilder schedSql = new StringBuilder(
                    "SELECT s.id, s.scheduling_name, s.scheduling_content, s.scheduling_time, s.user_name, " +
                            "s.create_time, su.nickname AS creator_name " +
                            "FROM zk_scheduling s " +
                            "LEFT JOIN system_users su ON CAST(su.id AS CHAR) = s.creator AND su.deleted = b'0' " +
                            "WHERE s.deleted = b'0' AND s.tenant_id = ? AND s.status = '1' ");
            List<Object> schedArgs = new ArrayList<>();
            schedArgs.add(scope.tenantId);
            if (!scope.allScope) {
                schedSql.append("AND (s.user_id = ? OR FIND_IN_SET(?, IFNULL(s.user_id_str, '')) > 0");
                schedArgs.add(scope.userId);
                schedArgs.add(String.valueOf(scope.userId));
                if (scope.approver && !scope.deptIds.isEmpty()) {
                    schedSql.append(" OR s.dept_id IN (").append(joinLongs(scope.deptIds)).append(")");
                }
                schedSql.append(") ");
            }
            schedSql.append("ORDER BY s.id DESC LIMIT 8");
            List<Map<String, Object>> schedRows = jdbc.queryForList(schedSql.toString(), schedArgs.toArray());
            for (Map<String, Object> s : schedRows) {
                Long sid = ((Number) s.get("id")).longValue();
                String key = "SCHED:" + sid;
                boolean isRead = readKeys.contains(key);
                if (!includeRead && isRead) continue;

                String sName = cleanText(Objects.toString(s.get("scheduling_name"), ""));
                String sTime = cleanText(Objects.toString(s.get("scheduling_time"), ""));
                String content = "【巡检排班】" + defaultIfBlank(sName, "日常巡检任务")
                        + (sTime.isEmpty() ? "" : "（巡检时段：" + sTime + "）");
                if (!dedup.add("SCHED_SIG:" + sName)) continue;

                String sender = defaultIfBlank(Objects.toString(s.get("creator_name"), ""), "排班下发");
                String targetUrl = "/keyshow/InspectionList";

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", sid);
                item.put("notifyKey", key);
                item.put("sourceType", "inspection");
                item.put("categoryLabel", "巡检任务");
                item.put("templateNickname", sender);
                item.put("templateContent", content);
                item.put("templateType", 1);
                item.put("urgency", "normal");
                item.put("readStatus", isRead);
                item.put("createTime", toEpochMillis(s.get("create_time")));
                item.put("noticeUrl", targetUrl);
                item.put("targetUrl", targetUrl);
                out.add(item);
            }
        } catch (Exception e) {
            log.warn("聚合下发任务通知失败: {}", e.getMessage());
        }
    }

    private void collectPendingApprovals(UserScope scope, Set<String> readKeys, boolean includeRead,
                                         List<Map<String, Object>> out, Set<String> dedup) {
        // 3.1 Flowable BPM 待我审批 (act_ru_task)
        try {
            String bpmSql = "SELECT rt.ID_ AS task_id, rt.NAME_ AS task_name, rt.PROC_INST_ID_ AS proc_inst_id, " +
                    "rt.CREATE_TIME_ AS create_time, hp.NAME_ AS proc_name, su.nickname AS starter_name " +
                    "FROM act_ru_task rt " +
                    "LEFT JOIN act_hi_procinst hp ON hp.PROC_INST_ID_ = rt.PROC_INST_ID_ " +
                    "LEFT JOIN system_users su ON CAST(su.id AS CHAR) = hp.START_USER_ID_ AND su.deleted = b'0' " +
                    "WHERE rt.ASSIGNEE_ = ? " +
                    "ORDER BY rt.CREATE_TIME_ DESC LIMIT 20";
            List<Map<String, Object>> bpmRows = jdbc.queryForList(bpmSql, String.valueOf(scope.userId));
            for (Map<String, Object> r : bpmRows) {
                String taskId = Objects.toString(r.get("task_id"), "");
                if (taskId.isEmpty()) continue;
                String key = "BPM:" + taskId;
                boolean isRead = readKeys.contains(key);
                if (!includeRead && isRead) continue;

                String procInstId = Objects.toString(r.get("proc_inst_id"), "");
                String procName = defaultIfBlank(Objects.toString(r.get("proc_name"), ""), "流程审批");
                String taskName = defaultIfBlank(Objects.toString(r.get("task_name"), ""), "待办审批");
                String starter = defaultIfBlank(Objects.toString(r.get("starter_name"), ""), "申请人");
                String content = "【待我审批】" + procName + "（节点：" + taskName + "）";
                if (!dedup.add("BPM_SIG:" + procInstId + ":" + taskId)) continue;

                String targetUrl = !procInstId.isEmpty()
                        ? "/bpm/process-instance/detail?id=" + procInstId
                        : "/apply/todo";

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", taskId);
                item.put("notifyKey", key);
                item.put("sourceType", "approval");
                item.put("categoryLabel", "待办审批");
                item.put("templateNickname", starter);
                item.put("templateContent", content);
                item.put("templateType", 1);
                item.put("urgency", "priority");
                item.put("readStatus", isRead);
                item.put("createTime", toEpochMillis(r.get("create_time")));
                item.put("noticeUrl", targetUrl);
                item.put("targetUrl", targetUrl);
                out.add(item);
            }
        } catch (Exception e) {
            log.debug("查询BPM待办任务跳过: {}", e.getMessage());
        }

        // 3.2 离职申请待审批 (zk_leave_apply status = 0)
        if (scope.approver || scope.allScope) {
            try {
                List<Map<String, Object>> leaveRows = jdbc.queryForList(
                        "SELECT id, apply_no, applicant_name, dept_name, leave_type, expected_leave_date, create_time " +
                                "FROM zk_leave_apply WHERE tenant_id = ? AND deleted = b'0' AND status = 0 " +
                                "ORDER BY id DESC LIMIT 15",
                        scope.tenantId);
                for (Map<String, Object> r : leaveRows) {
                    Long id = ((Number) r.get("id")).longValue();
                    String key = "LEAVE_APPLY:" + id;
                    boolean isRead = readKeys.contains(key);
                    if (!includeRead && isRead) continue;

                    String applicant = defaultIfBlank(Objects.toString(r.get("applicant_name"), ""), "员工");
                    String leaveType = defaultIfBlank(Objects.toString(r.get("leave_type"), ""), "离职");
                    String leaveDate = Objects.toString(r.get("expected_leave_date"), "");
                    String content = "【待审批·离职申请】" + applicant + " 提交了" + leaveType + "申请"
                            + (leaveDate.isEmpty() || "null".equals(leaveDate) ? "" : "（预计离职：" + leaveDate + "）");
                    String targetUrl = "/hr/leave-apply?status=0&applyId=" + id;

                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", id);
                    item.put("notifyKey", key);
                    item.put("sourceType", "approval");
                    item.put("categoryLabel", "待办审批");
                    item.put("templateNickname", applicant);
                    item.put("templateContent", content);
                    item.put("templateType", 1);
                    item.put("urgency", "priority");
                    item.put("readStatus", isRead);
                    item.put("createTime", toEpochMillis(r.get("create_time")));
                    item.put("noticeUrl", targetUrl);
                    item.put("targetUrl", targetUrl);
                    out.add(item);
                }
            } catch (Exception e) {
                log.debug("查询离职申请待办跳过: {}", e.getMessage());
            }

            // 3.3 转正申请待审批 (zk_transfer_apply status = 0)
            try {
                List<Map<String, Object>> transferRows = jdbc.queryForList(
                        "SELECT id, apply_no, applicant_name, dept_name, expected_regular_date, create_time " +
                                "FROM zk_transfer_apply WHERE tenant_id = ? AND deleted = b'0' AND status = 0 " +
                                "ORDER BY id DESC LIMIT 15",
                        scope.tenantId);
                for (Map<String, Object> r : transferRows) {
                    Long id = ((Number) r.get("id")).longValue();
                    String key = "TRANSFER_APPLY:" + id;
                    boolean isRead = readKeys.contains(key);
                    if (!includeRead && isRead) continue;

                    String applicant = defaultIfBlank(Objects.toString(r.get("applicant_name"), ""), "员工");
                    String regDate = Objects.toString(r.get("expected_regular_date"), "");
                    String content = "【待审批·转正申请】" + applicant + " 提交了转正申请"
                            + (regDate.isEmpty() || "null".equals(regDate) ? "" : "（预计转正：" + regDate + "）");
                    String targetUrl = "/hr/transfer-apply?status=0&applyId=" + id;

                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", id);
                    item.put("notifyKey", key);
                    item.put("sourceType", "approval");
                    item.put("categoryLabel", "待办审批");
                    item.put("templateNickname", applicant);
                    item.put("templateContent", content);
                    item.put("templateType", 1);
                    item.put("urgency", "priority");
                    item.put("readStatus", isRead);
                    item.put("createTime", toEpochMillis(r.get("create_time")));
                    item.put("noticeUrl", targetUrl);
                    item.put("targetUrl", targetUrl);
                    out.add(item);
                }
            } catch (Exception e) {
                log.debug("查询转正申请待办跳过: {}", e.getMessage());
            }
        }

        // 3.4 请假申请待审批 (zk_askfor_leave status = '0')
        try {
            StringBuilder askSql = new StringBuilder(
                    "SELECT id, leave_name, leave_content, user_name, process_instance_id, create_time " +
                            "FROM zk_askfor_leave WHERE deleted = b'0' AND tenant_id = ? AND status = '0' ");
            List<Object> askArgs = new ArrayList<>();
            askArgs.add(scope.tenantId);
            if (!scope.allScope) {
                if (scope.approver && !scope.deptIds.isEmpty()) {
                    askSql.append("AND (approve_user_id = ? OR dept_id IN (")
                            .append(joinLongs(scope.deptIds)).append(")) ");
                    askArgs.add(scope.userId);
                } else {
                    askSql.append("AND approve_user_id = ? ");
                    askArgs.add(scope.userId);
                }
            }
            askSql.append("ORDER BY id DESC LIMIT 10");
            List<Map<String, Object>> askRows = jdbc.queryForList(askSql.toString(), askArgs.toArray());
            for (Map<String, Object> r : askRows) {
                Long id = ((Number) r.get("id")).longValue();
                String procInstId = Objects.toString(r.get("process_instance_id"), "").trim();
                if (!procInstId.isEmpty() && !"null".equals(procInstId) && dedup.contains("BPM_PROC:" + procInstId)) {
                    continue;
                }
                String key = "ASK_LEAVE:" + id;
                boolean isRead = readKeys.contains(key);
                if (!includeRead && isRead) continue;

                String applicant = defaultIfBlank(Objects.toString(r.get("user_name"), ""), "员工");
                String leaveName = cleanText(defaultIfBlank(Objects.toString(r.get("leave_name"), ""), "请假申请"));
                String content = "【待审批·请假】" + leaveName;
                String targetUrl = (!procInstId.isEmpty() && !"null".equals(procInstId))
                        ? "/bpm/process-instance/detail?id=" + procInstId
                        : "/apply/zk-askfor-leave";

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", id);
                item.put("notifyKey", key);
                item.put("sourceType", "approval");
                item.put("categoryLabel", "待办审批");
                item.put("templateNickname", applicant);
                item.put("templateContent", content);
                item.put("templateType", 1);
                item.put("urgency", "priority");
                item.put("readStatus", isRead);
                item.put("createTime", toEpochMillis(r.get("create_time")));
                item.put("noticeUrl", targetUrl);
                item.put("targetUrl", targetUrl);
                out.add(item);
            }
        } catch (Exception e) {
            log.debug("查询请假待办跳过: {}", e.getMessage());
        }

        // 3.5 采购申请待审核 (erp_purchase_order status = 10) & 用药申请待审核 (zk_use_medicine status = '0')
        if (scope.approver || scope.allScope) {
            try {
                StringBuilder poSql = new StringBuilder(
                        "SELECT po.id, po.no, po.remark, po.process_instance_id, po.create_time, su.nickname AS creator_name " +
                                "FROM erp_purchase_order po " +
                                "LEFT JOIN system_users su ON CAST(su.id AS CHAR) = po.creator AND su.deleted = b'0' " +
                                "WHERE po.deleted = b'0' AND po.tenant_id = ? AND po.status = 10 ");
                List<Object> poArgs = new ArrayList<>();
                poArgs.add(scope.tenantId);
                if (!scope.allScope && !scope.deptIds.isEmpty()) {
                    poSql.append("AND po.dept_id IN (").append(joinLongs(scope.deptIds)).append(") ");
                }
                poSql.append("ORDER BY po.id DESC LIMIT 10");
                List<Map<String, Object>> poRows = jdbc.queryForList(poSql.toString(), poArgs.toArray());
                for (Map<String, Object> r : poRows) {
                    Long id = ((Number) r.get("id")).longValue();
                    String key = "PURCHASE_ORDER:" + id;
                    boolean isRead = readKeys.contains(key);
                    if (!includeRead && isRead) continue;

                    String no = Objects.toString(r.get("no"), "");
                    String sender = defaultIfBlank(Objects.toString(r.get("creator_name"), ""), "采购发起人");
                    String content = "【待审批·采购申请】单号 " + no;
                    String targetUrl = "/apply/purchase-order";

                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", id);
                    item.put("notifyKey", key);
                    item.put("sourceType", "approval");
                    item.put("categoryLabel", "待办审批");
                    item.put("templateNickname", sender);
                    item.put("templateContent", content);
                    item.put("templateType", 1);
                    item.put("urgency", "priority");
                    item.put("readStatus", isRead);
                    item.put("createTime", toEpochMillis(r.get("create_time")));
                    item.put("noticeUrl", targetUrl);
                    item.put("targetUrl", targetUrl);
                    out.add(item);
                }
            } catch (Exception e) {
                log.debug("查询采购待审批跳过: {}", e.getMessage());
            }

            try {
                StringBuilder medSql = new StringBuilder(
                        "SELECT id, workshop_name, pond_name, user_name, process_instance_id, create_time " +
                                "FROM zk_use_medicine WHERE deleted = b'0' AND tenant_id = ? AND status = '0' ");
                List<Object> medArgs = new ArrayList<>();
                medArgs.add(scope.tenantId);
                if (!scope.allScope && !scope.deptIds.isEmpty()) {
                    medSql.append("AND dept_id IN (").append(joinLongs(scope.deptIds)).append(") ");
                }
                medSql.append("ORDER BY id DESC LIMIT 10");
                List<Map<String, Object>> medRows = jdbc.queryForList(medSql.toString(), medArgs.toArray());
                for (Map<String, Object> r : medRows) {
                    Long id = ((Number) r.get("id")).longValue();
                    String key = "USE_MEDICINE:" + id;
                    boolean isRead = readKeys.contains(key);
                    if (!includeRead && isRead) continue;

                    String sender = defaultIfBlank(Objects.toString(r.get("user_name"), ""), "申请人");
                    String site = (Objects.toString(r.get("workshop_name"), "") + " " + Objects.toString(r.get("pond_name"), "")).trim();
                    String content = "【待审批·用药申请】" + (site.isEmpty() || "null".equals(site) ? "鱼池用药申请" : site + " 用药申请");
                    String targetUrl = "/apply/use-medicine-apply";

                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", id);
                    item.put("notifyKey", key);
                    item.put("sourceType", "approval");
                    item.put("categoryLabel", "待办审批");
                    item.put("templateNickname", sender);
                    item.put("templateContent", content);
                    item.put("templateType", 1);
                    item.put("urgency", "priority");
                    item.put("readStatus", isRead);
                    item.put("createTime", toEpochMillis(r.get("create_time")));
                    item.put("noticeUrl", targetUrl);
                    item.put("targetUrl", targetUrl);
                    out.add(item);
                }
            } catch (Exception e) {
                log.debug("查询用药待审批跳过: {}", e.getMessage());
            }
        }
    }

    private void collectActiveAlarms(UserScope scope, Set<String> readKeys, boolean includeRead,
                                     List<Map<String, Object>> out, Set<String> dedup) {
        if (!scope.allScope && scope.deptIds.isEmpty()) {
            return;
        }
        try {
            StringBuilder sql = new StringBuilder(
                    "SELECT id, workshop_name, pond_system_name, pond_name, pond_detail_num, " +
                            "warn_device_type, warn_type, warn_name, warn_content, status, handle_info, create_time " +
                            "FROM zk_device_alarm " +
                            "WHERE deleted = b'0' AND (status IS NULL OR status = 0) ");
            List<Object> args = new ArrayList<>();
            if (!scope.allScope && !scope.deptIds.isEmpty()) {
                sql.append("AND dept_id IN (").append(joinLongs(scope.deptIds)).append(") ");
            }
            sql.append("ORDER BY id DESC LIMIT 60");

            List<Map<String, Object>> rows = jdbc.queryForList(sql.toString(), args.toArray());
            int alarmAdded = 0;
            for (Map<String, Object> r : rows) {
                if (alarmAdded >= 25) break;
                Long id = ((Number) r.get("id")).longValue();
                String key = "ALARM:" + id;
                boolean isRead = readKeys.contains(key);
                if (!includeRead && isRead) continue;

                String warnName = formatAlarmDisplay(Objects.toString(r.get("warn_name"), "设备异常报警"));
                String warnContent = formatAlarmDisplay(stripHtml(Objects.toString(r.get("warn_content"), "")));
                String normSig = "ALARM_SIG:" + warnName.trim() + "||" + warnContent.trim();
                if (!dedup.add(normSig)) continue;

                String categoryLabel = resolveAlarmCategoryLabel(r.get("warn_device_type"), warnName + " " + warnContent);
                String urgency = resolveAlarmUrgency(r.get("warn_type"), r.get("handle_info"), warnName + " " + warnContent);

                String site = buildSiteLabel(
                        Objects.toString(r.get("workshop_name"), ""),
                        Objects.toString(r.get("pond_name"), ""),
                        Objects.toString(r.get("pond_detail_num"), ""));
                String displayContent = "【" + categoryLabel + "】" + warnName
                        + (warnContent.isEmpty() ? "" : "：" + abbreviate(warnContent, 72));
                String targetUrl = "/alert_monitor?alarmId=" + id + "&alarmCode=ZK-" + id + "&action=handle";

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", id);
                item.put("notifyKey", key);
                item.put("sourceType", "alarm");
                item.put("categoryLabel", categoryLabel);
                item.put("templateNickname", site.isEmpty() ? "AI报警监控" : site);
                item.put("templateContent", displayContent);
                item.put("templateType", 2);
                item.put("urgency", urgency);
                item.put("readStatus", isRead);
                item.put("createTime", toEpochMillis(r.get("create_time")));
                item.put("noticeUrl", targetUrl);
                item.put("targetUrl", targetUrl);
                out.add(item);
                alarmAdded++;
            }
        } catch (Exception e) {
            log.warn("聚合设备/水质/鱼类报警通知失败: {}", e.getMessage());
        }
    }

    private String resolveAlarmCategoryLabel(Object warnDeviceTypeObj, String text) {
        String lower = StringUtils.defaultString(text).toLowerCase();
        if (lower.matches(".*(人员|门禁|闯入|未授权|陌生人|人脸|入侵).*")) return "人员报警";
        if (lower.matches(".*(水质|溶氧|溶解氧|氨氮|浊度|水温|ph|orp|亚硝酸).*")) return "水质报警";
        if (lower.matches(".*(鱼类|生长|饵料|摄食|死鱼|死亡|健康|鱼病).*")) return "鱼类报警";
        if (warnDeviceTypeObj instanceof Number) {
            int t = ((Number) warnDeviceTypeObj).intValue();
            if (t == 1) return "水质报警";
            if (t == 2) return "鱼类报警";
            if (t == 3) return "人员报警";
        }
        return "设备报警";
    }

    private String resolveAlarmUrgency(Object warnTypeObj, Object handleInfoObj, String text) {
        if (warnTypeObj instanceof Number && ((Number) warnTypeObj).intValue() == 1) {
            return "urgent";
        }
        String combined = (Objects.toString(handleInfoObj, "") + " " + StringUtils.defaultString(text)).toLowerCase();
        if (combined.contains("级别:urgent") || combined.contains("紧急") || combined.contains("严重") || combined.contains("离线")) {
            return "urgent";
        }
        if (combined.contains("级别:normal") || combined.contains("日常")) {
            return "normal";
        }
        return "priority";
    }

    private String formatAlarmDisplay(String raw) {
        if (raw == null || raw.isEmpty() || "null".equalsIgnoreCase(raw)) return "";
        String s = raw;
        s = s.replaceAll("(?i)电压\\s*=\\s*null\\s*V?", "电压=--");
        s = s.replaceAll("(?i)饵料系数\\s*FCR\\b", "饵料系数");
        s = s.replaceAll("(?i)\\bFCR\\s*=", "饵料系数=");
        s = s.replaceAll("(?i)\\bFCR\\b", "饵料系数");
        s = s.replaceAll("(?i)来源\\s*:\\s*device", "来源:设备监控");
        s = s.replaceAll("(?i)来源\\s*:\\s*water", "来源:水质监控");
        s = s.replaceAll("(?i)来源\\s*:\\s*app", "来源:移动端上报");
        s = s.replaceAll("(?i)分类\\s*:\\s*equip(ment)?", "分类:设备");
        s = s.replaceAll("(?i)分类\\s*:\\s*water", "分类:水质");
        s = s.replaceAll("(?i)分类\\s*:\\s*fish", "分类:鱼类");
        s = s.replaceAll("(?i)级别\\s*:\\s*urgent", "级别:紧急");
        s = s.replaceAll("(?i)级别\\s*:\\s*priority", "级别:优先");
        s = s.replaceAll("(?i)级别\\s*:\\s*normal", "级别:日常");
        return s.trim();
    }

    private String inferTargetUrlFromText(String text) {
        String s = StringUtils.defaultString(text);
        if (s.contains("报警") || s.contains("告警") || s.contains("超限") || s.contains("溶氧") || s.contains("氨氮")) {
            return "/alert_monitor";
        }
        if (s.contains("离职")) return "/hr/leave-apply";
        if (s.contains("转正")) return "/hr/transfer-apply";
        if (s.contains("请假")) return "/apply/zk-askfor-leave";
        if (s.contains("采购") || s.contains("库存")) return "/apply/purchase-order";
        if (s.contains("用药")) return "/apply/use-medicine-apply";
        if (s.contains("审批") || s.contains("审核")) return "/apply/todo";
        if (s.contains("巡检")) return "/task/zk-task";
        if (s.contains("投喂")) return "/task/zk-task";
        if (s.contains("任务") || s.contains("计划")) return "/task/zk-task";
        if (s.contains("考核") || s.contains("评分")) return "/oaManager/userRating";
        return "/user/notify-message";
    }

    private String inferCategoryLabelFromText(String text, String fallback) {
        String s = StringUtils.defaultString(text);
        if (s.contains("巡检")) return "巡检任务";
        if (s.contains("投喂")) return "投喂任务";
        if (s.contains("审批") || s.contains("审核") || s.contains("申请")) return "待办审批";
        if (s.contains("报警") || s.contains("告警") || s.contains("预警")) return "异常报警";
        if (s.contains("任务")) return "下发任务";
        return fallback;
    }

    private String inferUrgencyFromText(String text, String fallback) {
        String s = StringUtils.defaultString(text).toLowerCase();
        if (s.matches(".*(紧急|告警|报警|超限|严重|urgent|critical).*")) return "urgent";
        if (s.matches(".*(优先|预警|审批|巡检|投喂|任务|逾期|考核|待评|warn|priority).*")) return "priority";
        return fallback;
    }

    private static String buildSiteLabel(String workshop, String pondName, String pondDetail) {
        List<String> parts = new ArrayList<>();
        if (!isBlankOrNullStr(workshop)) parts.add(workshop.trim());
        if (!isBlankOrNullStr(pondName)) parts.add(pondName.trim());
        else if (!isBlankOrNullStr(pondDetail)) parts.add(pondDetail.trim());
        return String.join("·", parts);
    }

    private static boolean isBlankOrNullStr(String s) {
        return s == null || s.trim().isEmpty() || "null".equalsIgnoreCase(s.trim());
    }

    private static String defaultIfBlank(String s, String fallback) {
        return isBlankOrNullStr(s) ? fallback : s.trim();
    }

    private static String cleanText(String s) {
        if (isBlankOrNullStr(s)) return "";
        return s.replaceAll("\\s+", " ").trim();
    }

    private static String stripHtml(String s) {
        if (isBlankOrNullStr(s)) return "";
        return s.replaceAll("<!--[\\s\\S]*?-->", " ")
                .replaceAll("<[^>]+>", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String abbreviate(String s, int max) {
        if (s == null || s.length() <= max) return s == null ? "" : s;
        return s.substring(0, max) + "...";
    }

    private static String joinLongs(Collection<Long> ids) {
        return ids.stream().filter(Objects::nonNull).map(String::valueOf).collect(Collectors.joining(","));
    }

    private static int urgencyRank(String u) {
        if ("urgent".equalsIgnoreCase(u)) return 3;
        if ("priority".equalsIgnoreCase(u)) return 2;
        return 1;
    }

    private static boolean toBoolean(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).intValue() != 0;
        if (v instanceof byte[]) return ((byte[]) v).length > 0 && ((byte[]) v)[0] != 0;
        String s = v.toString().trim().toLowerCase();
        return "true".equals(s) || "1".equals(s);
    }

    private static Long toLong(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        try {
            return v == null ? null : Long.parseLong(v.toString().trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static long toEpochMillis(Object v) {
        Long ms = toEpochMillisOrNull(v);
        return ms != null ? ms : System.currentTimeMillis();
    }

    private static Long toEpochMillisOrNull(Object v) {
        if (v == null) return null;
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof Timestamp) return ((Timestamp) v).getTime();
        if (v instanceof Date) return ((Date) v).getTime();
        if (v instanceof LocalDateTime) {
            return ((LocalDateTime) v).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        }
        try {
            String s = v.toString().trim();
            if (s.length() >= 19) {
                LocalDateTime ldt = LocalDateTime.parse(s.substring(0, 19).replace(' ', 'T'));
                return ldt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static Long parseDateTimeMs(String s) {
        if (StringUtils.isBlank(s)) return null;
        return toEpochMillisOrNull(s.trim());
    }

    private static class UserScope {
        long tenantId;
        long userId;
        Long userDeptId;
        String nickname = "";
        boolean allScope = false;
        boolean approver = false;
        boolean deptLeader = false;
        Set<String> roleCodes = new HashSet<>();
        Set<Long> deptIds = new HashSet<>();
    }
}
