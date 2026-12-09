package cn.iocoder.yudao.module.fish.controller.admin.daping.to;

import java.math.BigDecimal;

public class FeedCoefficientVO {

    /** 累计饲料：未删除 ∧ 有效鱼池 */
    private BigDecimal feedCount;
    /** 与净增重同池集合的投喂量（已排除规格倒挂池），供 FCR */
    private BigDecimal fcrFeedCount;
    private BigDecimal accumulatedWeightGain;
    private Long sumDead;
    private BigDecimal initFishWeight;
    /** 规格倒挂等数据异常鱼池数（已从净增重/FCR 中排除，非按 0 抹平） */
    private Integer anomalyPondCount;
    /** 口径说明，供前端提示 */
    private String dataNote;

    public BigDecimal getFeedCount() {
        return feedCount;
    }

    public void setFeedCount(BigDecimal feedCount) {
        this.feedCount = feedCount;
    }

    public BigDecimal getFcrFeedCount() {
        return fcrFeedCount;
    }

    public void setFcrFeedCount(BigDecimal fcrFeedCount) {
        this.fcrFeedCount = fcrFeedCount;
    }

    public BigDecimal getAccumulatedWeightGain() {
        return accumulatedWeightGain;
    }

    public void setAccumulatedWeightGain(BigDecimal accumulatedWeightGain) {
        this.accumulatedWeightGain = accumulatedWeightGain;
    }

    public Long getSumDead() {
        return sumDead;
    }

    public void setSumDead(Long sumDead) {
        this.sumDead = sumDead;
    }

    public BigDecimal getInitFishWeight() {
        return initFishWeight;
    }

    public void setInitFishWeight(BigDecimal initFishWeight) {
        this.initFishWeight = initFishWeight;
    }

    public Integer getAnomalyPondCount() {
        return anomalyPondCount;
    }

    public void setAnomalyPondCount(Integer anomalyPondCount) {
        this.anomalyPondCount = anomalyPondCount;
    }

    public String getDataNote() {
        return dataNote;
    }

    public void setDataNote(String dataNote) {
        this.dataNote = dataNote;
    }

}
