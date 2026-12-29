package cn.iocoder.yudao.module.fish.service.zkpondfish;

import cn.iocoder.yudao.framework.common.exception.CommonException;
import cn.iocoder.yudao.framework.common.util.collection.CollectionUtils;
import cn.iocoder.yudao.framework.common.util.easy.EasyListUtil;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to.DetailJson;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to.DetailJsonItem;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpond.ZkPondDO;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfishdetail.ZkPondFishDetailDO;
import cn.iocoder.yudao.module.fish.service.dictdata.DictDataService;
import cn.iocoder.yudao.module.fish.service.dictdata.vo.DictDataVo;
import cn.iocoder.yudao.module.fish.service.zkpond.ZkPondService;
import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import jakarta.annotation.Resource;
import org.springframework.validation.annotation.Validated;

import java.util.*;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfish.vo.*;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfish.ZkPondFishDO;
import cn.iocoder.yudao.framework.common.pojo.PageResult;

// import cn.iocoder.yudao.module.fish.convert.zkpondfish.ZkPondFishConvert;
import cn.iocoder.yudao.module.fish.dal.mysql.zkpondfish.ZkPondFishMapper;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import static cn.iocoder.yudao.module.fish.enums.ErrorCodeConstants.*;

/**
 * 存塘鱼苗 Service 实现类
 *
 * @author 系统管理员
 */
@Service
@Validated
public class ZkPondFishServiceImpl implements ZkPondFishService {

    @Resource
    private ZkPondFishMapper zkPondFishMapper;
    @Resource
    private DictDataService dictDataService;

    @Resource
    private ZkPondService zkPondService;

    @Override
    public Long createZkPondFish(ZkPondFishCreateReqVO createReqVO) {
        // 插入
        ZkPondFishDO zkPondFish = BeanUtils.toBean(createReqVO, ZkPondFishDO.class);
        zkPondFishMapper.insert(zkPondFish);
        // 返回
        return zkPondFish.getId();
    }

    @Override
    public void updateZkPondFish(ZkPondFishUpdateReqVO updateReqVO) {
        // 校验存在
        validateZkPondFishExists(updateReqVO.getId());
        // 更新
        ZkPondFishDO updateObj = BeanUtils.toBean(updateReqVO, ZkPondFishDO.class);
        zkPondFishMapper.updateById(updateObj);
    }

    @Override
    public void deleteZkPondFish(Long id) {
        // 校验存在
        validateZkPondFishExists(id);
        // 删除
        zkPondFishMapper.deleteById(id);
    }

    private void validateZkPondFishExists(Long id) {
        if (zkPondFishMapper.selectById(id) == null) {
            throw exception(ZK_POND_FISH_NOT_EXISTS);
        }
    }

    @Override
    public ZkPondFishDO getZkPondFish(Long id) {
        return zkPondFishMapper.selectById(id);
    }

    @Override
    public List<ZkPondFishDO> getZkPondFishList(Collection<Long> ids) {
        return zkPondFishMapper.selectBatchIds(ids);
    }

    @Override
    public PageResult<ZkPondFishDO> getZkPondFishPage(ZkPondFishPageReqVO pageReqVO) {
        return zkPondFishMapper.selectPage(pageReqVO);
    }

    @Override
    public List<ZkPondFishDO> getZkPondFishList(ZkPondFishExportReqVO exportReqVO) {
        return zkPondFishMapper.selectList(exportReqVO);
    }

    @Override
    public ZkPondFishDO getByPondId(Long pondId) {
        QueryWrapper<ZkPondFishDO> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("pond_id", pondId).eq("deleted", 0).last("limit 1");
        ZkPondFishDO zkPondFishDO = zkPondFishMapper.selectOne(queryWrapper);
        return zkPondFishDO;
    }

    @Override
    public void customInsert(ZkPondFishDO zkPondFishDO) {
        zkPondFishDO.setId(null);
        zkPondFishMapper.insert(zkPondFishDO);
    }

