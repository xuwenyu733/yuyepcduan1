package cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Arrays;

/**
 * @创建人 lr
 * @创建时间 2025-04-17
 * @描述
 */
@Getter
@AllArgsConstructor
public enum PondFishDetailAddTypeEnum {


    DEAD("-2", "死亡")
    ,SALE("-1", "销售")
    ,ADD("1", "投放")
    /** 补苗 / 盘点调增（明细外正变动，fish_num>0） */
    ,ADJUST_UP("2", "补苗盘点调增")
    ,SPLIT("-3", "分池")
    /** 盘点调减（明细外负变动，不含死亡/销售/分出；fish_num>0 表示调减尾数） */
    ,ADJUST_DOWN("-4", "盘点调减");

    /**
     * 状态值
     */
    private final String addType;
    /**
     * 状态名
     */
    private final String name;

}
