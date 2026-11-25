package com.qidianit.rag.ingest.service.impl;

import com.qidianit.rag.ingest.mapper.KbKnowledgeMapper;
import com.qidianit.rag.ingest.service.KbQueryService;
import com.qidianit.rag.ingest.vo.KbOptionVO;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 知识库下拉
 *
 * @author 戴着假发的程序员
 */
@Service
public class KbQueryServiceImpl implements KbQueryService {

    private final KbKnowledgeMapper kbMapper;

    public KbQueryServiceImpl(KbKnowledgeMapper kbMapper) {
        this.kbMapper = kbMapper;
    }

    @Override
    public List<KbOptionVO> options() {
        return kbMapper.selectOptions();
    }
}
