package com.qidianit.rag.auth.controller;

import com.qidianit.rag.auth.service.DeptService;
import com.qidianit.rag.auth.vo.DeptVO;
import com.qidianit.rag.common.result.R;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 部门接口（本阶段只读）
 *
 * <p>单独一个 Controller 而不是塞进 UserController：
 * 部门是独立的领域对象，将来部门管理页要加增删改，
 * 两者混在一起会让 UserController 变成杂物间。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/auth/depts")
public class DeptController {

    private final DeptService deptService;

    public DeptController(DeptService deptService) {
        this.deptService = deptService;
    }

    /** 启用中的部门列表（新增/编辑用户弹窗的下拉数据源） */
    @GetMapping
    public R<List<DeptVO>> list() {
        return R.ok(deptService.listEnabled());
    }
}
