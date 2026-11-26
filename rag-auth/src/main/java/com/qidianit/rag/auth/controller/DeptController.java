package com.qidianit.rag.auth.controller;

import com.qidianit.rag.auth.annotation.OperLog;
import com.qidianit.rag.auth.dto.DeptRequest;
import com.qidianit.rag.auth.enums.OperTypeEnum;
import com.qidianit.rag.auth.service.DeptService;
import com.qidianit.rag.auth.vo.DeptNodeVO;
import com.qidianit.rag.auth.vo.DeptVO;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.common.result.R;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 部门接口：树查询 + 增删改
 *
 * <p>单独一个 Controller 而不是塞进 UserController：
 * 部门是独立的领域对象，混在一起会让 UserController 变成杂物间。
 *
 * <p>两个 GET 各司其职：{@code GET /auth/depts} 给用户管理弹窗下拉（只启用），
 * {@code GET /auth/depts/tree} 给部门管理页（含停用）——同一份数据两个视图，
 * 合并成一个接口只会让调用方自己做过滤。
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

    /**
     * 部门树（管理页用，含停用部门）
     *
     * @return 树形结构
     */
    @GetMapping("/tree")
    public R<List<DeptNodeVO>> tree() {
        return R.ok(deptService.tree());
    }

    /**
     * 新增部门
     *
     * @param req        部门信息
     * @param operatorId 操作人（网关透传）
     * @return 新部门 ID
     */
    @PostMapping
    @OperLog(value = "新增部门", businessType = OperTypeEnum.INSERT)
    public R<Long> create(@RequestBody @Valid DeptRequest req,
                          @RequestHeader(value = "X-User-Id", required = false) Long operatorId) {
        return R.ok(deptService.create(req, requireOperator(operatorId)));
    }

    /**
     * 修改部门（含移动）
     *
     * @param id         部门 ID
     * @param req        部门信息
     * @param operatorId 操作人（网关透传）
     * @return 空
     */
    @PutMapping("/{id}")
    @OperLog(value = "修改部门", businessType = OperTypeEnum.UPDATE)
    public R<Void> update(@PathVariable Long id, @RequestBody @Valid DeptRequest req,
                          @RequestHeader(value = "X-User-Id", required = false) Long operatorId) {
        deptService.update(id, req, requireOperator(operatorId));
        return R.ok();
    }

    /**
     * 删除部门
     *
     * @param id         部门 ID
     * @param operatorId 操作人（网关透传）
     * @return 空
     */
    @DeleteMapping("/{id}")
    @OperLog(value = "删除部门", businessType = OperTypeEnum.DELETE)
    public R<Void> remove(@PathVariable Long id,
                          @RequestHeader(value = "X-User-Id", required = false) Long operatorId) {
        deptService.remove(id, requireOperator(operatorId));
        return R.ok();
    }

    /**
     * 操作人兜底校验：绕过网关直连时给一个明确的 401，而不是 NPE
     *
     * @param operatorId 透传的用户 ID
     * @return 校验后的 ID
     */
    private Long requireOperator(Long operatorId) {
        if (operatorId == null) {
            throw new BizException(401, "未登录或登录已过期");
        }
        return operatorId;
    }
}
