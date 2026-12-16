package cn.iocoder.yudao.module.fish.service.zkdatarevise;

import cn.iocoder.yudao.framework.common.base_api.BaseUserService;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.framework.datapermission.core.annotation.DataPermission;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.fish.controller.admin.zkdatarevise.to.DataReviseTypeEnum;
import cn.iocoder.yudao.module.fish.controller.admin.zkdatarevise.vo.ZkDataReviseCreateReqVO;
import cn.iocoder.yudao.module.fish.controller.admin.zkdatarevise.vo.ZkDataReviseExportReqVO;
import cn.iocoder.yudao.module.fish.controller.admin.zkdatarevise.vo.ZkDataRevisePageReqVO;
import cn.iocoder.yudao.module.fish.controller.admin.zkdatarevise.vo.ZkDataReviseUpdateReqVO;
import cn.iocoder.yudao.module.fish.controller.admin.zkfeedinglog.vo.ZkFeedingLogUpdateReqVO;
import cn.iocoder.yudao.module.fish.controller.admin.zkpond.vo.ZkPondUpdateReqVO;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to.PondFishDetailAddTypeEnum;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.vo.ZkPondFishDetailUpdateReqVO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkdatarevise.ZkDataReviseDO;
import cn.iocoder.yudao.module.fish.dal.mysql.zkdatarevise.ZkDataReviseMapper;
import cn.iocoder.yudao.framework.common.biz.system.permission.dto.DeptDataPermissionRespDTO;
import cn.iocoder.yudao.module.fish.service.FishManagementScope;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import jakarta.annotation.Resource;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.fish.enums.ErrorCodeConstants.ZK_DATA_REVISE_NOT_EXISTS;

/**
 * 数据修正记录 Service 实现类
 *
 * @author 系统管理员
 */
@Service
@Validated
@Slf4j
public class ZkDataReviseServiceImpl implements ZkDataReviseService {

    @Resource
    private ZkDataReviseMapper zkDataReviseMapper;
    @Resource
    private PermissionApi permissionApi;
    @Resource
    private BaseUserService baseUserService;
    @Resource
    private FishManagementScope fishManagementScope;

    private final JdbcTemplate jdbc;

    public ZkDataReviseServiceImpl(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    @Override
    @DataPermission(enable = false)
    public Long createZkDataRevise(ZkDataReviseCreateReqVO createReqVO) {
        Long loginUserId = SecurityFrameworkUtils.getLoginUserId();
        ZkDataReviseDO zkDataRevise = BeanUtils.toBean(createReqVO, ZkDataReviseDO.class);
        if (loginUserId != null) {
            zkDataRevise.setUserId(loginUserId);
        }
        enrichPondAndDeptInfo(zkDataRevise, loginUserId);
        if (StringUtils.isBlank(zkDataRevise.getReason())) {
            zkDataRevise.setReason("人工数据修正");
        }
        zkDataReviseMapper.insert(zkDataRevise);
        return zkDataRevise.getId();
    }

    @Override
    @DataPermission(enable = false)
    public void updateZkDataRevise(ZkDataReviseUpdateReqVO updateReqVO) {
        validateZkDataReviseExists(updateReqVO.getId());
        Long loginUserId = SecurityFrameworkUtils.getLoginUserId();
        ZkDataReviseDO updateObj = BeanUtils.toBean(updateReqVO, ZkDataReviseDO.class);
        enrichPondAndDeptInfo(updateObj, loginUserId);
        zkDataReviseMapper.updateById(updateObj);
    }

    @Override
    @DataPermission(enable = false)
    public void deleteZkDataRevise(Long id) {
        validateZkDataReviseExists(id);
        zkDataReviseMapper.deleteById(id);
    }

    private void validateZkDataReviseExists(Long id) {
        if (getZkDataRevise(id) == null) {
            throw exception(ZK_DATA_REVISE_NOT_EXISTS);
        }
    }

    @Override
    @DataPermission(enable = false)
    public ZkDataReviseDO getForUpdate(Long id) {
        LambdaQueryWrapperX<ZkDataReviseDO> wrapper = new LambdaQueryWrapperX<>();
        wrapper.eq(ZkDataReviseDO::getId, id);
        applyBaseLeaderScope(wrapper);
        ZkDataReviseDO record = zkDataReviseMapper.selectOne(wrapper.last("FOR UPDATE"));
        if (record == null) throw exception(ZK_DATA_REVISE_NOT_EXISTS);
        return record;
    }

    @Override
    @DataPermission(enable = false)
    public ZkDataReviseDO getZkDataRevise(Long id) {
        LambdaQueryWrapperX<ZkDataReviseDO> wrapper = new LambdaQueryWrapperX<>();
        wrapper.eq(ZkDataReviseDO::getId, id);
        applyBaseLeaderScope(wrapper);
        return zkDataReviseMapper.selectOne(wrapper);
    }

    @Override
    @DataPermission(enable = false)
    public List<ZkDataReviseDO> getZkDataReviseList(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) return Collections.emptyList();
        LambdaQueryWrapperX<ZkDataReviseDO> wrapper = new LambdaQueryWrapperX<>();
        wrapper.in(ZkDataReviseDO::getId, ids);
        applyBaseLeaderScope(wrapper);
        return zkDataReviseMapper.selectList(wrapper);
    }

