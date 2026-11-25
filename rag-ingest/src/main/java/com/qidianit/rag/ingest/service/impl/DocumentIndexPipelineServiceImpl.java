package com.qidianit.rag.ingest.service.impl;

import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.ingest.doc.DocumentEmbeddingClient;
import com.qidianit.rag.ingest.doc.DocumentReaderStrategy;
import com.qidianit.rag.ingest.doc.DocumentSpliter;
import com.qidianit.rag.ingest.doc.FileResolver;
import com.qidianit.rag.ingest.doc.TextCleaner;
import com.qidianit.rag.ingest.dto.ChunkDraft;
import com.qidianit.rag.ingest.entity.KbDocument;
import com.qidianit.rag.ingest.entity.KbKnowledge;
import com.qidianit.rag.ingest.enums.DocStatusEnum;
import com.qidianit.rag.ingest.mapper.KbKnowledgeMapper;
import com.qidianit.rag.ingest.service.DocumentIndexPipelineService;
import com.qidianit.rag.ingest.service.DocumentIndexService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 文档入库管线实现
 *
 * <p><b>各步的失败语义</b>（决定 catch 里怎么处理）：
 * <table border="1">
 *   <tr><th>步骤</th><th>典型失败</th><th>处理</th></tr>
 *   <tr><td>抢锁 markParsing</td><td>别人正在跑 / 文档已失败待重试</td>
 *       <td>放弃，<b>不写失败状态</b></td></tr>
 *   <tr><td>下载 FileResolver</td><td>MinIO 挂了 / 对象被删</td><td>置 5 + 原因</td></tr>
 *   <tr><td>解析 策略链</td><td>扫描版 PDF 无文字 / 文件损坏 / 类型不支持</td><td>置 5 + 原因</td></tr>
 *   <tr><td>清洗 TextCleaner</td><td>全是页眉页脚噪声 / 每段都短于阈值</td><td>置 5 + 原因</td></tr>
 *   <tr><td>分块 DocumentSpliter</td><td>切出 0 块 / 参数非法</td><td>置 5 + 原因</td></tr>
 *   <tr><td>向量化 EmbeddingClient</td><td>key 无效 / 限流 / 维度不符</td><td>置 5 + 原因</td></tr>
 * </table>
 *
 * <p><b>清洗为什么必须夹在"解析"和"分块"之间</b>：解析器只负责把字符抽出来，
 * 抽出来的东西带着 PDF 的页眉页脚、硬换行、跨行连字符。先切块再清洗的话，
 * {@code chunk_index} 会和块内容失配（统计出 20 块、实际入库 17 条，编号还留空洞）；
 * 不清洗直接切，噪声字符会占掉 chunkSize 的额度，把真正的内容挤到下一块。
 * 状态机把 1→2 定名为「清洗/分块中」正是这个顺序，两步共用一个状态是因为它们
 * 都是本地纯计算、耗时都在毫秒级，拆成两个状态对用户没有信息增量。
 *
 * <p><b>"抢锁失败不写失败"是这里最容易写错的一行</b>：如果把 409 也当成错误写进
 * {@code markFailed}，而那条 SQL 的条件是 {@code status in (0,1,2,3)}——
 * 此刻文档正被另一个线程跑到 status=1，于是<b>正在正常执行的任务被第三方标成失败</b>，
 * 它随后还会继续跑完并把状态改成 4。表现出来就是"状态在失败和完成之间乱跳"。
 * 所以用一个 {@code claimed} 标志把"我有没有执行权"和"我执行得顺不顺利"分开——
 * 前者为 false 时，我对这篇文档一行都不该写。
 *
 * @author 戴着假发的程序员
 */
@Slf4j
@Service
public class DocumentIndexPipelineServiceImpl implements DocumentIndexPipelineService {

    private final DocumentIndexService indexService;

    private final KbKnowledgeMapper knowledgeMapper;

    private final FileResolver fileResolver;

    private final TextCleaner textCleaner;

    private final DocumentSpliter spliter;

    private final DocumentEmbeddingClient embeddingClient;

    private final ThreadPoolTaskExecutor indexExecutor;

    /** 解析策略链，由 Spring 按类型注入全部实现；顺序不重要，各策略的 supports 互斥 */
    private final List<DocumentReaderStrategy> readerStrategies;