    @Override
    public void customBatchInsert(List<ZkPondFishDO> zkPondFishDOList) {
        if(EasyListUtil.isEmpty(zkPondFishDOList)) return;
        zkPondFishMapper.insertBatch(zkPondFishDOList);
    }

    @Override
    public void customUpdate(ZkPondFishDO zkPondFishDO) {
        zkPondFishMapper.updateById(zkPondFishDO);
    }

    @Override
    public List<ZkPondFishDO> getListByPondIds(Set<Long> pondIds) {
        QueryWrapper<ZkPondFishDO> queryWrapper = new QueryWrapper<>();
        queryWrapper.in("pond_id", pondIds).eq("deleted", 0);
        return zkPondFishMapper.selectList(queryWrapper);
    }

    @Override
    public ZkPondFishDO getByBatchNumber(String batchNumber) {
        QueryWrapper<ZkPondFishDO> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("batch_number", batchNumber).eq("deleted", 0).isNull("pond_id").orderByAsc("id").last("limit 1");
        ZkPondFishDO zkPondFishDO = zkPondFishMapper.selectOne(queryWrapper);
        return zkPondFishDO;
    }

    @Override
    public List<ZkPondFishDO> getList() {
        QueryWrapper<ZkPondFishDO> queryWrapper = new QueryWrapper<ZkPondFishDO>().eq("deleted", 0);
        List<ZkPondFishDO> zkPondFishDOS = zkPondFishMapper.selectList(queryWrapper);
        enhancer_fishInfo(zkPondFishDOS);
        return zkPondFishDOS;
    }

    @Override
    public List<ZkPondFishDO> getListWithSpec() {
        QueryWrapper<ZkPondFishDO> queryWrapper = new QueryWrapper<>();
        queryWrapper.isNotNull("zpf.pond_id"); // isNull("zpf.batch_number");
        List<ZkPondFishDO> list = zkPondFishMapper.getListWithSpec(queryWrapper);
        return list;
    }

    @Override
    public void updatePush(ZkPondFishDetailDO zkPondFishDetailDO, Long differenceData) {
        // differenceData = 原投放数 - 新投放数；投放增量 pushDelta = -differenceData
        ZkPondFishDO pondFishDO = getByPondId(zkPondFishDetailDO.getPondId());
        if (pondFishDO == null) return;
        long diff = differenceData == null ? 0L : differenceData;
        long pushDelta = -diff;
        long currentFish = pondFishDO.build_specInfo(zkPondFishDetailDO.getFishSpec()).getFishNum() == null
                ? 0L : pondFishDO.getFishNum();
        long newFishNum = Math.max(0L, currentFish + pushDelta);
        long currentPush = pondFishDO.getPushFishNum() == null ? 0L : pondFishDO.getPushFishNum();
        pondFishDO.setPushFishNum(Math.max(0L, currentPush + pushDelta));
        pondFishDO.setFishNum(newFishNum);
        adjustDetailJsonDelta(pondFishDO, zkPondFishDetailDO, pushDelta);
        zkPondFishMapper.updateById(pondFishDO);
        // 3. 同步数据到 zk_pond
        zkPondService.customUpdateById(new ZkPondDO(zkPondFishDetailDO.getPondId(), newFishNum,
                zkPondFishDetailDO.getBatchNumber()).build_fishSpec(pondFishDO.getCurrFishSpec() != null ? pondFishDO.getCurrFishSpec() : pondFishDO.getInitFishSpec()));
        // 4. 同步 批次信息
        updatePushByBatchNumber(zkPondFishDetailDO.getBatchNumber(), pushDelta, zkPondFishDetailDO);
    }
    public void updatePushByBatchNumber(String batchNumber, Long differenceData, ZkPondFishDetailDO zkPondFishDetailDO) {
        if(StringUtils.isEmpty(batchNumber)) return;
        ZkPondFishDO pondFishDO = getByBatchNumber(batchNumber);
        if(pondFishDO == null) return;
        pondFishDO.build_push(differenceData).build_specInfo(zkPondFishDetailDO.getFishSpec());
        zkPondFishMapper.updateById(pondFishDO);
    }