    @Override
    @DataPermission(enable = false)
    public PageResult<ZkDataReviseDO> getZkDataRevisePage(ZkDataRevisePageReqVO pageReqVO) {
        healHistoricalDataReviseRecords();
        LambdaQueryWrapperX<ZkDataReviseDO> wrapper = buildBaseQueryWrapper(
                pageReqVO.getWorkshopId(), pageReqVO.getWorkshopName(), pageReqVO.getPondSystemName(),
                pageReqVO.getPondSystemId(), pageReqVO.getPondNum(), pageReqVO.getPondName(),
                pageReqVO.getPondId(), pageReqVO.getPondDetailNum(), pageReqVO.getReviseType(),
                pageReqVO.getOriginData(), pageReqVO.getDifferenceData(), pageReqVO.getChangeRatio(),
                pageReqVO.getReason(), pageReqVO.getTechnicalDirectorsOpinion(), pageReqVO.getDirectorsOpinion(),
                pageReqVO.getBusId(), pageReqVO.getCreateTime(), pageReqVO.getUserId(),
                pageReqVO.getDeptId(), pageReqVO.getFid()
        );
        applyBaseLeaderScope(wrapper);
        return zkDataReviseMapper.selectPage(pageReqVO, wrapper);
    }

    @Override
    @DataPermission(enable = false)
    public List<ZkDataReviseDO> getZkDataReviseList(ZkDataReviseExportReqVO exportReqVO) {
        healHistoricalDataReviseRecords();
        LambdaQueryWrapperX<ZkDataReviseDO> wrapper = buildBaseQueryWrapper(
                exportReqVO.getWorkshopId(), exportReqVO.getWorkshopName(), exportReqVO.getPondSystemName(),
                exportReqVO.getPondSystemId(), exportReqVO.getPondNum(), exportReqVO.getPondName(),
                exportReqVO.getPondId(), exportReqVO.getPondDetailNum(), exportReqVO.getReviseType(),
                exportReqVO.getOriginData(), exportReqVO.getDifferenceData(), exportReqVO.getChangeRatio(),
                exportReqVO.getReason(), exportReqVO.getTechnicalDirectorsOpinion(), exportReqVO.getDirectorsOpinion(),
                exportReqVO.getBusId(), exportReqVO.getCreateTime(), exportReqVO.getUserId(),
                exportReqVO.getDeptId(), exportReqVO.getFid()
        );
        applyBaseLeaderScope(wrapper);
        return zkDataReviseMapper.selectList(wrapper);
    }