    /**
     * {@code @Qualifier} 不能省：将来再加一个线程池 Bean（比如采集任务专用），
     * 按类型注入会直接报 NoUniqueBeanDefinitionException，启动期就挂。
     * 现在只有它一个，按名字写死也不会错，而且意图明确——这条管线只跑在 index- 线程上。
     */
    public DocumentIndexPipelineServiceImpl(DocumentIndexService indexService,
                                            KbKnowledgeMapper knowledgeMapper,
                                            FileResolver fileResolver,
                                            TextCleaner textCleaner,
                                            DocumentSpliter spliter,
                                            DocumentEmbeddingClient embeddingClient,
                                            @Qualifier("indexExecutor") ThreadPoolTaskExecutor indexExecutor,
                                            List<DocumentReaderStrategy> readerStrategies) {
        this.indexService = indexService;
        this.knowledgeMapper = knowledgeMapper;
        this.fileResolver = fileResolver;
        this.textCleaner = textCleaner;
        this.spliter = spliter;
        this.embeddingClient = embeddingClient;
        this.indexExecutor = indexExecutor;
        this.readerStrategies = readerStrategies;
    }

    @Override
    public void submit(Long docId) {
        // ① 文档存在 + 未删除（404）
        KbDocument document = indexService.getIndexableDocument(docId);

        // ② 状态必须是 0。这里读到的状态可能马上就过时，所以只用于"给人一句准确提示"，
        //    真正的互斥在异步线程的 markParsing 里（见类注释）
        DocStatusEnum current = DocStatusEnum.of(document.getStatus());
        if (current != DocStatusEnum.PENDING) {
            throw new BizException(409, "只有「待处理」的文档可以入库，本文档当前状态：" + current.getLabel());
        }

        // ③ 队列余量预检，理由见接口注释（CallerRunsPolicy 会把任务甩回 Tomcat 线程）
        ensureQueueAvailable();

        indexExecutor.execute(() -> run(docId));
        log.info("文档入库任务已入队：docId={}，docName={}，活跃线程={}，排队={}",
                docId, document.getDocName(), activeCount(), queueSize());
    }

    /**
     * 真正的管线：跑在 index- 线程里，任何异常都不允许抛出去
     *
     * <p>抛出去会怎样？{@link ThreadPoolTaskExecutor} 只是把它记进未捕获异常里，
     * 而文档会永远停在 status=1/2/3，页面上看起来"一直在处理中"，重试按钮也不出现
     * （它只对 status=5 显示）——这篇文档彻底卡死，除了直连数据库没有别的出路。
     *
     * @param docId 文档主键
     */
    private void run(Long docId) {
        long start = System.currentTimeMillis();
        // claimed = "我抢到了这篇文档的执行权"。没抢到时，我对它一行数据都不该写
        boolean claimed = false;
        try {
            KbDocument document = indexService.getIndexableDocument(docId);

            // ── 第 1 步：0 → 1，条件更新抢锁。抢不到抛 409，直接进 catch 且 claimed 仍为 false
            indexService.markParsing(docId);
            claimed = true;
            log.info("入库[1/6] 开始解析：docId={}", docId);

            // ── 第 2 步：下载
            byte[] data = fileResolver.load(document);

            // ── 第 3 步：按扩展名路由到解析策略
            List<Document> parsed = readByStrategy(data, document);
            log.info("入库[2/6] 解析完成：docId={}，文件={}KB，解析产物={}段",
                    docId, data.length / 1024, parsed.size());

            // ── 第 4 步：1 → 2，清洗 + 按知识库自己的分块策略切
            indexService.markSplitting(docId);
            KbKnowledge knowledge = requireKnowledge(document.getKbId());
            List<Document> cleaned = clean(parsed, docId);
            List<Document> chunks = spliter.split(cleaned, knowledge);
            if (chunks.isEmpty()) {
                // 清洗已保证每段都够长，走到这里说明分块器本身有问题（参数或实现），
                // 不再是"文件没文字"那类用户可理解的原因
                throw new BizException(500, "清洗后仍未能切出任何分块，请检查分块参数或分块器实现");
            }
            log.info("入库[3/6] 分块完成：docId={}，chunkSize={}，overlap={}，块数={}",
                    docId, knowledge.getChunkSize(), knowledge.getChunkOverlap(), chunks.size());

            // ── 第 5 步：2 → 3，算向量
            indexService.markVectorizing(docId);
            List<String> texts = new ArrayList<>(chunks.size());
            for (Document chunk : chunks) {
                texts.add(chunk.getText());
            }
            List<float[]> vectors = embeddingClient.embedAll(texts, requireDimension(knowledge));
            if (vectors.size() != chunks.size()) {
                // embedAll 内部按批拼接，正常不会错位；错位说明分批逻辑坏了，
                // 此时按位置配对会写出"内容 A 配 向量 B"的脏数据，必须拦
                throw new BizException(500, "向量数量与分块数量不一致：块=" + chunks.size()
                        + "，向量=" + vectors.size());
            }
            log.info("入库[4/6] 向量化完成：docId={}，向量数={}，维度={}",
                    docId, vectors.size(), vectors.get(0).length);

            // ── 第 6 步：3 → 4，同一事务里清旧块 + 写新块 + 回填 chunk_count
            List<ChunkDraft> drafts = new ArrayList<>(chunks.size());
            for (int i = 0; i < chunks.size(); i++) {
                Document chunk = chunks.get(i);
                drafts.add(new ChunkDraft(chunk.getText(), vectors.get(i), chunk.getMetadata()));
            }
            indexService.markCompleted(docId, drafts);

            log.info("入库[6/6] 完成：docId={}，块数={}，总耗时={}ms",
                    docId, drafts.size(), System.currentTimeMillis() - start);
        } catch (Exception e) {
            if (!claimed) {
                // 没抢到执行权：别人正在跑，或文档已被删除 / 状态已被人工改掉。
                // 这是正常并发不是故障——不写库，只留一条 warn 便于对账
                log.warn("入库任务未取得执行权，放弃本次任务（不影响文档状态）：docId={}，原因={}",
                        docId, e.getMessage());
                return;
            }
            // 已经抢到锁却失败：必须把状态写成 5，否则文档永远停在处理中
            indexService.markFailed(docId, e);
            log.error("入库失败：docId={}，耗时={}ms", docId, System.currentTimeMillis() - start, e);
        }
    }

