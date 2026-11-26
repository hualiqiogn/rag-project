package com.qidianit.rag.auth.controller;

import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.auth.annotation.OperLog;
import com.qidianit.rag.auth.enums.OperTypeEnum;
import com.qidianit.rag.auth.dto.NoticeRequest;
import com.qidianit.rag.auth.service.NoticeService;
import com.qidianit.rag.auth.vo.NoticeVO;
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
 * 公告接口
 *
 * <p>后台管理七件套 + 一个前台读接口：
 * <ul>
 *   <li>{@code GET    /auth/notices}            分页（按状态/类型筛选）；</li>
 *   <li>{@code GET    /auth/notices/{id}}       详情（编辑回显、前台看全文）；</li>
 *   <li>{@code POST   /auth/notices}            新增（一律存为草稿）；</li>
 *   <li>{@code PUT    /auth/notices/{id}}       修改内容（不碰发布状态）；</li>
 *   <li>{@code PUT    /auth/notices/{id}/status}发布 / 下线；</li>
 *   <li>{@code DELETE /auth/notices/{id}}       删除；</li>
 *   <li>{@code GET    /auth/notices/published}  前台可见公告（AI 助手页顶部横幅）。</li>
 * </ul>
 *
 * <p>注意发布是 {@code PUT .../status} 而不是把 publishStatus 塞进编辑请求体：
 * 状态流转是独立业务动作，混进内容编辑就等于允许"改标题顺手发布"。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/auth/notices")
public class NoticeController {

    private final NoticeService noticeService;

    public NoticeController(NoticeService noticeService) {
        this.noticeService = noticeService;
    }

    @GetMapping
    public R<PageResult<NoticeVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                        @RequestParam(defaultValue = "10") long pageSize,
                                        @RequestParam(required = false) String keyword,
                                        @RequestParam(required = false) Integer publishStatus,
                                        @RequestParam(required = false) Integer noticeType) {
        return R.ok(noticeService.pageNotices(pageNum, pageSize, keyword, publishStatus, noticeType));
    }

    /**
     * 前台可见公告
     *
     * <p>放在 {@code /{id}} 之前只是可读性考虑，Spring 本身会优先匹配字面量路径，
     * 不会把 "published" 当成 ID 去转 Long。但下一个人读代码时未必知道这点，
     * 顺序写对能少一次无谓的排查。
     *
     * <p>虽然路径在 /auth 下，但它<b>不需要登录</b>：前台未登录用户也该看到系统公告。
     * 网关对这个 URL 放行即可，不需要在 Controller 里再判断身份。
     */
    @GetMapping("/published")
    public R<List<NoticeVO>> published(@RequestParam(defaultValue = "5") int limit) {
        return R.ok(noticeService.listPublished(limit));
    }

    @GetMapping("/{id}")
    public R<NoticeVO> detail(@PathVariable Long id) {
        return R.ok(noticeService.detail(id));
    }

    @OperLog(value = "新增公告", businessType = OperTypeEnum.INSERT)
@PostMapping
    public R<NoticeVO> create(@RequestBody @Valid NoticeRequest req,
                              @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return R.ok(noticeService.create(req, requireLogin(userId)));
    }

    @OperLog(value = "修改公告", businessType = OperTypeEnum.UPDATE)
@PutMapping("/{id}")
    public R<NoticeVO> update(@PathVariable Long id,
                              @RequestBody @Valid NoticeRequest req,
                              @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return R.ok(noticeService.update(id, req, requireLogin(userId)));
    }

    /**
     * 发布 / 下线
     *
     * @param value 1 发布，2 下线（用小写下划线参数名会和库字段混淆，这里用 value）
     */
    @OperLog(value = "发布/下线公告", businessType = OperTypeEnum.UPDATE)
@PutMapping("/{id}/status")
    public R<NoticeVO> changeStatus(@PathVariable Long id,
                                    @RequestParam Integer value,
                                    @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return R.ok(noticeService.changePublishStatus(id, value, requireLogin(userId)));
    }

    @DeleteMapping("/{id}")
@OperLog(value = "删除公告", businessType = OperTypeEnum.DELETE)
    public R<Void> delete(@PathVariable Long id) {
        noticeService.delete(id);
        return R.ok();
    }

    private Long requireLogin(Long userId) {
        if (userId == null) {
            throw new BizException(401, "未登录或令牌缺失");
        }
        return userId;
    }
}
