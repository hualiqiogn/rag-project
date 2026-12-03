package com.qidianit.rag.ingest.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.ingest.entity.CrawlLog;
import com.qidianit.rag.ingest.entity.CrawlTask;
import com.qidianit.rag.ingest.entity.KbDocument;
import com.qidianit.rag.ingest.mapper.CrawlLogMapper;
import com.qidianit.rag.ingest.mapper.CrawlTaskMapper;
import com.qidianit.rag.ingest.mapper.KbDocumentMapper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.DigestUtils;
import org.springframework.web.client.RestTemplate;

import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 采集执行引擎
 *
 * <p>流程：解析 crawl_config → 按 source_type 抓取 → (kb_id, source_url) 去重
 * → 正文落盘 → 写 kb_document(status=0) → 写 crawl_log → 回写任务统计。
 *
 * <p>最重要的一条约束：无论成功还是异常，run_status 必须复位。
 * 所以统计回写放在 finally，不在 try 里——漏了这条，任务会永久卡在"运行中"。
 *
 * @author 戴着假发的程序员
 */
@Service
public class CrawlExecutor {

    private static final Logger log = LoggerFactory.getLogger(CrawlExecutor.class);

    /** 单次执行最多入库条数：防止配个 maxItems=9999 把库和磁盘打满 */
    private static final int MAX_ITEMS_HARD_LIMIT = 50;

    private static final String USER_AGENT = "rag-ingest-crawler/1.0 (teaching project)";

    private final CrawlTaskMapper taskMapper;
    private final CrawlLogMapper logMapper;
    private final KbDocumentMapper docMapper;
    private final DocumentIndexPipelineService indexPipeline;
    private final RestTemplate crawlRestTemplate;
    private final ObjectMapper objectMapper;

    /** 正文落盘目录；Nacos 没配就用默认值（有默认值才不会启动失败） */
    @Value("${rag.crawl.storage:./data/crawl}")
    private String storagePath;

    /**
     * 同一任务两次执行的最小间隔（秒）；0 表示不限制。
     * 采集是对外部站点的重复访问，短时间内反复点"立即执行"等于对目标站开火——
     * 限的是任务级频率，不是单条请求间隔（单次抓取只有一两个 HTTP 请求，
     * 循环里加 sleep 是给不存在的问题做优化）。
     */
    @Value("${rag.crawl.min-interval-seconds:60}")
    private long minIntervalSeconds;

