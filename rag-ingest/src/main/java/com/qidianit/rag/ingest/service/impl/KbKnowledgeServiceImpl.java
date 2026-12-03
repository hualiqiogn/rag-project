package com.qidianit.rag.ingest.service.impl;

import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.ingest.dto.KbKnowledgeRequest;
import com.qidianit.rag.ingest.entity.KbKnowledge;
import com.qidianit.rag.ingest.interceptor.UserContext;
import com.qidianit.rag.ingest.mapper.KbKnowledgeMapper;
import com.qidianit.rag.ingest.service.KbKnowledgeService;
import com.qidianit.rag.ingest.service.KbMemberService;
import com.qidianit.rag.ingest.vo.KbKnowledgeVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 知识库管理实现
 *
 * <p>校验顺序是刻意的：先做与库相关的判重（编码、存在性），再做纯字段的业务规则
 * （分块重叠）。这样用户拿到的是"编码已存在"而不是"分块参数不对"——
 * 后者改完再提交，又会撞上前者，等于让用户白跑一趟。
 *
 * <p>关于并发：编码唯一性靠"先查再插"存在理论上的竞态（两个请求同时查到 0 条），
 * 但真正的兜底是表上的 {@code uk_kb_code} 唯一约束——数据库是最后一道防线，
 * 应用层的判重只是为了给出人话提示。所以没有加分布式锁，也不需要。
 *
 * @author 戴着假发的程序员
 */
@Service
public class KbKnowledgeServiceImpl implements KbKnowledgeService {

    private static final Logger log = LoggerFactory.getLogger(KbKnowledgeServiceImpl.class);

    /** 表定义的默认向量模型：新增时没指定就用它 */
    private static final String DEFAULT_EMBEDDING_MODEL = "text-embedding-v4";

    /** 表定义的默认维度：必须与模型匹配，不能随意改 */
    private static final int DEFAULT_DIMENSION = 1024;

    /** 单页上限：与 MyBatis-Plus 分页插件配的 maxLimit 保持一致 */
    private static final long MAX_PAGE_SIZE = 200;

    /** 状态白名单：0正常 1停用 */
    private static final int STATUS_ENABLED = 0;
    private static final int STATUS_DISABLED = 1;

    private final KbKnowledgeMapper kbMapper;
    private final KbMemberService kbMemberService;

    public KbKnowledgeServiceImpl(KbKnowledgeMapper kbMapper, KbMemberService kbMemberService) {
        this.kbMapper = kbMapper;
        this.kbMemberService = kbMemberService;
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    @Override
    public PageResult<KbKnowledgeVO> page(long pageNum, long pageSize, String keyword, Integer status) {
        long num = Math.max(pageNum, 1);
        long size = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);

        // 状态当筛选条件用，非法值直接拒：否则前端传个 5 会安静地返回空列表，
        // 看起来像"没有数据"，实际是参数错了
        if (status != null && status != STATUS_ENABLED && status != STATUS_DISABLED) {
            throw new BizException(400, "状态只能是 0（正常）或 1（停用）");
        }

        String kw = StringUtils.hasText(keyword) ? keyword.trim() : null;
        long total = kbMapper.selectPageCount(kw, status);
        if (total == 0) {
            return PageResult.empty(num, size);
        }
        List<KbKnowledgeVO> rows = kbMapper.selectPage(kw, status, (num - 1) * size, size);
        return new PageResult<>(num, size, total, rows);
    }

