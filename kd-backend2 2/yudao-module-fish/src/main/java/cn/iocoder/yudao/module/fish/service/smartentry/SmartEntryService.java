package cn.iocoder.yudao.module.fish.service.smartentry;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.fish.service.zkpond.ZkPondService;
import cn.iocoder.yudao.module.fish.controller.admin.zkpond.vo.ZkPondPageReqVO;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class SmartEntryService {
    private final JdbcTemplate jdbc;
    private final ZkPondService pondService;
    private static final int MAX_FILE = 5 * 1024 * 1024;
    private static final int MAX_TOTAL = 20 * 1024 * 1024;
    private static final Set<String> STOP_WORDS = Set.of("查询", "查看", "一下", "帮我", "请问", "什么", "怎么", "如何", "哪些", "相关", "资料", "数据", "记录", "录入", "最新", "最近", "内容", "数据库", "里面", "里的", "一下子", "分析", "总结");

    public SmartEntryService(DataSource source, ZkPondService pondService) {
        this.jdbc = new JdbcTemplate(source); this.pondService = pondService;
    }

    private long tenant() {
        var user = SecurityFrameworkUtils.getLoginUser();
        Long tenantId = TenantContextHolder.getTenantId();
        if (user == null || user.getId() == null) throw new ServiceException(401, "请先登录");
        if (tenantId == null || !Objects.equals(user.getTenantId(), tenantId)) {
            throw new ServiceException(403, "不能访问其他组织的录入资料");
        }
        return tenantId;
    }

    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> create(String title, String content, String requestId, List<MultipartFile> files) throws IOException {
        return create(title, content, requestId, null, null, null, files);
    }

    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> create(String title, String content, String requestId,
                                      String category, String species, String tags,
                                      List<MultipartFile> files) throws IOException {
        long tenantId = tenant();
        title = title == null ? "" : title.strip();
        content = content == null ? "" : content.strip();
        category = normalizeMeta(category, 64);
        species = normalizeMeta(species, 64);
        tags = normalizeMeta(tags, 255);
        if (title.isEmpty() || title.length() > 160) throw new ServiceException(400, "标题需为 1 至 160 个字符");
        if (content.length() > 20000) throw new ServiceException(400, "文字最多 20000 个字符");
        try { UUID.fromString(requestId); } catch (Exception e) { throw new ServiceException(400, "录入标识无效，请重新打开录入窗口"); }
        List<MultipartFile> uploads = files == null ? List.of() : files;
        if (uploads.size() > 6) throw new ServiceException(400, "一次最多上传 6 张图片");
        if (content.isEmpty() && uploads.isEmpty()) throw new ServiceException(400, "请填写文字或选择图片");
        List<ImageUpload> images = new ArrayList<>();
        long total = 0;
        for (MultipartFile file : uploads) {
            total += file.getSize();
            if (file.isEmpty() || file.getSize() > MAX_FILE || total > MAX_TOTAL) {
                throw new ServiceException(400, "单张图片需小于 5 MB，合计不超过 20 MB");
            }
            byte[] bytes = file.getBytes();
            String mime = detectImageType(bytes);
            String name = Optional.ofNullable(file.getOriginalFilename()).orElse("image").replace('\\', '/');
            name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "_");
            if (name.isBlank()) name = "image";
            if (name.length() > 255) name = name.substring(name.length() - 255);
            images.add(new ImageUpload(name, mime, bytes));
        }
        List<Long> previous = jdbc.queryForList("SELECT id FROM zk_smart_entry WHERE tenant_id=? AND request_id=?", Long.class, tenantId, requestId);
        if (!previous.isEmpty()) return detail(previous.get(0));
        var key = new GeneratedKeyHolder();
        final String finalTitle = title;
        final String finalContent = content;
        final String finalCategory = category;
        final String finalSpecies = species;
        final String finalTags = tags;
        try {
            jdbc.update(connection -> {
                PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO zk_smart_entry (tenant_id,request_id,title,content,category,species,tags,creator) VALUES (?,?,?,?,?,?,?,?)",
                        Statement.RETURN_GENERATED_KEYS);
                ps.setLong(1, tenantId); ps.setString(2, requestId); ps.setString(3, finalTitle);
                ps.setString(4, finalContent); ps.setString(5, finalCategory); ps.setString(6, finalSpecies);
                ps.setString(7, finalTags); ps.setLong(8, SecurityFrameworkUtils.getLoginUserId());
                return ps;
            }, key);
        } catch (DuplicateKeyException e) {
            return detail(jdbc.queryForObject("SELECT id FROM zk_smart_entry WHERE tenant_id=? AND request_id=?", Long.class, tenantId, requestId));
        }
        long entryId = Objects.requireNonNull(key.getKey()).longValue();
        for (ImageUpload image : images) {
            jdbc.update("INSERT INTO zk_smart_entry_image (entry_id,tenant_id,file_name,mime_type,byte_size,sha256,image_data) VALUES (?,?,?,?,?,?,?)",
                    entryId, tenantId, image.name(), image.mime(), image.bytes().length, sha256(image.bytes()), image.bytes());
        }
        return detail(entryId);
    }

    public Map<String, Object> list(int pageNo, int pageSize) {
        long tenantId = tenant();
        int size = Math.max(1, Math.min(20, pageSize));
        int page = Math.max(1, Math.min(100000, pageNo));
        List<Map<String, Object>> rows = jdbc.query(
                "SELECT id,title,content,category,species,tags,creator,create_time FROM zk_smart_entry WHERE tenant_id=? ORDER BY id DESC LIMIT ? OFFSET ?",
                this::entryRow, tenantId, size, (page - 1) * size);
        addImages(rows, tenantId);
        return Map.of("list", rows, "total", Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*) FROM zk_smart_entry WHERE tenant_id=?", Long.class, tenantId)));
    }

    public Map<String, Object> detail(long id) {
        long tenantId = tenant();
        List<Map<String, Object>> rows = jdbc.query(
                "SELECT id,title,content,category,species,tags,creator,create_time FROM zk_smart_entry WHERE tenant_id=? AND id=?",
                this::entryRow, tenantId, id);
        if (rows.isEmpty()) throw new ServiceException(404, "记录不存在或无权访问");
        addImages(rows, tenantId);
        return rows.get(0);
    }

    public ImageUpload image(long id) {
        long tenantId = tenant();
        List<ImageUpload> images = jdbc.query("SELECT file_name,mime_type,image_data FROM zk_smart_entry_image WHERE tenant_id=? AND id=?",
                (rs, row) -> new ImageUpload(rs.getString(1), rs.getString(2), rs.getBytes(3)), tenantId, id);
        if (images.isEmpty()) throw new ServiceException(404, "图片不存在或无权访问");
        return images.get(0);
    }

    public Map<String, Object> search(String question) {
        long tenantId = tenant();
        String q = question == null ? "" : question.strip();
        if (q.isEmpty() || q.length() > 500) throw new ServiceException(400, "查询问题需为 1 至 500 个字符");
        List<String> primary = searchTerms(q);
        LinkedHashSet<String> expandedSet = new LinkedHashSet<>(primary);
        expandedSet.addAll(FisherySynonyms.expand(primary, 28));
        expandedSet.addAll(FisherySynonyms.expandFromText(q, 16));
        // LIKE 只用整词+同义词（含单字品种如「虾」），不再使用切碎的二字噪声
        List<String> expanded = expandedSet.stream().filter(t -> t != null && !t.isBlank()).limit(28).toList();
        boolean browseRecent = q.replaceAll("[\\s，。！？!?]", "").matches("^(?:请|帮我)?(?:查|查询|查看|列出)?(?:最近|最新|全部|所有)(?:的)?(?:录入)?(?:的)?(?:资料|记录|内容|数据)$");
        if (expanded.isEmpty() && !browseRecent) {
            return Map.of("query", q, "hits", List.of(), "notice", "请提供具体关键词；如需浏览资料，可查询“最近录入的资料”。",
                    "searchMode", "empty", "terms", List.of(), "searchedAt", java.time.OffsetDateTime.now().toString());
        }

        List<Map<String, Object>> ranked = new ArrayList<>();
        if (browseRecent) {
            List<Map<String, Object>> entries = jdbc.query(
                    "SELECT id,title,LEFT(content,5000) AS content,category,species,tags,creator,create_time FROM zk_smart_entry WHERE tenant_id=? ORDER BY id DESC LIMIT 8",
                    this::entryRow, tenantId);
            addImages(entries, tenantId);
            ranked.addAll(entries);
        } else {
            String semQuery = (q + " " + String.join(" ", expanded)).trim();

            // —— 路1：LIKE 词面召回（录入 + 知识），候选上限 300，再按词面分排序 ——
            List<Map<String, Object>> lexicalLane = new ArrayList<>();
            List<Object> entryArgs = new ArrayList<>(); entryArgs.add(tenantId);
            String entryFilter = likeFilter("CONCAT(COALESCE(title,''),' ',COALESCE(content,''),' ',COALESCE(category,''),' ',COALESCE(species,''),' ',COALESCE(tags,''))", expanded, entryArgs);
            List<Map<String, Object>> entries = jdbc.query(
                    "SELECT id,title,LEFT(content,5000) AS content,category,species,tags,creator,create_time FROM zk_smart_entry WHERE tenant_id=?" + entryFilter + " ORDER BY id DESC LIMIT 300",
                    this::entryRow, entryArgs.toArray());
            for (Map<String, Object> entry : entries) {
                String tagsBlob = String.join(" ",
                        Objects.toString(entry.get("category"), ""),
                        Objects.toString(entry.get("species"), ""),
                        Objects.toString(entry.get("tags"), ""));
                double lex = SmartEntryRanker.lexicalScore(
                        Objects.toString(entry.get("title"), ""),
                        Objects.toString(entry.get("content"), ""),
                        tagsBlob, primary, expanded);
                entry.put("lexicalScore", Math.round(lex * 100.0) / 100.0);
                entry.put("score", entry.get("lexicalScore"));
                lexicalLane.add(entry);
            }
            List<Object> knowledgeLikeArgs = new ArrayList<>(); knowledgeLikeArgs.add(tenantId);
            String knowledgeFilter = likeFilter("CONCAT(COALESCE(node_title,''),' ',COALESCE(node_describe,''),' ',COALESCE(node_tag,''))", expanded, knowledgeLikeArgs);
            List<Map<String, Object>> knowledgeLike = jdbc.query(
                    "SELECT id,node_title,LEFT(node_describe,4000) AS node_describe,node_tag,create_time FROM zk_konwledge_tree WHERE tenant_id=? AND deleted=0" + knowledgeFilter + " ORDER BY id DESC LIMIT 300",
                    this::knowledgeRow, knowledgeLikeArgs.toArray());
            for (Map<String, Object> hit : knowledgeLike) {
                double lex = SmartEntryRanker.lexicalScore(
                        Objects.toString(hit.get("title"), ""),
                        Objects.toString(hit.get("content"), ""),
                        Objects.toString(hit.get("tags"), ""), primary, expanded);
                hit.put("lexicalScore", Math.round(lex * 100.0) / 100.0);
                hit.put("score", hit.get("lexicalScore"));
                lexicalLane.add(hit);
            }
            lexicalLane.sort((a, b) -> Double.compare(asDouble(b.get("lexicalScore")), asDouble(a.get("lexicalScore"))));
            if (lexicalLane.size() > 80) lexicalLane = new ArrayList<>(lexicalLane.subList(0, 80));

            // —— 路2：知识库全量 title+tag 语义召回（约数百条，内存可承受）——
            List<Map<String, Object>> allKnowledge = jdbc.query(
                    "SELECT id,node_title,LEFT(node_describe,4000) AS node_describe,node_tag,create_time FROM zk_konwledge_tree WHERE tenant_id=? AND deleted=0",
                    this::knowledgeRow, tenantId);
            List<Map<String, Object>> semanticLane = new ArrayList<>();
            for (Map<String, Object> hit : allKnowledge) {
                double semLane = SmartEntryRanker.semanticLaneScore(
                        semQuery,
                        Objects.toString(hit.get("title"), ""),
                        Objects.toString(hit.get("tags"), ""),
                        primary, expanded);
                double overlap = SmartEntryRanker.semanticOverlap(
                        semQuery, Objects.toString(hit.get("title"), "") + " " + Objects.toString(hit.get("tags"), ""));
                if (semLane < 0.35 && overlap < 0.06) continue;
                hit.put("semanticScore", Math.round(overlap * 1000.0) / 1000.0);
                hit.put("score", Math.round(semLane * 100.0) / 100.0);
                semanticLane.add(hit);
            }
            semanticLane.sort((a, b) -> Double.compare(asDouble(b.get("score")), asDouble(a.get("score"))));
            if (semanticLane.size() > 30) semanticLane = new ArrayList<>(semanticLane.subList(0, 30));

            // —— RRF 融合两路，再按标题去重 ——
            ranked = SmartEntryRanker.rrfFuse(List.of(lexicalLane, semanticLane), 24);
            ranked = SmartEntryRanker.mergeByTitle(ranked);
            if (ranked.size() > 8) ranked = new ArrayList<>(ranked.subList(0, 8));
            List<Map<String, Object>> entryHits = ranked.stream().filter(h -> "entry".equals(h.get("kind"))).toList();
            addImages(entryHits, tenantId);
        }

        if (Pattern.compile("鱼池|养殖池|网箱|塘口|pond", Pattern.CASE_INSENSITIVE).matcher(q).find()
                || expanded.stream().anyMatch(t -> Set.of("鱼池", "养殖池", "池塘", "网箱", "塘口").contains(t))) {
            var page = new ZkPondPageReqVO(); page.setPageNo(1); page.setPageSize(10);
            var ponds = pondService.getZkPondPage(page);
            StringBuilder body = new StringBuilder("当前可见鱼池总数：" + ponds.getTotal() + "。以下列出当前可见的前 10 条鱼池记录：\n");
            for (var pond : ponds.getList()) body.append(pond.getPondName()).append("；车间：").append(pond.getWorkshopName()).append("；系统：").append(pond.getPondSystemName()).append("；鱼数量：").append(pond.getFishNum()).append("；总重量：").append(pond.getTotalWeight()).append("\n");
            Map<String, Object> pondHit = new LinkedHashMap<>();
            pondHit.put("id", "pond-summary");
            pondHit.put("title", "鱼池数据概览");
            pondHit.put("content", body.toString());
            pondHit.put("source", "业务数据库 · zk_pond");
            pondHit.put("kind", "business");
            pondHit.put("images", List.of());
            pondHit.put("score", 1.0);
            pondHit.put("matchPath", "business_rule");
            ranked.add(0, pondHit);
            ranked = SmartEntryRanker.mergeByTitle(ranked);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("query", q);
        result.put("hits", ranked);
        result.put("entryTotal", Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*) FROM zk_smart_entry WHERE tenant_id=?", Long.class, tenantId)));
        result.put("searchMode", browseRecent ? "recent" : "like_plus_semantic_rrf");
        result.put("terms", primary);
        result.put("expandedTerms", expanded);
        result.put("searchedAt", java.time.OffsetDateTime.now().toString());
        return result;
    }

    private Map<String, Object> knowledgeRow(ResultSet rs, int row) throws SQLException {
        Map<String, Object> hit = new LinkedHashMap<>();
        hit.put("id", "knowledge-" + rs.getLong("id"));
        hit.put("title", rs.getString("node_title"));
        String tag = Objects.toString(rs.getString("node_tag"), "");
        String describe = Objects.toString(rs.getString("node_describe"), "");
        hit.put("content", describe + (tag.isBlank() ? "" : (describe.isBlank() ? "" : "\n") + "标签：" + tag));
        hit.put("category", "");
        hit.put("species", "");
        hit.put("tags", tag);
        hit.put("source", "知识库 · zk_konwledge_tree");
        hit.put("kind", "knowledge");
        hit.put("images", List.of());
        var ts = rs.getTimestamp("create_time");
        hit.put("createdAt", ts == null ? null : ts.toLocalDateTime().toString());
        return hit;
    }

    private static double asDouble(Object v) {
        if (v instanceof Number n) return n.doubleValue();
        return 0;
    }

    private static String normalizeMeta(String value, int max) {
        if (value == null) return null;
        String v = value.strip().replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ");
        if (v.isEmpty()) return null;
        return v.length() > max ? v.substring(0, max) : v;
    }

    private Map<String, Object> entryRow(ResultSet rs, int row) throws SQLException {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", rs.getLong("id"));
        item.put("title", rs.getString("title"));
        item.put("content", rs.getString("content"));
        item.put("category", rs.getString("category"));
        item.put("species", rs.getString("species"));
        item.put("tags", rs.getString("tags"));
        item.put("creator", rs.getLong("creator"));
        item.put("createdAt", rs.getTimestamp("create_time").toLocalDateTime().toString());
        item.put("source", "智能录入 · zk_smart_entry");
        item.put("kind", "entry");
        return item;
    }

    private void addImages(List<Map<String, Object>> rows, long tenantId) {
        for (var entry : rows) {
            var images = jdbc.query("SELECT id,file_name,mime_type,byte_size,sha256 FROM zk_smart_entry_image WHERE tenant_id=? AND entry_id=? ORDER BY id", (rs, row) -> Map.of(
                    "id", rs.getLong("id"), "name", rs.getString("file_name"), "mime", rs.getString("mime_type"), "size", rs.getInt("byte_size"), "sha256", rs.getString("sha256")), tenantId, entry.get("id"));
            entry.put("images", images);
        }
    }

    /** 整词切分（不再把中文全切成相邻二字碎片）。 */
    static List<String> searchTerms(String q) {
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        for (String stop : STOP_WORDS.stream().sorted(Comparator.comparingInt(String::length).reversed()).toList()) q = q.replace(stop, " ");
        Matcher matcher = Pattern.compile("[\\p{IsHan}]+|[a-zA-Z0-9_-]{2,}").matcher(q);
        while (matcher.find()) {
            String word = matcher.group().toLowerCase(Locale.ROOT);
            if (STOP_WORDS.contains(word)) continue;
            if (word.matches("[\\p{IsHan}]+")) {
                if (word.length() >= 1 && word.length() <= 24) terms.add(word);
            } else if (word.length() > 1) {
                terms.add(word);
            }
        }
        return terms.stream().limit(16).toList();
    }

    private String likeFilter(String expression, List<String> terms, List<Object> args) {
        if (terms.isEmpty()) return "";
        List<String> clauses = new ArrayList<>();
        for (String term : terms) {
            clauses.add(expression + " LIKE ? ESCAPE '!'");
            args.add("%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
        }
        return " AND (" + String.join(" OR ", clauses) + ")";
    }

    static String detectImageType(byte[] b) {
        if (b.length >= 24 && b[0] == (byte) 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G' && b[4] == 13 && b[5] == 10 && b[6] == 26 && b[7] == 10) return "image/png";
        if (b.length >= 4 && b[0] == (byte) 0xff && b[1] == (byte) 0xd8 && b[2] == (byte) 0xff) return "image/jpeg";
        if (b.length >= 13 && (new String(b, 0, 6, StandardCharsets.US_ASCII).equals("GIF87a") || new String(b, 0, 6, StandardCharsets.US_ASCII).equals("GIF89a"))) return "image/gif";
        if (b.length >= 16 && new String(b, 0, 4, StandardCharsets.US_ASCII).equals("RIFF") && new String(b, 8, 4, StandardCharsets.US_ASCII).equals("WEBP")) return "image/webp";
        throw new ServiceException(400, "请上传 PNG、JPEG、GIF 或 WebP 图片，不支持其他文件类型");
    }

    private String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    public record ImageUpload(String name, String mime, byte[] bytes) {}
}