    @Override
    public void updateDead(ZkPondFishDetailDO detail, Long differenceData) {
        // 存量变化 = 旧死亡量 - 新死亡量。新增视旧值为 0，删除视新值为 0。
        long liveDelta = differenceData == null ? 0L : differenceData;
        if (liveDelta == 0) return;
        ZkPondFishDO pond = zkPondFishMapper.selectOne(new QueryWrapper<ZkPondFishDO>()
                .eq("pond_id", detail.getPondId()).eq("deleted", 0).last("LIMIT 1 FOR UPDATE"));
        if (pond == null) throw new CommonException(400, "没有有效的存塘记录");
        applyDeathDelta(pond, liveDelta);
        adjustDetailJsonDelta(pond, detail, liveDelta);
        zkPondFishMapper.updateById(pond);

        // 死亡不改变池内批次、品种和打样规格。直接更新数量，防止将混批字符串再次拼入池主档。
        ZkPondDO update = new ZkPondDO(detail.getPondId(), pond.getFishNum());
        if (pond.getCurrFishSpec() != null) update.build_fishSpec(pond.getCurrFishSpec());
        zkPondService.updateById(update);

        String batch = detail.getBatchNumber();
        if (StringUtils.isBlank(batch) || StringUtils.containsAny(batch, ',', '，')) return;
        // 老数据可能没有批次级汇总，或有多条分散的小计。不得新建负库存，也不选任意一条扣减。
        var summaries = zkPondFishMapper.selectList(new QueryWrapper<ZkPondFishDO>()
                .eq("batch_number", batch).eq("deleted", 0).isNull("pond_id")
                .eq(pond.getDeptId() != null, "dept_id", pond.getDeptId()).last("LIMIT 2 FOR UPDATE"));
        if (summaries.size() == 1) {
            ZkPondFishDO summary = summaries.get(0);
            applyDeathDelta(summary, liveDelta);
            zkPondFishMapper.updateById(summary);
        }
    }

    static void applyDeathDelta(ZkPondFishDO fish, long liveDelta) {
        long live = Math.addExact(Objects.requireNonNullElse(fish.getFishNum(), 0L), liveDelta);
        long dead = Math.subtractExact(Objects.requireNonNullElse(fish.getDeadFishNum(), 0L), liveDelta);
        if (live < 0 || dead < 0) throw new CommonException(400, "死亡数量超出可用存量或已登记死亡量");
        fish.setFishNum(live);
        fish.setDeadFishNum(dead);
    }

    private void adjustDetailJsonDelta(ZkPondFishDO pondFishDO, ZkPondFishDetailDO detailDO, long liveFishDelta) {
        if (pondFishDO == null || liveFishDelta == 0L || StringUtils.isBlank(pondFishDO.getDetailJson())) {
            return;
        }
        try {
            DetailJson parsed = JSON.parseObject(pondFishDO.getDetailJson(), DetailJson.class);
            if (parsed == null || EasyListUtil.isEmpty(parsed.getDetailJson())) {
                return;
            }
            List<DetailJsonItem> items = parsed.getDetailJson();
            DetailJsonItem matched = null;
            if (detailDO != null && StringUtils.isNotBlank(detailDO.getProductNo())) {
                for (DetailJsonItem item : items) {
                    if (item != null && StringUtils.equals(item.getProductNo(), detailDO.getProductNo())) {
                        matched = item;
                        break;
                    }
                }
            }
            if (matched == null && detailDO != null && StringUtils.isNotBlank(detailDO.getFishTypes())) {
                for (DetailJsonItem item : items) {
                    if (item != null && StringUtils.equals(item.getFishType(), detailDO.getFishTypes())) {
                        matched = item;
                        break;
                    }
                }
            }
            if (matched == null && items.size() == 1) {
                matched = items.get(0);
            }
            if (matched != null) {
                long cur = matched.getFishNum() == null ? 0L : matched.getFishNum();
                matched.setFishNum(Math.max(0L, cur + liveFishDelta));
                pondFishDO.setDetailJson(JSON.toJSONString(parsed));
            }
        } catch (Exception ignored) {
        }
    }