    // ------------------------------------------------------------------
    // 写入
    // ------------------------------------------------------------------

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long create(KbKnowledgeRequest req) {
        Long operatorId = currentUserId();

        String kbCode = req.getKbCode().trim();
        // 编码重复：表上还有唯一约束兜底，这里只是把异常翻译成人话
        if (kbMapper.countByCode(kbCode, null) > 0) {
            throw new BizException(409, "知识库编码已存在");
        }
        checkChunkRule(req.getChunkSize(), req.getChunkOverlap());

        KbKnowledge kb = new KbKnowledge();
        kb.setKbName(req.getKbName().trim());
        kb.setKbCode(kbCode);
        kb.setDescription(blankToNull(req.getDescription()));
        kb.setEmbeddingModel(StringUtils.hasText(req.getEmbeddingModel())
                ? req.getEmbeddingModel().trim() : DEFAULT_EMBEDDING_MODEL);
        kb.setDimension(req.getDimension() == null ? DEFAULT_DIMENSION : req.getDimension());
        kb.setChunkSize(req.getChunkSize());
        kb.setChunkOverlap(req.getChunkOverlap());
        kb.setStatus(req.getStatus() == null ? STATUS_ENABLED : req.getStatus());
        // owner_id 先跟创建人一致：以后做多租户时它才是真正的归属字段
        kb.setOwnerId(operatorId);
        kb.setCreateBy(operatorId);

        kbMapper.insertKb(kb);
        // 创建者自动成为 owner：与建库同事务，库建成了但授权没写入等于库无主
        kbMemberService.initOwner(kb.getId(), operatorId, UserContext.getUsername());
        log.info("新增知识库 id={} code={} operator={}", kb.getId(), kbCode, operatorId);
        return kb.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(Long id, KbKnowledgeRequest req) {
        Long operatorId = currentUserId();
        KbKnowledgeVO exist = requireKb(id);
        // 编辑收口为"创建者或管理员"：成员授权模型下，可编辑不等于可改库本身
        kbMemberService.requireManager(id);

        // 编码是给外部调用的标识，改掉会让检索接口/MCP 工具全部失效。
        // 前端已经把输入框锁了，这里再拦一道——接口是可以被直接调的。
        if (!exist.getKbCode().equals(req.getKbCode().trim())) {
            throw new BizException(400, "知识库编码创建后不可修改，如需更换请新建知识库");
        }
        checkChunkRule(req.getChunkSize(), req.getChunkOverlap());

        // status 为空时沿用原值：前端某个版本漏传该字段，不该把库悄悄改成"正常"
        if (req.getStatus() == null) {
            req.setStatus(exist.getStatus());
        } else if (req.getStatus() != STATUS_ENABLED && req.getStatus() != STATUS_DISABLED) {
            throw new BizException(400, "状态只能是 0（正常）或 1（停用）");
        }
        req.setKbName(req.getKbName().trim());
        req.setDescription(blankToNull(req.getDescription()));

        int affected = kbMapper.updateKb(id, req, operatorId);
        if (affected == 0) {
            // 查到了但没更新成功，说明期间被别的请求删掉了
            throw new BizException(404, "知识库不存在或已被删除");
        }
        log.info("编辑知识库 id={} operator={}", id, operatorId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void remove(Long id) {
        Long operatorId = currentUserId();
        KbKnowledgeVO exist = requireKb(id);
        // 删除收口为"创建者或管理员"：同编辑
        kbMemberService.requireManager(id);

        // 上游先删会让库里的文档变成孤儿：列表页显示"所属知识库未知"，
        // 检索也没法按库过滤。所以有文档就拒绝，让用户先处理文档。
        long docCount = kbMapper.countDocByKbId(id);
        if (docCount > 0) {
            throw new BizException(409,
                    "该知识库下还有 " + docCount + " 篇未删除文档，请先删除文档后再删除知识库");
        }

        kbMapper.logicDelete(id, operatorId);
        // 成员关系随库清理：物理删，授权记录跟着库走，不留孤儿行
        kbMemberService.removeByKbId(id);
        log.info("删除知识库 id={} code={} operator={}", id, exist.getKbCode(), operatorId);
    }

    // ------------------------------------------------------------------
    // 私有校验
    // ------------------------------------------------------------------

    /**
     * 取当前登录用户
     *
     * <p>身份来自网关验签后写入的 X-User-Id（见 UserContextInterceptor）。
     * 直连 8084 绕过网关时这个头不存在，写操作必须在这里停住——
     * 没有操作人的审计记录等于没有审计。
     *
     * @return 当前用户主键
     */
    private Long currentUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录或令牌缺失");
        }
        return userId;
    }

    /**
     * 按主键取知识库，不存在就抛 404
     *
     * @param id 知识库主键
     * @return 未删除的知识库
     */
    private KbKnowledgeVO requireKb(Long id) {
        KbKnowledgeVO vo = kbMapper.selectVoById(id);
        if (vo == null) {
            throw new BizException(404, "知识库不存在或已被删除");
        }
        return vo;
    }

    /**
     * 分块参数的业务规则：重叠不能超过分块大小的一半
     *
     * <p>重叠过大时每一块都有一半以上和邻居重复，检索会返回一堆近似重复的片段，
     * 白白吃掉上下文窗口；等于分块大小时更是退化成"每次只前进 0 个字符"。
     * 字段级注解表达不了两个字段之间的关系，所以放在这里。
     *
     * @param chunkSize    分块大小
     * @param chunkOverlap 分块重叠
     */
    private void checkChunkRule(Integer chunkSize, Integer chunkOverlap) {
        if (chunkSize == null || chunkOverlap == null) {
            throw new BizException(400, "分块大小与分块重叠不能为空");
        }
        if (chunkOverlap > chunkSize / 2) {
            throw new BizException(400,
                    "分块重叠不能超过分块大小的一半（当前分块大小 " + chunkSize
                            + "，重叠最多 " + (chunkSize / 2) + "）");
        }
    }

    /** 空字符串统一存 null：数据库里同时存在 '' 和 NULL 两种"空"，查询和统计都会踩坑 */
    private static String blankToNull(String s) {
        return StringUtils.hasText(s) ? s.trim() : null;
    }
}