    public CrawlExecutor(CrawlTaskMapper taskMapper,
                         CrawlLogMapper logMapper,
                         KbDocumentMapper docMapper,
                         DocumentIndexPipelineService indexPipeline,
                         @Qualifier("crawlRestTemplate") RestTemplate crawlRestTemplate,
                         ObjectMapper objectMapper) {
        this.taskMapper = taskMapper;
        this.logMapper = logMapper;
        this.docMapper = docMapper;
        this.indexPipeline = indexPipeline;
        this.crawlRestTemplate = crawlRestTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * 执行一次采集（同步方法，调用方负责丢线程池）
     */
    public void execute(CrawlTask task) {
        checkRateLimit(task);
        int total = 0;
        int success = 0;
        int fail = 0;
        int skip = 0;
        long start = System.currentTimeMillis();
        String message = "未执行";
        try {
            JsonNode cfg = readConfig(task.getCrawlConfig());
            List<CrawledItem> items = switch (task.getSourceType()) {
                case "mock" -> mockItems(cfg);
                case "api" -> apiItems(task, cfg);
                case "web" -> webItems(task, cfg);
                default -> throw new BizException(500, "不支持的来源类型：" + task.getSourceType());
            };
            total = items.size();
            for (CrawledItem item : items) {
                // 去重键 (kb_id, source_url) 放到 insert 的 where not exists 里，
                // 一条 SQL 完成判重+插入；原来的 count-then-insert 并发下会双插。
                // 先把正文落盘再插入：插入被跳过时删掉刚写的临时文件，避免垃圾堆积。
                KbDocument doc = buildDocument(task, item);
                if (docMapper.insertIfAbsent(doc) == 0) {
                    deleteOrphanFile(doc.getFilePath());
                    skip++;
                    continue;
                }
                docMapper.incrementDocCount(task.getKbId());
                // 采集进来的文档也是文档：落库后自动进索引管线。
                // 以前只写 status=0 等手动触发，采集完永远搜不到——
                // 这里 submit 是异步入队，不阻塞采集循环；单篇入队失败不能
                // 拖垮整批（队列满/瞬时异常时留待管理页手动重试）。
                try {
                    indexPipeline.submit(doc.getId());
                } catch (Exception e) {
                    log.warn("采集文档自动入队失败，可手动重试：docId={}，{}", doc.getId(), e.getMessage());
                }
                success++;
            }
            message = "共 " + total + " 条，新增 " + success + " 条，去重跳过 " + skip + " 条";
            writeLog(task.getId(), task.getSourceUrl(), 0, message, success,
                    System.currentTimeMillis() - start);
            log.info("采集任务 {} 执行完成：{}", task.getId(), message);
        } catch (Exception e) {
            fail = 1;
            message = "执行失败：" + rootMessage(e);
            writeLog(task.getId(), task.getSourceUrl(), 1, message, 0,
                    System.currentTimeMillis() - start);
            log.warn("采集任务 {} 执行失败", task.getId(), e);
        } finally {
            // 这一句是命门：少了它，任务永久卡在 run_status=1
            taskMapper.updateRunResult(task.getId(), truncate(message, 500), total, success, fail);
        }
    }

    // ==================== 三种来源 ====================

    /**
     * 任务级限速：距上次执行不足配置间隔就拒绝
     *
     * <p>lastRunTime 为空（从未跑过）不拦；配置为 0 或负数视为关闭限速。
     * 拒绝时抛业务异常，执行状态由调用方的捕获逻辑复位——
     * 限速拒绝不计入失败统计，写日志会误导运营以为抓取出了问题。
     */
    private void checkRateLimit(CrawlTask task) {
        if (minIntervalSeconds <= 0 || task.getLastRunTime() == null) {
            return;
        }
        long elapsedSeconds = java.time.Duration.between(
                task.getLastRunTime(), java.time.LocalDateTime.now()).getSeconds();
        if (elapsedSeconds < minIntervalSeconds) {
            long waitSeconds = minIntervalSeconds - elapsedSeconds;
            throw new BizException(429, "任务 " + waitSeconds
                    + " 秒前刚执行过，为避免频繁访问目标站点，请 " + waitSeconds + " 秒后再试");
        }
    }

    /** mock：不依赖网络，课堂上一定成功的那条退路 */
    private List<CrawledItem> mockItems(JsonNode cfg) {
        int count = clamp(cfg.path("count").asInt(3), 1, MAX_ITEMS_HARD_LIMIT);
        String topic = cfg.path("topic").asText("内置样例");
        List<CrawledItem> list = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            list.add(new CrawledItem(
                    topic + "（样例 " + i + "）",
                    "这是内置样例采集生成的第 " + i + " 条演示文档。主题：" + topic + "。\n"
                            + "它不访问任何外部网络，用来验证「任务 → 抓取 → 去重 → 落库」整条链路是否通畅。",
                    // URL 稳定：第二次执行会被去重全部跳过，正好演示去重生效
                    "mock://sample/" + i,
                    "txt"));
        }
        return list;
    }