    /**
     *
     * @param zkPondFishDetailDO
     * @param differenceData 这个是 源分池数-当前分池数，则源分池数+differenceData，目标分池数-differenceData
     */
    @Override
    public void updateSplit(ZkPondFishDetailDO zkPondFishDetailDO, Long differenceData) {
        // 1. 获取数据
        ZkPondFishDO pondFishDO = getByPondId(zkPondFishDetailDO.getPondId());
        ZkPondFishDO targetPondFishDO = getByPondId(zkPondFishDetailDO.getTargetPondId());
        if(pondFishDO == null) return;
        if(targetPondFishDO == null) return;
        // 2. 执行修改
        pondFishDO.build_specInfo(zkPondFishDetailDO.getFishSpec()).build_splitAdd(differenceData);
        zkPondFishMapper.updateById(pondFishDO);
        targetPondFishDO.build_specInfo(zkPondFishDetailDO.getFishSpec()).build_splitReduce(differenceData);
        zkPondFishMapper.updateById(pondFishDO);
        zkPondFishMapper.updateById(targetPondFishDO);
        // 3. 同步数据到 zk_pond
        // zkPondService.updateFishNum(zkPondFishDetailDO.getPondId(), newFishNum);
        zkPondService.customUpdateById(new ZkPondDO(zkPondFishDetailDO.getPondId(),
                pondFishDO.getFishNum(), zkPondFishDetailDO.getBatchNumber()).build_fishSpec(pondFishDO.getCurrFishSpec()));
        // zkPondService.updateFishNum(zkPondFishDetailDO.getTargetPondId(), targetNewFishNum);
        zkPondService.customUpdateById(new ZkPondDO(zkPondFishDetailDO.getTargetPondId(),
                targetPondFishDO.getFishNum(), zkPondFishDetailDO.getBatchNumber()).build_fishSpec(pondFishDO.getCurrFishSpec()));
        // 4. 同步 批次信息
        updateSplitByBatchNumber(zkPondFishDetailDO.getBatchNumber(), -differenceData, zkPondFishDetailDO);
    }
    public void updateSplitByBatchNumber(String batchNumber, Long differenceData, ZkPondFishDetailDO zkPondFishDetailDO) {
        if(StringUtils.isEmpty(batchNumber)) return;
        ZkPondFishDO pondFishDO = getByBatchNumber(batchNumber);
        if(pondFishDO == null) return;
        pondFishDO.build_split(differenceData).build_specInfo(zkPondFishDetailDO.getFishSpec());
        zkPondFishMapper.updateById(pondFishDO);
    }

    @Override
    public List<ZkPondFishDO> selectByPondIdSet(Set<Long> pondIdSet) {
        if(CollectionUtils.isAnyEmpty(pondIdSet)) return new ArrayList<>();
        QueryWrapper<ZkPondFishDO> queryWrapper = new QueryWrapper<>();
        queryWrapper.in("pond_id", pondIdSet).eq("deleted", 0);
        return zkPondFishMapper.selectList(queryWrapper);
    }

    @Override
    public Integer customBatchUpdate(List<ZkPondFishDO> needUpdate) {
        if(EasyListUtil.isEmpty(needUpdate)) return 0;
        zkPondFishMapper.updateBatch(needUpdate, needUpdate.size());
        return needUpdate.size();
    }

    @Override
    public List<ZkPondDO> getByEmptyPondFish() {
        return zkPondFishMapper.getByEmptyPondFish();
    }


    public void enhancer_fishInfo(List<ZkPondFishDO> list) {
        if(EasyListUtil.isEmpty(list)) return;
        // 1. 获取鱼type信息
        List<DictDataVo> dictDataList = dictDataService.getByDictTypes(Arrays.asList("zk_pond_fish_types"));
        // 2. 获取
        for(ZkPondFishDO item : list) {
            for(DictDataVo dict : dictDataList) {
                if(StringUtils.equals(item.getFishTypes(), dict.getValue())) {
                    item.setFishName(dict.getLabel());
                    break;
                }
            }
        }
    }

}
