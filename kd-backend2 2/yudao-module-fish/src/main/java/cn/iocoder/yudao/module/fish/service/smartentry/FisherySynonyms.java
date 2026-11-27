package cn.iocoder.yudao.module.fish.service.smartentry;

import java.util.*;

/**
 * 渔业领域同义词：检索时对 query 词做扩展，不替代原文打分。
 */
public final class FisherySynonyms {
    private FisherySynonyms() {}

    /** 每组互为同义；检索命中组内任一词即可扩展到整组。 */
    private static final List<Set<String>> GROUPS = List.of(
            Set.of("烂鳃", "细菌性烂鳃", "鳃部发黑", "鳃丝腐烂", "烂鳃病", "烂腮", "鳃病"),
            Set.of("水霉", "水霉病", "白毛", "水霉菌"),
            Set.of("赤皮", "赤皮病", "出血性败血症"),
            Set.of("肠炎", "肠炎病", "烂肠"),
            Set.of("锚头蚤", "锚头鳋", "鱼虱"),
            Set.of("溶氧", "溶解氧", "缺氧", "浮头", "泛塘"),
            Set.of("氨氮", "非离子氨", "总氨", "氨氮超标"),
            Set.of("亚硝酸盐", "亚硝", "NO2"),
            Set.of("厌食", "不开口", "不吃料", "不摄食", "吃料差", "摄食量下降", "摄食减弱", "不爱吃料", "吃料少"),
            Set.of("投喂", "喂料", "投饵", "饲料投喂", "投饲"),
            Set.of("鳃丝发黑", "鳃部发黑", "鳃丝腐烂", "花斑鳃"),
            Set.of("水产养殖", "渔业养殖", "养鱼", "淡水养殖", "养殖"),
            Set.of("虾塘", "对虾池", "对虾养殖池", "养虾池", "虾池"),
            Set.of("鱼病", "水产病害", "病害", "鱼病防治", "病害防治"),
            Set.of("草鱼", "鯇鱼", "白鲩"),
            Set.of("鲤鱼", "鲤"),
            Set.of("鲫鱼", "鲫"),
            Set.of("鲈鱼", "加州鲈", "鲈"),
            Set.of("罗非鱼", "非鲫"),
            Set.of("增氧", "增氧机", "曝气", "充氧"),
            Set.of("换水", "加水", "排水", "注水"),
            Set.of("水质", "水色", "水环境"),
            Set.of("鱼池", "养殖池", "池塘", "网箱", "塘口"),
            Set.of("苗种", "鱼苗", "种苗", "放苗"),
            Set.of("用药", "渔药", "防治用药", "消毒")
    );

    private static final Map<String, Set<String>> INDEX = buildIndex();

    private static Map<String, Set<String>> buildIndex() {
        Map<String, Set<String>> map = new HashMap<>();
        for (Set<String> group : GROUPS) {
            Set<String> frozen = Set.copyOf(group);
            for (String word : frozen) {
                map.put(word.toLowerCase(Locale.ROOT), frozen);
            }
        }
        return Map.copyOf(map);
    }

    /** 用已切出的词扩展同义词，保留原词顺序，限制总量。 */
    public static List<String> expand(Collection<String> primaryTerms, int maxTerms) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (primaryTerms != null) {
            for (String term : primaryTerms) {
                if (term == null || term.isBlank()) continue;
                out.add(term);
                Set<String> group = INDEX.get(term.toLowerCase(Locale.ROOT));
                if (group != null) out.addAll(group);
                // 长词内嵌同义词键（如「草鱼细菌性烂鳃病」含「烂鳃」）
                if (term.length() >= 4) {
                    for (Map.Entry<String, Set<String>> e : INDEX.entrySet()) {
                        if (term.contains(e.getKey())) out.addAll(e.getValue());
                    }
                }
                if (out.size() >= maxTerms) break;
            }
        }
        return out.stream().limit(Math.max(1, maxTerms)).toList();
    }

    /** 直接从整句触发同义词（补切词漏掉的长短语）。 */
    public static List<String> expandFromText(String text, int maxExtra) {
        if (text == null || text.isBlank() || maxExtra <= 0) return List.of();
        String lower = text.toLowerCase(Locale.ROOT);
        LinkedHashSet<String> extra = new LinkedHashSet<>();
        for (Map.Entry<String, Set<String>> e : INDEX.entrySet()) {
            if (lower.contains(e.getKey())) {
                extra.addAll(e.getValue());
                if (extra.size() >= maxExtra) break;
            }
        }
        return extra.stream().limit(maxExtra).toList();
    }
}
