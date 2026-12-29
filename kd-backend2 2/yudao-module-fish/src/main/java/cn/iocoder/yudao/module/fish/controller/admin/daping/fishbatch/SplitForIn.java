package cn.iocoder.yudao.module.fish.controller.admin.daping.fishbatch;

import cn.iocoder.yudao.framework.common.util.easy.EasyBigDecimalUtil;
import cn.iocoder.yudao.framework.common.util.easy.EasyDateUtil;
import cn.iocoder.yudao.framework.common.util.easy.EasyListUtil;
import cn.iocoder.yudao.module.fish.controller.admin.daping.fishbatch.po.TransferPo;
import cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to.PondFishDetailAddTypeEnum;
import cn.iocoder.yudao.module.fish.dal.dataobject.zkpondfishdetail.ZkPondFishDetailDO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 多层不允许 重复 存塘，则 分池的存塘需要 在 存塘那里作为 分池转入 记录
 */
@Component
@Slf4j
public class SplitForIn {

    public void splitForInExe(List<FishTree> fishTreeList, List<ZkPondFishDetailDO> splits) {
        if (EasyListUtil.isEmpty(fishTreeList) || EasyListUtil.isEmpty(splits)) return;
        // 与分池节点共用经过租户、部门和软删除过滤的明细，避免转入弹窗拉回失效数据。
        Map<Long, List<ZkPondFishDetailDO>> byTarget = splits.stream()
                .collect(Collectors.groupingBy(ZkPondFishDetailDO::getTargetPondId));
        for (FishTree fishTree : fishTreeList) {
            for (FishNode node : fishTree.selectSonNodes()) {
                List<TransferPo> transfers = splitList2TransferList(byTarget.get(node.getPondId()));
                node.getFishNodeDetailList().get(0).build_transferPoList(transfers);
            }
        }
    }

    /**
     * 将 分池列表 转成 转入列表
     * @param zkPondFishDetailDOS
     * @return
     */
    private List<TransferPo> splitList2TransferList(List<ZkPondFishDetailDO> zkPondFishDetailDOS) {
        if(EasyListUtil.isEmpty(zkPondFishDetailDOS)) return new ArrayList<>();
        return zkPondFishDetailDOS.stream().map(obj -> {
            BigDecimal transferSevenDayMortalityRatePer = obj.getSplitAfterDead() == null ? null
                    : EasyBigDecimalUtil.divide(BigDecimal.valueOf(obj.getSplitAfterDead()), BigDecimal.valueOf(obj.getFishNum()));
            return new TransferPo(EasyDateUtil.format(obj.getCreateTime(), "yyyy-MM-dd HH:mm:ss"),
                    obj.getFishNum(), obj.getTargetWeight(), EasyBigDecimalUtil.toNumber(obj.getTargetFishSpec()), obj.getSplitRadio(), obj.getSplitAfterDead(), transferSevenDayMortalityRatePer,
                    PondFishDetailAddTypeEnum.SPLIT.getAddType(), obj.getPondId())
                    .setTransferFishSpecText(obj.getTargetFishSpec())
                    .setSplitPondDetailNum(obj.getPondDetailNum());
        }).toList();
    }

}