    /** api：开放 JSON 接口，按 itemsPath 取数组，按字段名取值 */
    private List<CrawledItem> apiItems(CrawlTask task, JsonNode cfg) throws Exception {
        URI uri = assertPublicUrl(task.getSourceUrl());
        // 必须传 URI 对象，不能传 String：RestTemplate 会把 String 当 URI 模板处理，
        // URL 里已经编码的 %20 会被二次编码成 %2520，查询串被改坏，
        // 接口照样返回 200，但结果集是空的——排查起来非常费劲。
        String body = crawlRestTemplate.getForObject(uri, String.class);
        if (body == null || body.isBlank()) {
            throw new BizException(502, "接口返回为空");
        }
        String itemsPath = cfg.path("itemsPath").asText("items");
        JsonNode arr = readPath(objectMapper.readTree(body), itemsPath);
        if (arr == null || !arr.isArray()) {
            throw new BizException(502, "itemsPath 没命中数组：" + itemsPath);
        }
        String titleField = cfg.path("titleField").asText("title");
        String contentField = cfg.path("contentField").asText("content");
        String urlField = cfg.path("urlField").asText("url");
        String urlPrefix = cfg.path("urlPrefix").asText("");
        int max = clamp(cfg.path("maxItems").asInt(10), 1, MAX_ITEMS_HARD_LIMIT);

        List<CrawledItem> list = new ArrayList<>();
        for (JsonNode node : arr) {
            if (list.size() >= max) {
                break;
            }
            String title = textOf(node, titleField);
            String url = urlPrefix + nullToEmpty(textOf(node, urlField));
            if (title == null || url.isBlank()) {
                continue;   // 缺标题或缺 URL 的条目没法溯源，直接丢
            }
            // 落库的 doc_type 必须是白名单内的扩展名：api 抽出来的 content 已是纯文本，
            // 记成 json 会让索引管线找不到解析策略（策略按 txt/html 路由）
            list.add(new CrawledItem(title, nullToEmpty(textOf(node, contentField)), url, "txt"));
        }
        return list;
    }

    /** web：jsoup 按 CSS 选择器抽正文 */
    private List<CrawledItem> webItems(CrawlTask task, JsonNode cfg) throws Exception {
        assertPublicUrl(task.getSourceUrl());
        // 不跟随重定向：assertPublicUrl 只校验了初始 URL，
        // 302 到内网地址就绕过了 SSRF 防护。
        Document doc = Jsoup.connect(task.getSourceUrl())
                .userAgent(USER_AGENT)
                .timeout(20_000)
                .followRedirects(false)
                .get();
        String selector = cfg.path("contentSelector").asText("article");
        Elements blocks = doc.select(selector);
        if (blocks.isEmpty()) {
            throw new BizException(502, "选择器没匹配到任何元素：" + selector);
        }
        int max = clamp(cfg.path("maxItems").asInt(1), 1, MAX_ITEMS_HARD_LIMIT);
        boolean single = "single".equalsIgnoreCase(cfg.path("mode").asText("single"));

        List<CrawledItem> list = new ArrayList<>();
        for (Element el : blocks) {
            if (list.size() >= max) {
                break;
            }
            String content = el.text();
            if (content.isBlank()) {
                continue;
            }
            String title = firstNonBlank(
                    el.select("h1").first() == null ? null : el.select("h1").first().text(),
                    el.select("h2").first() == null ? null : el.select("h2").first().text(),
                    doc.title());
            // 一页多块时用 #1 #2 区分 URL，否则每块共用同一个 URL，去重会把后面几块全吃掉
            String url = (single || blocks.size() == 1)
                    ? task.getSourceUrl()
                    : task.getSourceUrl() + "#" + (list.size() + 1);
            list.add(new CrawledItem(title, content, url, "html"));
            if (single) {
                break;
            }
        }
        return list;
    }

    // ==================== 落库与留痕 ====================

    /**
     * 组装文档行。正文落盘后 file_path 指过去——
     * kb_document 没有正文列，索引管线读文件，与"本地上传"完全同构。
     */
    private KbDocument buildDocument(CrawlTask task, CrawledItem item) {
        byte[] bytes = item.content().getBytes(StandardCharsets.UTF_8);
        String path = saveContent(task.getId(), bytes);

        KbDocument doc = new KbDocument();
        doc.setKbId(task.getKbId());
        doc.setDocName(truncate(item.title(), 255));
        doc.setDocType(item.docType());
        doc.setFilePath(path);
        doc.setFileSize((long) bytes.length);
        doc.setFileMd5(DigestUtils.md5DigestAsHex(bytes));
        doc.setPageCount(0);
        doc.setStatus(0);          // 待处理，交给索引管线
        doc.setChunkCount(0);
        doc.setSourceType(2);      // 2 = 采集入库
        doc.setSourceUrl(truncate(item.url(), 1000));
        doc.setDeleted(0);
        doc.setCreateBy(task.getCreateBy());
        doc.setCreateTime(LocalDateTime.now());
        return doc;
    }