    /**
     * 按扩展名路由到解析策略
     *
     * <p>本地上传的 docName 自带扩展名；采集入库（sourceType=2）的 docName 是网页/接口
     * 标题，天然没有扩展名——此时用文档自身的 doc_type 补上路由依据（采集时已记录类型）。
     * 这样老数据不用改标题，新数据也不用为了路由把标题拼得难看。
     *
     * <p>找不到策略时抛 400 而不是返回空列表：白名单里已放开 pdf/docx/md/txt/html，
     * 走到"没有策略"说明白名单与策略实现脱节（新增了扩展名却没加策略），
     * 这是代码问题，必须让文档置为失败并留下明确原因，而不是静默当成"空文件"。
     *
     * @param data     文件字节
     * @param document 文档实体，提供 docName / docType 用于路由
     * @return 解析产物
     * @throws IOException 解析器内部 IO 故障
     */
    private List<Document> readByStrategy(byte[] data, KbDocument document) throws IOException {
        String fileName = document.getDocName();
        if (fileName == null || fileName.isBlank()) {
            throw new BizException(400, "文档缺少文件名，无法判断解析方式：id=" + document.getId());
        }
        // 采集入库的标题没有扩展名：用 doc_type 补（json 已在采集侧归一为 txt）。
        // 判定用"末尾是 1~5 位字母数字扩展名"的正则，不能用 contains(".")——
        // 标题可能自带句点（如英文缩写、句末标点），contains 会被骗过
        if (!fileName.matches(".*\\.[a-zA-Z0-9]{1,5}$")) {
            String docType = document.getDocType();
            fileName = StringUtils.hasText(docType) ? fileName + "." + docType.toLowerCase() : fileName;
        }
        for (DocumentReaderStrategy strategy : readerStrategies) {
            if (strategy.supports(fileName)) {
                return strategy.read(data, fileName);
            }
        }
        throw new BizException(400, "没有可用的解析策略，文件类型：" + fileName);
    }

