package com.qidianit.rag.ingest.service;

/**
 * 文档入库管线（编排层）：把"下载 → 解析 → 清洗 → 分块 → 向量化 → 落库"串成一条任务，
 * 交给 {@code indexExecutor} 异步执行
 *
 * <p><b>这一层为什么独立于 {@link DocumentIndexService}</b>：后者管"数据库那半边"
 * （状态机 + 分块落库），每个方法同步、可单测；本接口管"把五步串起来 + 决定在哪个线程跑"。
 * 混在一起的后果是：想单独验证"markCompleted 的事务对不对"，得先准备好一个 MinIO 对象
 * 和一个能用的 embedding key。编排与持久化的变化原因完全不同（一个因业务步骤变，
 * 一个因表结构变），拆开才各自稳定。
 *
 * <p><b>整条管线刻意不加 {@code @Transactional}</b>：状态推进的意义就是"即使后面失败，
 * 已推进的状态也要留下"。外面套一个大事务，进程在第 3 步被杀时一切回滚到"待处理"，
 * 看起来像任务从未被领取——那正是这套状态机要避免的假象。
 *
 * <p><b>也不 {@code @Async}</b>：{@code @Async} 走的是另一个默认线程池
 * （SimpleAsyncTaskExecutor，无上限无队列），并且同类自调用会因代理失效而静默变同步。
 * 提交任务的动作必须显式写出来：提交到哪个池、队列满了怎么办，都是要能读懂的逻辑。
 *
 * <p><b>调用时序（前端视角）</b>：
 * <pre>
 *   POST /ingest/document/{id}/index   → 立即 200（任务已入队）
 *   GET  /ingest/document/progress     → 轮询拿 status，页面画进度
 * </pre>
 * 接口不同步等结果，是因为一篇 30 页 PDF 的完整管线要几十秒到几分钟，
 * 让 HTTP 请求挂着等，等于把浏览器超时、网关超时、线程占用三件事一起赌。
 *
 * @author 戴着假发的程序员
 */
public interface DocumentIndexPipelineService {

    /**
     * 提交入库任务（异步）
     *
     * <p>本方法<b>只做同步预检 + 入队</b>，立刻返回。预检三件事：
     * <ol>
     *   <li>文档存在且未删除（否则 404）；</li>
     *   <li>当前状态必须是 0 待处理（否则 409）——让"点错按钮"当场得到人话提示，
     *       而不是提交成功、五秒后轮询发现状态没动；</li>
     *   <li>线程池队列还有余量（否则 503）——{@code indexExecutor} 的拒绝策略是
     *       {@code CallerRunsPolicy}，队列满时任务会在 <b>Tomcat 请求线程</b>里跑完，
     *       一个上传请求被卡几十秒然后超时。对后台任务来说这不是保护，是伪装成成功的拖累。</li>
     * </ol>
     *
     * <p><b>预检不是锁</b>：检查 status=0 与真正抢锁之间有窗口。真正的互斥由异步线程里的
     * {@code markParsing}（{@code update ... where status = 0}）完成，抢不到的任务直接放弃，
     * 不会重复切块——所以点两次"入库"是安全的。
     *
     * @param docId 文档主键
     * @throws com.qidianit.rag.common.exception.BizException 400 参数为空 / 404 文档不存在 /
     *         409 状态不是待处理 / 503 索引队列已满
     */
    void submit(Long docId);
}
