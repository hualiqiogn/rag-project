package com.qidianit.rag.auth.service;

import com.qidianit.rag.auth.vo.DeptVO;

import java.util.List;

/**
 * 部门服务契约
 *
 * <p>本阶段只提供"启用中的部门列表"，给用户管理的新增/编辑弹窗选部门用。
 * 部门自身的增删改（含 ancestors 维护）放到 Day 6 的 CRUD 收尾，
 * 现在提前把接口留好，将来加方法不用动调用方。
 *
 * @author 戴着假发的程序员
 */
public interface DeptService {

    /**
     * 启用中的部门列表（按 sort、id 升序）
     */
    List<DeptVO> listEnabled();
}