    private LambdaQueryWrapperX<ZkDataReviseDO> buildBaseQueryWrapper(
            Long workshopId, String workshopName, String pondSystemName, Long pondSystemId,
            String pondNum, String pondName, Long pondId, String pondDetailNum, String reviseType,
            String originData, String differenceData, String changeRatio, String reason,
            String technicalDirectorsOpinion, String directorsOpinion, Long busId,
            java.time.LocalDateTime[] createTime, Long userId, Long deptId, String fid) {
        return new LambdaQueryWrapperX<ZkDataReviseDO>()
                .eqIfPresent(ZkDataReviseDO::getWorkshopId, workshopId)
                .likeIfPresent(ZkDataReviseDO::getWorkshopName, workshopName)
                .likeIfPresent(ZkDataReviseDO::getPondSystemName, pondSystemName)
                .eqIfPresent(ZkDataReviseDO::getPondSystemId, pondSystemId)
                .eqIfPresent(ZkDataReviseDO::getPondNum, pondNum)
                .likeIfPresent(ZkDataReviseDO::getPondName, pondName)
                .eqIfPresent(ZkDataReviseDO::getPondId, pondId)
                .eqIfPresent(ZkDataReviseDO::getPondDetailNum, pondDetailNum)
                .eqIfPresent(ZkDataReviseDO::getReviseType, reviseType)
                .eqIfPresent(ZkDataReviseDO::getOriginData, originData)
                .eqIfPresent(ZkDataReviseDO::getDifferenceData, differenceData)
                .eqIfPresent(ZkDataReviseDO::getChangeRatio, changeRatio)
                .eqIfPresent(ZkDataReviseDO::getReason, reason)
                .eqIfPresent(ZkDataReviseDO::getTechnicalDirectorsOpinion, technicalDirectorsOpinion)
                .eqIfPresent(ZkDataReviseDO::getDirectorsOpinion, directorsOpinion)
                .eqIfPresent(ZkDataReviseDO::getBusId, busId)
                .betweenIfPresent(ZkDataReviseDO::getCreateTime, createTime)
                .eqIfPresent(ZkDataReviseDO::getUserId, userId)
                .eqIfPresent(ZkDataReviseDO::getDeptId, deptId)
                .eqIfPresent(ZkDataReviseDO::getFid, fid)
                .orderByDesc(ZkDataReviseDO::getId);
    }

    /**
     * 基地负责人数据权限控制：
     * - 平台超管 / 全站角色：查看全部
     * - 基地负责人（即使不是 super_admin，包括 system_dept.leader_user_id 负责人或基地负责人角色）：
     *   可查看所属基地及其所有下属车间/鱼池的全部修正记录
     * - 普通员工：按自身角色数据权限范围（本部门/子部门/本人）过滤
     */
    private void applyBaseLeaderScope(LambdaQueryWrapperX<ZkDataReviseDO> wrapper) {
        Long loginUserId = SecurityFrameworkUtils.getLoginUserId();
        if (loginUserId == null) {
            wrapper.apply("1=0");
            return;
        }
        // 系统权限服务已合并多个角色和用户实际负责部门的子树。
        DeptDataPermissionRespDTO scope = permissionApi.getDeptDataPermission(loginUserId);
        if (Boolean.TRUE.equals(scope.getAll())) return;
        Set<Long> departments = new HashSet<>(scope.getDeptIds());
        departments.remove(null);
        // 基地/车间负责人角色：即使未配 leader_user_id、角色数据范围是「仅本人」，仍按本人部门及下级可见
        Long ownDeptId = null;
        try {
            Object deptObj = baseUserService.byKey(loginUserId.toString(), "deptId");
            if (deptObj != null && StringUtils.isNotBlank(deptObj.toString()) && !"null".equalsIgnoreCase(deptObj.toString())) {
                ownDeptId = Long.parseLong(deptObj.toString());
            }
        } catch (Exception ignored) {
            // ignore
        }
        departments.addAll(fishManagementScope.managedDepartmentIds(loginUserId, ownDeptId));
        boolean self = Boolean.TRUE.equals(scope.getSelf());
        if (departments.isEmpty()) {
            if (self) wrapper.eq(ZkDataReviseDO::getUserId, loginUserId);
            else wrapper.apply("1=0");
            return;
        }
        // 使用业务鱼池及车间的实际归属；旧记录没有关联对象时才使用记录本身的部门。
        String ids = departments.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
        String department = "COALESCE((SELECT COALESCE(p.dept_id,w.dept_id) FROM zk_pond p " +
                "LEFT JOIN zk_workshop w ON w.id=p.workshop_id AND w.tenant_id=p.tenant_id AND w.deleted=0 " +
                "WHERE p.id=zk_data_revise.pond_id AND p.tenant_id=zk_data_revise.tenant_id AND p.deleted=0),zk_data_revise.dept_id)";
        wrapper.and(w -> {
            w.apply(department + " IN (" + ids + ")");
            if (self) w.or().eq(ZkDataReviseDO::getUserId, loginUserId);
        });
    }