    private String saveContent(Long taskId, byte[] bytes) {
        try {
            Path dir = Paths.get(storagePath).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Path file = dir.resolve(taskId + "-" + UUID.randomUUID() + ".txt");
            Files.write(file, bytes);
            return file.toString();
        } catch (Exception e) {
            // 落盘失败就别写库了：写了 file_path 也是空指向，下游一定读不到
            throw new BizException(500, "正文落盘失败：" + rootMessage(e));
        }
    }

    /**
     * 删除去重时未入库的孤立正文文件
     *
     * @param path 正文落盘路径，为空时不处理
     */
    private void deleteOrphanFile(String path) {
        if (path == null || path.isBlank()) {
            return;
        }
        try {
            Files.deleteIfExists(Paths.get(path));
        } catch (Exception e) {
            // 删不掉只是留点磁盘垃圾，不影响业务，记 warn 即可
            log.warn("删除孤立采集正文失败：{}，{}", path, e.getMessage());
        }
    }

    private void writeLog(Long taskId, String url, int status, String message, int itemCount, long cost) {
        try {
            CrawlLog entry = new CrawlLog();
            entry.setTaskId(taskId);
            entry.setUrl(truncate(url, 1000));
            entry.setCrawlStatus(status);
            entry.setMessage(truncate(message, 2000));
            entry.setItemCount(itemCount);
            entry.setCostTime(cost);
            entry.setCrawlTime(LocalDateTime.now());
            logMapper.insert(entry);
        } catch (Exception e) {
            // 日志写失败不能影响主流程：已经落库的采集结果比日志重要
            log.warn("写采集日志失败 taskId={}", taskId, e);
        }
    }

    // ==================== 工具 ====================

    private JsonNode readConfig(String json) {
        try {
            if (json == null || json.isBlank()) {
                return objectMapper.createObjectNode();
            }
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new BizException(400, "crawl_config 不是合法 JSON：" + rootMessage(e));
        }
    }

    /** 按 "resultList.result" 这种点路径逐层取节点 */
    private JsonNode readPath(JsonNode root, String path) {
        JsonNode cur = root;
        for (String seg : path.split("\\.")) {
            if (cur == null || seg.isBlank()) {
                return null;
            }
            cur = cur.get(seg);
        }
        return cur;
    }

    /**
     * SSRF 防护：拒绝内网 / 回环地址。
     * 采集天然是"服务端去访问用户给的地址"，不拦的话一个 source_url
     * 就能让服务器去摸内网数据库、元数据服务。
     *
     * <p>返回已解析的 URI：调用方拿它去发请求，能避免 RestTemplate
     * 把字符串当 URI 模板二次编码。
     */
    private URI assertPublicUrl(String url) {
        if (url == null || url.isBlank()) {
            throw new BizException(400, "来源地址为空");
        }
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (host == null) {
                throw new BizException(400, "来源地址不合法：" + url);
            }
            InetAddress addr = InetAddress.getByName(host);
            if (addr.isLoopbackAddress() || addr.isSiteLocalAddress()
                    || addr.isLinkLocalAddress() || addr.isAnyLocalAddress()) {
                throw new BizException(400, "不允许采集内网地址：" + host);
            }
            return uri;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(400, "来源地址无法解析：" + url);
        }
    }

    private static String textOf(JsonNode node, String field) {
        JsonNode v = node == null ? null : node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return "未命名";
    }

    private static int clamp(int v, int min, int max) {
        return Math.min(Math.max(v, min), max);
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t.getClass().getSimpleName() + ": " + t.getMessage();
    }

    /** 抓取到的一条原始内容（还没落库） */
    private record CrawledItem(String title, String content, String url, String docType) {
    }
}