    /**
     * 清洗解析产物：逐段规整，丢掉过短的噪声段
     *
     * <p><b>为什么逐段洗，而不是拼成一整篇再洗</b>：解析产物的每一段都带着自己的 metadata
     * （PDF 的页码、Markdown 的标题层级），拼成一篇会把段落边界和元数据一起丢掉，
     * 而分块器恰恰要用段落边界（\n\n）做第一层优先切分。逐段洗、metadata 原样带走，
     * 分块器拿到的结构和解析器给的一模一样，只是内容干净了。
     *
     * <p><b>用构造器而不是 {@code mutate()}</b>：Document 是不可变的，mutate() 会继承
     * 清洗前的旧 id；清洗后文本变了、id 还指向旧内容，后面排查"这个块从哪段来"会对不上号。
     *
     * <p>丢弃的段单独计数并写日志：页眉页脚通常表现为"每页一段、都很短"，
     * 若丢弃数接近总段数，就不该报"文档没文字"，而该报"噪声过多"——
     * 两者处理方式不同（前者让用户换文件，后者可以调低阈值）。
     *
     * @param parsed 解析产物
     * @param docId  文档主键，仅用于日志
     * @return 清洗后的段落
     * @throws BizException 400 全部段落都短于阈值
     */
    private List<Document> clean(List<Document> parsed, Long docId) {
        List<Document> cleaned = new ArrayList<>(parsed.size());
        int dropped = 0;
        for (Document document : parsed) {
            String text = textCleaner.normalize(document.getText());
            if (textCleaner.isTooShort(text)) {
                dropped++;
                continue;
            }
            cleaned.add(new Document(text, document.getMetadata()));
        }
        log.info("入库[3/6] 清洗完成：docId={}，保留={}段，丢弃过短={}段（阈值 {} 字符）",
                docId, cleaned.size(), dropped, textCleaner.getMinChunkLength());
        if (cleaned.isEmpty()) {
            // 与"解析出 0 段"区分开：这里解析是成功的，问题在清洗把内容全判成了噪声。
            // 提示语带上阈值，用户/运维才知道是换文件还是调参数
            throw new BizException(400, "清洗后没有可用文本：所有段落都短于 "
                    + textCleaner.getMinChunkLength()
                    + " 字符，可能是扫描版/纯图片文档，或解析结果几乎全是页眉页脚");
        }
        return cleaned;
    }

    /**
     * 取知识库配置（分块参数 + 向量维度）
     *
     * <p>库被删了怎么办？置失败而不是跳过：文档记录还在说明它本该能检索，
     * 悄悄跳过会让"列表里有一篇完成不了的文档"永远没人处理。
     *
     * @param kbId 知识库主键
     * @return 知识库实体
     * @throws BizException 500 知识库不存在或已删除
     */
    private KbKnowledge requireKnowledge(Long kbId) {
        KbKnowledge knowledge = kbId == null ? null : knowledgeMapper.getById(kbId);
        if (knowledge == null) {
            throw new BizException(500, "文档所属知识库不存在或已被删除：kbId=" + kbId);
        }
        return knowledge;
    }

    /**
     * 维度必须由知识库给出，<b>不给默认值</b>
     *
     * <p>兜底成 1024 看起来"更健壮"，实际是把配置错误藏起来：换了个 768 维的模型，
     * 校验会报"模型产出 768 维、知识库要求 1024 维"，而真实原因是"这个库根本没配维度"，
     * 错误信息把人引向了错误方向。
     *
     * @param knowledge 知识库
     * @return 向量维度
     * @throws BizException 500 未配置维度
     */
    private int requireDimension(KbKnowledge knowledge) {
        if (knowledge.getDimension() == null || knowledge.getDimension() <= 0) {
            throw new BizException(500, "知识库未配置向量维度：kbId=" + knowledge.getId());
        }
        return knowledge.getDimension();
    }

    /** 当前活跃线程数，入队日志用 */
    private int activeCount() {
        return indexExecutor.getActiveCount();
    }

    /** 当前排队任务数，入队日志用 */
    private int queueSize() {
        return indexExecutor.getThreadPoolExecutor().getQueue().size();
    }

    /**
     * 队列余量检查
     *
     * <p>判断条件是"队列满<b>且</b>线程数已达上限"：只判队列满会误伤——
     * 队列满但线程还没扩到 max 时，execute 会新建线程，并不会阻塞调用方。
     * 两个条件同时成立，才是 CallerRunsPolicy 真正会接手的时刻。
     *
     * <p>抛 503 而不是静默排队：需求是"点了就能看到进度"，
     * 排在 200 个任务后面、十分钟不动，前端轮询只会看到一个永远不变的"待处理"。
     *
     * @throws BizException 503 队列已满
     */
    private void ensureQueueAvailable() {
        ThreadPoolExecutor pool = indexExecutor.getThreadPoolExecutor();
        if (pool.getQueue().remainingCapacity() == 0 && pool.getPoolSize() >= pool.getMaximumPoolSize()) {
            throw new BizException(503, "索引队列已满（排队 " + pool.getQueue().size()
                    + " 个任务），请稍后再试");
        }
    }
}
