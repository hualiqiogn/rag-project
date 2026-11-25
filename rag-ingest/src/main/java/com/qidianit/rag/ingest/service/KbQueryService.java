package com.qidianit.rag.ingest.service;

import com.qidianit.rag.ingest.vo.KbOptionVO;

import java.util.List;

/**
 * 知识库只读查询
 *
 * @author 戴着假发的程序员
 */
public interface KbQueryService {

    List<KbOptionVO> options();
}
