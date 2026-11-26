package com.qidianit.rag.auth.service;

import com.qidianit.rag.auth.dto.DeptRequest;
import com.qidianit.rag.auth.vo.DeptNodeVO;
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

    /**
     * 部门树（管理页用，含停用部门，按 sort 升序）
     *
     * @return 树形结构，根的 parentId = 0
     */
    List<DeptNodeVO> tree();

    /**
     * 新增部门
     *
     * @param req        部门信息
     * @param operatorId 操作人
     * @return 新部门 ID
     */
    Long create(DeptRequest req, Long operatorId);

    /**
     * 修改部门（含移动：服务端重算自身与子孙的 ancestors）
     *
     * @param id         部门 ID
     * @param req        部门信息
     * @param operatorId 操作人
     */
    void update(Long id, DeptRequest req, Long operatorId);

    /**
     * 删除部门（逻辑删除）
     *
     * @param id         部门 ID
     * @param operatorId 操作人
     */
    void remove(Long id, Long operatorId);
}
