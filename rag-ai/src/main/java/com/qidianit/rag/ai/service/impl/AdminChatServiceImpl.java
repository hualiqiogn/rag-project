package com.qidianit.rag.ai.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.ai.mapper.ChatMessageMapper;
import com.qidianit.rag.ai.mapper.ChatSessionMapper;
import com.qidianit.rag.ai.service.AdminChatService;
import com.qidianit.rag.ai.vo.AdminMessageVO;
import com.qidianit.rag.ai.vo.AdminSessionVO;
import org.springframework.stereotype.Service;

/**
 * 会话/消息管理端查询服务实现
 *
 * <p>分页交给 MyBatis-Plus 插件：Mapper 方法第一个参数传 {@link Page}，
 * 插件自动改写 SQL 加 limit 并补 count 查询，XML 里只写业务条件。
 * 条件为空时透传 null 而不是空串，XML 的 if 判断按 null 跳过。
 *
 * @author 戴着假发的程序员
 */
@Service
public class AdminChatServiceImpl implements AdminChatService {

    private final ChatSessionMapper chatSessionMapper;
    private final ChatMessageMapper chatMessageMapper;

    public AdminChatServiceImpl(ChatSessionMapper chatSessionMapper,
                                ChatMessageMapper chatMessageMapper) {
        this.chatSessionMapper = chatSessionMapper;
        this.chatMessageMapper = chatMessageMapper;
    }

    @Override
    public IPage<AdminSessionVO> pageSession(long pageNum, long pageSize,
                                             String keyword, Long userId, Integer deleted) {
        Page<AdminSessionVO> page = new Page<>(pageNum, pageSize);
        return chatSessionMapper.listAdmin(page,
                blankToNull(keyword), userId, deleted);
    }

    @Override
    public IPage<AdminMessageVO> pageMessage(long pageNum, long pageSize,
                                             String sessionId, Long userId,
                                             String msgRole, String intent) {
        Page<AdminMessageVO> page = new Page<>(pageNum, pageSize);
        return chatMessageMapper.listAdmin(page,
                blankToNull(sessionId), userId, blankToNull(msgRole), blankToNull(intent));
    }

    /**
     * 空串转 null
     *
     * <p>前端清空输入框后常传空串，而 XML 里的动态条件同时判了 null 与空串；
     * 统一在入口收口成 null，SQL 层只留一个判断，少一处分叉。
     *
     * @param text 原始文本
     * @return 非空白文本；null 或空白返回 null
     */
    private String blankToNull(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        return text.trim();
    }
}
