package cn.iocoder.yudao.module.fish.dal.mysql.zktask;

import java.util.*;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.easy.EasyListUtil;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.fish.dal.dataobject.zktask.ZkTaskDO;
import cn.iocoder.yudao.module.fish.utils.QueryUtil;
import org.apache.ibatis.annotations.Mapper;
import cn.iocoder.yudao.module.fish.controller.admin.zktask.vo.*;

/**
 * 任务 Mapper
 *
 * @author 系统管理员
 */
@Mapper
public interface ZkTaskMapper extends BaseMapperX<ZkTaskDO> {

    default PageResult<ZkTaskDO> selectPage(ZkTaskPageReqVO reqVO, long userId, boolean canViewTeam) {
        LambdaQueryWrapperX<ZkTaskDO> queryWrapper = new LambdaQueryWrapperX<ZkTaskDO>()
                .eqIfPresent(ZkTaskDO::getBusId, reqVO.getBusId())
                .likeIfPresent(ZkTaskDO::getTaskName, reqVO.getTaskName())
                .likeIfPresent(ZkTaskDO::getTaskContent, reqVO.getTaskContent())
                .eqIfPresent(ZkTaskDO::getTaskPoint, reqVO.getTaskPoint())
                .eqIfPresent(ZkTaskDO::getTaskSummary, reqVO.getTaskSummary())
                // .eqIfPresent(ZkTaskDO::getUserId, reqVO.getUserId())
                .likeIfPresent(ZkTaskDO::getUserName, reqVO.getUserName())
                // .eqIfPresent(ZkTaskDO::getDeptId, reqVO.getDeptId())
                .eqIfPresent(ZkTaskDO::getStatus, reqVO.getStatus())
                .betweenIfPresent(ZkTaskDO::getCreateTime, reqVO.getCreateTime())
                .eqIfPresent(ZkTaskDO::getFid, reqVO.getFid())
                .eqIfPresent(ZkTaskDO::getProcessInstanceId, reqVO.getProcessInstanceId());
        if (Objects.equals(reqVO.getSearchType(), 2)) {
            queryWrapper.eq(ZkTaskDO::getCreator, String.valueOf(userId));
        } else if (!canViewTeam) {
            queryWrapper.eq(ZkTaskDO::getUserId, userId);
        }
        queryWrapper.eqIfPresent(ZkTaskDO::getUserId, reqVO.getUserId());
        List<String> statusArr = reqVO.selectStatusArr();
        if(EasyListUtil.isNotEmpty(statusArr)) {
            queryWrapper.in(ZkTaskDO::getStatus, statusArr);
        }
        // BaseDO.@TableLogic 被注释掉了，须显式排除软删，否则废单（如 226/228-231）仍进列表
        queryWrapper.eq(ZkTaskDO::getDeleted, false);
        queryWrapper.orderByAsc(ZkTaskDO::getTaskType).orderByDesc(ZkTaskDO::getId);
        return selectPage(reqVO, queryWrapper);
    }

    default List<ZkTaskDO> selectList(ZkTaskExportReqVO reqVO) {
        return selectList(new LambdaQueryWrapperX<ZkTaskDO>()
                .eqIfPresent(ZkTaskDO::getBusId, reqVO.getBusId())
                .likeIfPresent(ZkTaskDO::getTaskName, reqVO.getTaskName())
                .eqIfPresent(ZkTaskDO::getTaskContent, reqVO.getTaskContent())
                .eqIfPresent(ZkTaskDO::getTaskPoint, reqVO.getTaskPoint())
                .eqIfPresent(ZkTaskDO::getTaskSummary, reqVO.getTaskSummary())
                .eqIfPresent(ZkTaskDO::getUserId, reqVO.getUserId())
                .likeIfPresent(ZkTaskDO::getUserName, reqVO.getUserName())
                .eqIfPresent(ZkTaskDO::getDeptId, reqVO.getDeptId())
                .eqIfPresent(ZkTaskDO::getStatus, reqVO.getStatus())
                .betweenIfPresent(ZkTaskDO::getCreateTime, reqVO.getCreateTime())
                .eqIfPresent(ZkTaskDO::getFid, reqVO.getFid())
                .eqIfPresent(ZkTaskDO::getProcessInstanceId, reqVO.getProcessInstanceId())
                .orderByDesc(ZkTaskDO::getId));
    }

}
