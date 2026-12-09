package cn.iocoder.yudao.module.fish.controller.admin.zkpondfishdetail.to;

import cn.iocoder.yudao.framework.common.exception.CommonException;
import cn.iocoder.yudao.framework.common.util.easy.EasyListUtil;
import com.alibaba.fastjson.JSON;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Objects;
import java.util.List;

/**
 * @创建人 lr
 * @创建时间 2025-03-10
 * @描述
 */
@Data
@NoArgsConstructor
public class DetailJson {

    private List<DetailJsonItem> detailJson;

    public DetailJson(List<DetailJsonItem> detailJson) {
        this.detailJson = detailJson;
    }

    /** 旧批次可能只有鱼种编号。缺少的分项留空，等实际盘点后再保存。 */
    public static DetailJson readStock(String stored, String fishTypes) {
        DetailJson result = StringUtils.isBlank(stored) ? null : JSON.parseObject(stored, DetailJson.class);
        if (result == null) result = new DetailJson();
        if (result.detailJson == null) result.detailJson = new ArrayList<>();
        List<DetailJsonItem> items = result.detailJson;
        items.removeIf(Objects::isNull);
        String[] types = StringUtils.split(fishTypes, ",，");
        if (types != null && types.length > 1) {
            for (String raw : types) {
                String type = raw.trim();
                if (!type.isEmpty() && items.stream().noneMatch(item -> type.equals(item.getFishType()))) {
                    items.add(new DetailJsonItem(type, null, null));
                }
            }
        }
        return result;
    }

    /** 只按盘点结果修改混养分项，保留每个鱼种的编号、规格和批次信息。 */
    public static String correctStock(String stored, String fishTypes, Long previous, Long total, List<DetailJsonItem> counts) {
        if (total == null) return stored;
        if (total < 0) throw new CommonException(400, "存塘尾数不能为负数");
        DetailJson detail = readStock(stored, fishTypes);
        List<DetailJsonItem> items = detail.getDetailJson();
        if (items.isEmpty()) {
            if (counts == null || counts.isEmpty()) return stored;
            validateTotal(counts, total);
            return JSON.toJSONString(new DetailJson(counts));
        }
        if (counts == null || counts.isEmpty()) {
            if (items.size() == 1) {
                items.get(0).setFishNum(total);
            } else if (!Objects.equals(previous, total)) {
                throw new CommonException(400, "混养池须逐个填写各鱼种的实际尾数");
            } else {
                return stored;
            }
        } else {
            validateTotal(counts, total);
            if (counts.size() != items.size()) throw new CommonException(400, "鱼种明细已变化，请刷新后重新盘点");
            for (int i = 0; i < items.size(); i++) {
                DetailJsonItem actual = counts.get(i);
                DetailJsonItem item = items.get(i);
                if (item == null || !Objects.equals(item.getProductNo(), actual.getProductNo())
                        || !Objects.equals(item.getFishType(), actual.getFishType())
                        || !Objects.equals(item.getFishSpec(), actual.getFishSpec())) {
                    throw new CommonException(400, "鱼种或规格已变化，请刷新后重新盘点");
                }
                item.setFishNum(actual.getFishNum());
            }
        }
        return JSON.toJSONString(detail);
    }

    private static void validateTotal(List<DetailJsonItem> counts, long total) {
        long remaining = total;
        for (DetailJsonItem item : counts) {
            if (item == null || item.getFishNum() == null || item.getFishNum() < 0) {
                throw new CommonException(400, "每个鱼种都应填写非负整数尾数");
            }
            if (item.getFishNum() > remaining) throw new CommonException(400, "各鱼种尾数之和须等于修正后的总尾数");
            remaining -= item.getFishNum();
        }
        if (remaining != 0) throw new CommonException(400, "各鱼种尾数之和须等于修正后的总尾数");
    }

    public static DetailJson build(DetailJsonItem detailJsonItem) {
        List<DetailJsonItem> detailJson = new ArrayList<>();
        detailJson.add(detailJsonItem);
        DetailJson json = new DetailJson(detailJson);
        return json;
    }

    public void update(DetailJsonItem detailJsonItem, Integer addType) {
        if(EasyListUtil.isEmpty(detailJson)) {
            // detailJson 为空
            detailJson = new ArrayList<>();
            detailJson.add(detailJsonItem);
        }else {
            // 1. detailJson 不为空，需要更新 当前鱼苗数量
            DetailJsonItem currItem = getCurrItem(detailJsonItem);
            if(currItem == null) {
                // 1.1 之前没有投放过该类型，直接添加
                detailJson.add(detailJsonItem);
            } else {
                // 1.1 投放过，直接修改
                Long resNum = addType>=0? currItem.getFishNum()+detailJsonItem.getFishNum():currItem.getFishNum()-detailJsonItem.getFishNum();
                currItem.setFishName(detailJsonItem.getFishName());
                currItem.setFishNum(resNum);
            }
        }
    }

    public DetailJsonItem getCurrItem(DetailJsonItem detailJsonItem) {
        for(DetailJsonItem curr : detailJson) {
            if(StringUtils.equals(curr.getProductNo(), detailJsonItem.getProductNo())) { // curr.getFishType(), detailJsonItem.getFishType()
                return curr;
            }
        }
        return null;
    }

}
