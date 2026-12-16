package cn.iocoder.yudao.module.fish.controller.admin.daping.to;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
public class DaPingOverview3RespVO {

    private BigDecimal totalWorth;
    private List<BiologicalAssetWorthVO> biologicalAssets;
    private List<PondHealthStatusVO> healthList;
    private MortalityStatsVO mortalityStats;
    private PrecisionFeedingVO precisionFeeding;
    private List<GrowthCurveItemVO> growthCurve;
    /** true=当前曲线为 SEED 演示数据（无有效打样时回退） */
    private Boolean growthCurveDemo;
    private FeedCoefficientVO feedCoefficient;

}