    /**
     * 自动修复历史修正记录中误把 bus_id 写入 pond_id 或 dept_id 为空的脏数据，
     * 保证基地负责人能够完整看到本基地历史及新增的所有修正记录。
     */
    private void healHistoricalDataReviseRecords() {
        long tenant = TenantContextHolder.getRequiredTenantId();
        try {
            // 1. 修正历史通过「数据修正记录 -> 新增」录入时 pond_id 被误填为 bus_id 的记录
            jdbc.update(
                    "UPDATE zk_data_revise r " +
                    "INNER JOIN zk_pond_fish_detail d ON d.id = r.bus_id AND d.tenant_id <=> r.tenant_id " +
                    "INNER JOIN zk_pond p ON p.id = d.pond_id AND p.tenant_id <=> r.tenant_id " +
                    "SET r.pond_id = d.pond_id, r.dept_id = COALESCE(p.dept_id, d.dept_id, r.dept_id), " +
                    "    r.pond_detail_num = COALESCE(NULLIF(r.pond_detail_num, ''), d.pond_detail_num), " +
                    "    r.workshop_id = COALESCE(r.workshop_id, d.workshop_id), " +
                    "    r.workshop_name = COALESCE(NULLIF(r.workshop_name, ''), d.workshop_name) " +
                    "WHERE r.tenant_id = ? AND r.deleted = 0 AND r.revise_type IN ('1','2','3') AND r.bus_id IS NOT NULL " +
                    "  AND d.pond_id IS NOT NULL AND (r.pond_id IS NULL OR (r.pond_id = r.bus_id AND r.pond_id <> d.pond_id))", tenant
            );
            jdbc.update(
                    "UPDATE zk_data_revise r " +
                    "INNER JOIN zk_feeding_log f ON f.id = r.bus_id AND f.tenant_id <=> r.tenant_id " +
                    "INNER JOIN zk_pond p ON p.id = f.pond_id AND p.tenant_id <=> r.tenant_id " +
                    "SET r.pond_id = f.pond_id, r.dept_id = COALESCE(p.dept_id, f.dept_id, r.dept_id), " +
                    "    r.pond_detail_num = COALESCE(NULLIF(r.pond_detail_num, ''), f.pond_detail_num), " +
                    "    r.workshop_id = COALESCE(r.workshop_id, f.workshop_id), " +
                    "    r.workshop_name = COALESCE(NULLIF(r.workshop_name, ''), f.workshop_name) " +
                    "WHERE r.tenant_id = ? AND r.deleted = 0 AND r.revise_type = '4' AND r.bus_id IS NOT NULL " +
                    "  AND f.pond_id IS NOT NULL AND (r.pond_id IS NULL OR (r.pond_id = r.bus_id AND r.pond_id <> f.pond_id))", tenant
            );
            jdbc.update(
                    "UPDATE zk_data_revise r " +
                    "SET r.pond_id = r.bus_id " +
                    "WHERE r.tenant_id = ? AND r.deleted = 0 AND r.revise_type = '5' AND r.pond_id IS NULL AND r.bus_id IS NOT NULL", tenant
            );
            // 2. 优先按关联鱼池归属部门回填 dept_id，其次按车间部门，最后按操作人部门
            Integer missingDept = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM zk_data_revise WHERE tenant_id = ? AND deleted = 0 AND dept_id IS NULL",
                    Integer.class, tenant
            );
            if (missingDept != null && missingDept > 0) {
                jdbc.update(
                        "UPDATE zk_data_revise r " +
                        "INNER JOIN zk_pond p ON p.id = r.pond_id AND p.tenant_id=r.tenant_id " +
                        "SET r.dept_id = p.dept_id " +
                        "WHERE r.tenant_id = ? AND r.deleted = 0 AND r.dept_id IS NULL AND p.dept_id IS NOT NULL", tenant
                );
                jdbc.update(
                        "UPDATE zk_data_revise r " +
                        "INNER JOIN zk_workshop w ON w.id = r.workshop_id AND w.tenant_id=r.tenant_id " +
                        "SET r.dept_id = w.dept_id " +
                        "WHERE r.tenant_id = ? AND r.deleted = 0 AND r.dept_id IS NULL AND w.dept_id IS NOT NULL", tenant
                );
                jdbc.update(
                        "UPDATE zk_data_revise r " +
                        "INNER JOIN system_users u ON u.id = r.user_id AND u.tenant_id=r.tenant_id " +
                        "SET r.dept_id = u.dept_id " +
                        "WHERE r.tenant_id = ? AND r.deleted = 0 AND r.dept_id IS NULL AND u.dept_id IS NOT NULL", tenant
                );
            }
        } catch (Exception e) {
            log.debug("[ZkDataReviseServiceImpl] healHistoricalDataReviseRecords skipped: {}", e.getMessage());
        }
    }

    /**
     * 权威回填鱼池元数据与鱼池所属基地/车间 dept_id（优先取鱼池所在基地部门，确保跨角色修正后基地负责人可见）
     */
    private void enrichPondAndDeptInfo(ZkDataReviseDO revise, Long loginUserId) {
        if (revise == null) {
            return;
        }
        try {
            if (StringUtils.equals(DataReviseTypeEnum.POND.getReviseType(), revise.getReviseType())) {
                if (revise.getPondId() == null && revise.getBusId() != null) {
                    revise.setPondId(revise.getBusId());
                }
                if (revise.getBusId() == null && revise.getPondId() != null) {
                    revise.setBusId(revise.getPondId());
                }
            } else if (revise.getBusId() != null
                    && (revise.getPondId() == null || Objects.equals(revise.getPondId(), revise.getBusId()))) {
                if (StringUtils.equalsAny(revise.getReviseType(),
                        DataReviseTypeEnum.PUSH.getReviseType(),
                        DataReviseTypeEnum.DEAD.getReviseType(),
                        DataReviseTypeEnum.SPLIT.getReviseType())) {
                    List<Long> pids = jdbc.queryForList(
                            "SELECT pond_id FROM zk_pond_fish_detail WHERE id = ? AND tenant_id = ? AND deleted = 0 LIMIT 1",
                            Long.class, revise.getBusId(), TenantContextHolder.getRequiredTenantId());
                    if (!pids.isEmpty() && pids.get(0) != null) {
                        revise.setPondId(pids.get(0));
                    }
                } else if (StringUtils.equals(DataReviseTypeEnum.FEED.getReviseType(), revise.getReviseType())) {
                    List<Long> pids = jdbc.queryForList(
                            "SELECT pond_id FROM zk_feeding_log WHERE id = ? AND tenant_id = ? AND deleted = 0 LIMIT 1",
                            Long.class, revise.getBusId(), TenantContextHolder.getRequiredTenantId());
                    if (!pids.isEmpty() && pids.get(0) != null) {
                        revise.setPondId(pids.get(0));
                    }
                }
            }

            if (revise.getPondId() != null) {
                List<Map<String, Object>> ponds = jdbc.queryForList(
                        "SELECT workshop_id, workshop_name, pond_system_id, pond_system_name, pond_num, pond_name, pond_detail_num, dept_id " +
                        "FROM zk_pond WHERE id = ? AND tenant_id = ? AND deleted = 0 LIMIT 1",
                        revise.getPondId(), TenantContextHolder.getRequiredTenantId()
                );
                if (!ponds.isEmpty()) {
                    Map<String, Object> p = ponds.get(0);
                    if (revise.getWorkshopId() == null) revise.setWorkshopId(toLong(p.get("workshop_id")));
                    if (StringUtils.isBlank(revise.getWorkshopName())) revise.setWorkshopName(asStr(p.get("workshop_name")));
                    if (revise.getPondSystemId() == null) revise.setPondSystemId(toLong(p.get("pond_system_id")));
                    if (StringUtils.isBlank(revise.getPondSystemName())) revise.setPondSystemName(asStr(p.get("pond_system_name")));
                    if (StringUtils.isBlank(revise.getPondNum())) revise.setPondNum(asStr(p.get("pond_num")));
                    if (StringUtils.isBlank(revise.getPondName())) revise.setPondName(asStr(p.get("pond_name")));
                    if (StringUtils.isBlank(revise.getPondDetailNum())) revise.setPondDetailNum(asStr(p.get("pond_detail_num")));
                    Long pondDeptId = toLong(p.get("dept_id"));
                    if (pondDeptId != null) {
                        revise.setDeptId(pondDeptId);
                    }
                }
            }
            if (revise.getDeptId() == null && revise.getWorkshopId() != null) {
                List<Long> wsDepts = jdbc.queryForList(
                        "SELECT dept_id FROM zk_workshop WHERE id = ? AND tenant_id = ? AND deleted = 0 AND dept_id IS NOT NULL LIMIT 1",
                        Long.class, revise.getWorkshopId(), TenantContextHolder.getRequiredTenantId());
                if (!wsDepts.isEmpty() && wsDepts.get(0) != null) {
                    revise.setDeptId(wsDepts.get(0));
                }
            }
            if (revise.getDeptId() == null && loginUserId != null) {
                Object deptObj = baseUserService.byKey(loginUserId.toString(), "deptId");
                if (deptObj != null && StringUtils.isNotBlank(deptObj.toString()) && !"null".equalsIgnoreCase(deptObj.toString())) {
                    revise.setDeptId(Long.parseLong(deptObj.toString()));
                }
            }
        } catch (Exception e) {
            log.warn("[ZkDataReviseServiceImpl] enrichPondAndDeptInfo warning: {}", e.getMessage());
        }
    }

    @Override
    @DataPermission(enable = false)
    public void customInsert(ZkPondFishDetailUpdateReqVO updateReqVO) {
        if (updateReqVO.getOriginData() == null) {
            return;
        }
        long diff = updateReqVO.getDifferenceData() == null ? 0L : updateReqVO.getDifferenceData();
        if (diff == 0L && StringUtils.isBlank(updateReqVO.getReason())) {
            return;
        }
        String ratioStr = updateReqVO.getChangeRatio() != null
                ? updateReqVO.getChangeRatio().stripTrailingZeros().toPlainString()
                : calcRatioStr(BigDecimal.valueOf(diff), BigDecimal.valueOf(updateReqVO.getOriginData()));
        String reason = StringUtils.defaultIfBlank(updateReqVO.getReason(), "人工数据修正");
        Long loginUserId = SecurityFrameworkUtils.getLoginUserId();

        DataReviseTypeEnum typeEnum = null;
        if (StringUtils.equals(PondFishDetailAddTypeEnum.ADD.getAddType(), updateReqVO.getAddType())) {
            typeEnum = DataReviseTypeEnum.PUSH;
        } else if (StringUtils.equals(PondFishDetailAddTypeEnum.DEAD.getAddType(), updateReqVO.getAddType())) {
            typeEnum = DataReviseTypeEnum.DEAD;
        } else if (StringUtils.equals(PondFishDetailAddTypeEnum.SPLIT.getAddType(), updateReqVO.getAddType())) {
            typeEnum = DataReviseTypeEnum.SPLIT;
        }
        if (typeEnum == null) {
            return;
        }
        ZkDataReviseDO zkDataRevise = new ZkDataReviseDO(
                updateReqVO.getWorkshopId(), updateReqVO.getWorkshopName(), updateReqVO.getPondSystemName(),
                null, updateReqVO.getPondNum(), updateReqVO.getPondName(), updateReqVO.getPondId(),
                updateReqVO.getPondDetailNum(), typeEnum.getReviseType(), typeEnum.getName(),
                String.valueOf(updateReqVO.getOriginData()), String.valueOf(diff), ratioStr, reason
        );
        zkDataRevise.build_busId(updateReqVO.getId()).build_userId(loginUserId).setDeptId(updateReqVO.getDeptId());
        enrichPondAndDeptInfo(zkDataRevise, loginUserId);
        zkDataReviseMapper.insert(zkDataRevise);
    }

    @Override
    @DataPermission(enable = false)
    public void customInsertPond(ZkPondUpdateReqVO updateReqVO) {
        if (updateReqVO.getOriginData() == null) {
            return;
        }
        long diff = updateReqVO.getDifferenceData() == null ? 0L : updateReqVO.getDifferenceData();
        if (diff == 0L && StringUtils.isBlank(updateReqVO.getReason())) {
            return;
        }
        String ratioStr = updateReqVO.getChangeRatio() != null
                ? updateReqVO.getChangeRatio().stripTrailingZeros().toPlainString()
                : calcRatioStr(BigDecimal.valueOf(diff), BigDecimal.valueOf(updateReqVO.getOriginData()));
        String reason = StringUtils.defaultIfBlank(updateReqVO.getReason(), "人工数据修正");
        Long loginUserId = SecurityFrameworkUtils.getLoginUserId();

        ZkDataReviseDO zkDataRevise = new ZkDataReviseDO(
                updateReqVO.getWorkshopId(), updateReqVO.getWorkshopName(), updateReqVO.getPondSystemName(),
                updateReqVO.getPondSystemId(), updateReqVO.getPondNum(), updateReqVO.getPondName(),
                updateReqVO.getId(), updateReqVO.getPondDetailNum(), DataReviseTypeEnum.POND.getReviseType(),
                DataReviseTypeEnum.POND.getName(),
                String.valueOf(updateReqVO.getOriginData()), String.valueOf(diff), ratioStr, reason
        );
        zkDataRevise.build_busId(updateReqVO.getId()).build_userId(loginUserId).setDeptId(updateReqVO.getDeptId());
        enrichPondAndDeptInfo(zkDataRevise, loginUserId);
        zkDataReviseMapper.insert(zkDataRevise);
    }

    @Override
    @DataPermission(enable = false)
    public void customInsertFeedingLog(ZkFeedingLogUpdateReqVO updateReqVO) {
        if (updateReqVO.getOriginData() == null) {
            return;
        }
        BigDecimal diff = updateReqVO.getDifferenceData() == null ? BigDecimal.ZERO : updateReqVO.getDifferenceData();
        if (diff.compareTo(BigDecimal.ZERO) == 0 && StringUtils.isBlank(updateReqVO.getReason())) {
            return;
        }
        String ratioStr = updateReqVO.getChangeRatio() != null
                ? updateReqVO.getChangeRatio().stripTrailingZeros().toPlainString()
                : calcRatioStr(diff, updateReqVO.getOriginData());
        String reason = StringUtils.defaultIfBlank(updateReqVO.getReason(), "人工数据修正");
        Long loginUserId = SecurityFrameworkUtils.getLoginUserId();

        ZkDataReviseDO zkDataRevise = new ZkDataReviseDO(
                updateReqVO.getWorkshopId(), updateReqVO.getWorkshopName(), updateReqVO.getPondSystemName(),
                null, updateReqVO.getPondNum(), updateReqVO.getPondName(), updateReqVO.getPondId(),
                updateReqVO.getPondDetailNum(), DataReviseTypeEnum.FEED.getReviseType(),
                DataReviseTypeEnum.FEED.getName(),
                updateReqVO.getOriginData().stripTrailingZeros().toPlainString(),
                diff.stripTrailingZeros().toPlainString(), ratioStr, reason
        );
        zkDataRevise.build_busId(updateReqVO.getId()).build_userId(loginUserId).setDeptId(updateReqVO.getDeptId());
        enrichPondAndDeptInfo(zkDataRevise, loginUserId);
        zkDataReviseMapper.insert(zkDataRevise);
    }

    private static String calcRatioStr(BigDecimal diff, BigDecimal origin) {
        if (diff == null || origin == null || origin.compareTo(BigDecimal.ZERO) == 0) {
            return "0";
        }
        return diff.divide(origin, 2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static Long toLong(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        try {
            return v == null ? null : Long.parseLong(v.toString().trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static String asStr(Object v) {
        return v == null ? null : v.toString();
    }

    public void filterInfo(Long userId, Long deptId, ZkDataReviseDO zkDataRevise) {
    }

}
