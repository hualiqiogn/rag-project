package com.qidianit.rag.auth.controller;

import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.auth.annotation.OperLog;
import com.qidianit.rag.auth.enums.OperTypeEnum;
import com.qidianit.rag.auth.dto.DictItemRequest;
import com.qidianit.rag.auth.dto.DictTypeRequest;
import com.qidianit.rag.auth.service.DictService;
import com.qidianit.rag.auth.vo.DictItemVO;
import com.qidianit.rag.auth.vo.DictTypeVO;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 数据字典接口
 *
 * <p>接口分两组，和两张表一一对应：
 * <ul>
 *   <li>{@code /auth/dicts/types}：字典类型（左侧列表 + 增删改）；</li>
 *   <li>{@code /auth/dicts/items}：字典项（右侧表格 + 增删改）。</li>
 * </ul>
 *
 * <p>最后那个 {@code GET /auth/dicts/items/{dictType}} 是给<b>所有业务页面</b>用的下拉数据源，
 * 和分页查询 {@code GET /auth/dicts/items?dictType=xxx} 长得像但用途完全不同：
 * 前者只返回启用项、不分页、按 sort 排好；后者是后台维护用的全量分页。
 * <b>一个给页面用，一个给管理用，别混着用</b>——混用的结果是后台停用的选项
 * 仍然出现在业务下拉里。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/auth/dicts")
public class DictController {

    private final DictService dictService;

    public DictController(DictService dictService) {
        this.dictService = dictService;
    }

    // ================================================================ 类型

    @GetMapping("/types")
    public R<PageResult<DictTypeVO>> pageTypes(@RequestParam(defaultValue = "1") long pageNum,
                                               @RequestParam(defaultValue = "10") long pageSize,
                                               @RequestParam(required = false) String keyword) {
        return R.ok(dictService.pageTypes(pageNum, pageSize, keyword));
    }

    @OperLog(value = "新增字典类型", businessType = OperTypeEnum.INSERT)
    @PostMapping("/types")
    public R<DictTypeVO> createType(@RequestBody @Valid DictTypeRequest req,
                                    @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return R.ok(dictService.createType(req, requireLogin(userId)));
    }

    @OperLog(value = "修改字典类型", businessType = OperTypeEnum.UPDATE)
    @PutMapping("/types/{id}")
    public R<DictTypeVO> updateType(@PathVariable Long id,
                                    @RequestBody @Valid DictTypeRequest req,
                                    @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return R.ok(dictService.updateType(id, req, requireLogin(userId)));
    }

    @OperLog(value = "删除字典类型", businessType = OperTypeEnum.DELETE)
    @DeleteMapping("/types/{id}")
    public R<Void> deleteType(@PathVariable Long id) {
        dictService.deleteType(id);
        return R.ok();
    }

    // ============================================================== 字典项

    @GetMapping("/items")
    public R<PageResult<DictItemVO>> pageItems(@RequestParam(defaultValue = "1") long pageNum,
                                               @RequestParam(defaultValue = "10") long pageSize,
                                               @RequestParam String dictType,
                                               @RequestParam(required = false) String keyword) {
        return R.ok(dictService.pageItems(pageNum, pageSize, dictType, keyword));
    }

    @OperLog(value = "新增字典项", businessType = OperTypeEnum.INSERT)
    @PostMapping("/items")
    public R<DictItemVO> createItem(@RequestBody @Valid DictItemRequest req,
                                    @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return R.ok(dictService.createItem(req, requireLogin(userId)));
    }

    @OperLog(value = "修改字典项", businessType = OperTypeEnum.UPDATE)
    @PutMapping("/items/{id}")
    public R<DictItemVO> updateItem(@PathVariable Long id,
                                    @RequestBody @Valid DictItemRequest req,
                                    @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return R.ok(dictService.updateItem(id, req, requireLogin(userId)));
    }

    @OperLog(value = "删除字典项", businessType = OperTypeEnum.DELETE)
    @DeleteMapping("/items/{id}")
    public R<Void> deleteItem(@PathVariable Long id) {
        dictService.deleteItem(id);
        return R.ok();
    }

    /**
     * 业务页面的下拉数据源（如公告类型下拉）
     *
     * <p>这个接口<b>不需要 X-User-Id</b>：它只读、只返回启用项，
     * 属于"配置字典"，不涉及任何用户数据。真要收紧，也应该在网关按 URL 做限流，
     * 而不是给每个读接口都塞一套鉴权。
     */
    @GetMapping("/items/{dictType}")
    public R<List<DictItemVO>> enabledItems(@PathVariable String dictType) {
        return R.ok(dictService.listEnabledItems(dictType));
    }

    /**
     * 写操作必须带操作人
     *
     * <p>{@code X-User-Id} 由网关验签后写入。直接访问 8081 绕过网关时拿不到该头，
     * 操作会被拒绝——这也是"业务服务只信网关注入的头"的基本前提。
     */
    private Long requireLogin(Long userId) {
        if (userId == null) {
            throw new BizException(401, "未登录或令牌缺失");
        }
        return userId;
    }
}
