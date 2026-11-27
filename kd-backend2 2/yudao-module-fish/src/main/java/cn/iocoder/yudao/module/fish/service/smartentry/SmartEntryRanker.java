package cn.iocoder.yudao.module.fish.service.smartentry;

import java.util.*;

/**
 * 词面打分、title/tag 语义重叠、RRF 融合、标题去重。
 */
public final class SmartEntryRanker {
    public static final int RRF_K = 60;

    private SmartEntryRanker() {}

    public static double lexicalScore(String title, String content, String tagsBlob,
                                      Collection<String> primary, Collection<String> expanded) {
        String t = safe(title);
        String c = safe(content);
        String tags = safe(tagsBlob);
        Set<String> primarySet = toSet(primary);
        double score = 0;
        int primaryHits = 0;
        Set<String> seen = new HashSet<>();
        for (String term : expanded == null ? List.<String>of() : expanded) {
            if (term == null || term.isBlank() || !seen.add(term)) continue;
            boolean isPrimary = primarySet.contains(term);
            double titleW = isPrimary ? 6.0 : 3.5;
            double tagW = isPrimary ? 4.0 : 2.5;
            double bodyW = isPrimary ? 2.0 : 1.2;
            boolean hit = false;
            if (t.contains(term)) { score += titleW; hit = true; }
            else if (!tags.isEmpty() && tags.contains(term)) { score += tagW; hit = true; }
            else if (c.contains(term)) { score += bodyW; hit = true; }
            if (hit && isPrimary) primaryHits++;
        }
        if (primaryHits >= 2) score += primaryHits * 1.5;
        return score;
    }

    /**
     * 查询与文档的字 bigram 余弦（约 0~1）。
     * 语义路优先用 title+tag，避免长正文稀释。
     */
    public static double semanticOverlap(String query, String document) {
        Map<String, Integer> q = bigrams(query);
        Map<String, Integer> d = bigrams(document);
        if (q.isEmpty() || d.isEmpty()) return 0;
        double dot = 0, nq = 0, nd = 0;
        for (var e : q.entrySet()) {
            nq += e.getValue() * e.getValue();
            Integer dv = d.get(e.getKey());
            if (dv != null) dot += e.getValue() * dv;
        }
        for (int v : d.values()) nd += v * v;
        if (nq <= 0 || nd <= 0) return 0;
        return dot / (Math.sqrt(nq) * Math.sqrt(nd));
    }

    /** 语义路排序分：同义词展开后的 query 对 title+tag 的重叠 + 轻量词面命中。 */
    public static double semanticLaneScore(String queryExpanded, String title, String tags,
                                           Collection<String> primary, Collection<String> expanded) {
        String doc = safe(title) + " " + safe(tags);
        double overlap = semanticOverlap(queryExpanded, doc);
        double lex = lexicalScore(title, "", tags, primary, expanded);
        return overlap * 10.0 + Math.min(lex, 12.0) * 0.25;
    }

    /**
     * Reciprocal Rank Fusion：各路按名次贡献 1/(k+rank)，回避量纲问题。
     * @param rankedLists 每路已按相关性降序的结果（id 字段必填）
     */
    public static List<Map<String, Object>> rrfFuse(List<List<Map<String, Object>>> rankedLists, int topN) {
        Map<String, Map<String, Object>> byId = new LinkedHashMap<>();
        Map<String, Double> rrf = new HashMap<>();
        Map<String, List<String>> paths = new HashMap<>();
        for (int li = 0; li < rankedLists.size(); li++) {
            List<Map<String, Object>> list = rankedLists.get(li);
            if (list == null) continue;
            String lane = "lane" + (li + 1);
            for (int i = 0; i < list.size(); i++) {
                Map<String, Object> hit = list.get(i);
                String id = String.valueOf(hit.get("id"));
                if (id.isBlank() || "null".equals(id)) continue;
                byId.putIfAbsent(id, hit);
                double add = 1.0 / (RRF_K + i + 1);
                rrf.merge(id, add, Double::sum);
                paths.computeIfAbsent(id, k -> new ArrayList<>()).add(lane + "@" + (i + 1));
            }
        }
        List<Map.Entry<String, Double>> order = new ArrayList<>(rrf.entrySet());
        order.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        List<Map<String, Object>> out = new ArrayList<>();
        for (var e : order) {
            if (out.size() >= topN) break;
            Map<String, Object> hit = new LinkedHashMap<>(byId.get(e.getKey()));
            hit.put("score", Math.round(e.getValue() * 10000.0) / 10000.0);
            hit.put("rrfScore", hit.get("score"));
            hit.put("matchPath", String.join(",", paths.getOrDefault(e.getKey(), List.of())));
            out.add(hit);
        }
        return out;
    }

    /** 按规范化标题合并同名节点，保留多来源 id。 */
    public static List<Map<String, Object>> mergeByTitle(List<Map<String, Object>> hits) {
        LinkedHashMap<String, Map<String, Object>> merged = new LinkedHashMap<>();
        for (Map<String, Object> hit : hits) {
            String title = Objects.toString(hit.get("title"), "").trim();
            String key = title.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
            if (key.isEmpty()) key = "id:" + hit.get("id");
            Map<String, Object> src = sourceRef(hit);
            if (!merged.containsKey(key)) {
                Map<String, Object> row = new LinkedHashMap<>(hit);
                List<Map<String, Object>> sources = new ArrayList<>();
                sources.add(src);
                row.put("sources", sources);
                List<Object> ids = new ArrayList<>();
                ids.add(hit.get("id"));
                row.put("ids", ids);
                merged.put(key, row);
            } else {
                Map<String, Object> row = merged.get(key);
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> sources = (List<Map<String, Object>>) row.get("sources");
                @SuppressWarnings("unchecked")
                List<Object> ids = (List<Object>) row.get("ids");
                Object id = hit.get("id");
                if (ids.stream().noneMatch(x -> Objects.equals(String.valueOf(x), String.valueOf(id)))) {
                    sources.add(src);
                    ids.add(id);
                }
                String oldContent = Objects.toString(row.get("content"), "");
                String newContent = Objects.toString(hit.get("content"), "");
                if (newContent.length() > oldContent.length()) row.put("content", newContent);
                double oldScore = asDouble(row.get("score"));
                double newScore = asDouble(hit.get("score"));
                if (newScore > oldScore) {
                    row.put("score", hit.get("score"));
                    row.put("rrfScore", hit.get("rrfScore"));
                    row.put("matchPath", hit.get("matchPath"));
                    row.put("semanticScore", hit.get("semanticScore"));
                    row.put("lexicalScore", hit.get("lexicalScore"));
                }
            }
        }
        return new ArrayList<>(merged.values());
    }

    private static Map<String, Object> sourceRef(Map<String, Object> hit) {
        Map<String, Object> src = new LinkedHashMap<>();
        src.put("id", hit.get("id"));
        src.put("kind", hit.get("kind"));
        src.put("source", hit.get("source"));
        if (hit.get("score") != null) src.put("score", hit.get("score"));
        return src;
    }

    private static double asDouble(Object v) {
        if (v instanceof Number n) return n.doubleValue();
        return 0;
    }

    private static Map<String, Integer> bigrams(String text) {
        String s = safe(text).replaceAll("\\s+", "");
        Map<String, Integer> map = new HashMap<>();
        if (s.length() < 2) {
            if (!s.isEmpty()) map.put(s, 1);
            return map;
        }
        for (int i = 0; i < s.length() - 1; i++) {
            String g = s.substring(i, i + 2);
            map.merge(g, 1, Integer::sum);
        }
        return map;
    }

    private static String safe(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    private static Set<String> toSet(Collection<String> items) {
        if (items == null || items.isEmpty()) return Set.of();
        Set<String> set = new HashSet<>();
        for (String i : items) if (i != null && !i.isBlank()) set.add(i);
        return set;
    }
}
