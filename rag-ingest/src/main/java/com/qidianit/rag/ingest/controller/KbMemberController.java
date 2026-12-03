package com.qidianit.rag.ingest.controller;

import com.qidianit.rag.common.result.R;
import com.qidianit.rag.ingest.dto.KbMemberRequest;
import com.qidianit.rag.ingest.service.KbMemberService;
import com.qidianit.rag.ingest.vo.KbMemberVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 知识库成员授权接口
 *
 * <p>路径挂在知识库下：{@code /ingest/kb/{kbId}/members}，资源归属一目了然。
 * 读取（GET）任何登录用户可调；写入（POST/DELETE）由 Service 层收口为
 * "创建者或管理员"，后端守卫才是真正的防线。
 *
 * <p>授权入口在知识库管理页的"成员"按钮（弹窗），不设独立菜单——
 * 成员是库的附属资源，单独一个页面反而把入口打散了。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/ingest/kb/{kbId}/members")
public class KbMemberController {

    private final KbMemberService kbMemberService;

    public KbMemberController(KbMemberService kbMemberService) {
        this.kbMemberService = kbMemberService;
    }

    /**
     * 成员列表
     *
     * @param kbId 知识库主键
     * @return 成员列表，创建者排最前
     */
    @GetMapping
    public R<List<KbMemberVO>> list(@PathVariable Long kbId) {
        return R.ok(kbMemberService.list(kbId));
    }

    /**
     * 添加成员
     *
     * @param kbId 知识库主键
     * @param req  授权请求（userId + 昵称快照 + 角色 editor/viewer）
     * @return 新授权记录主键
     */
    @PostMapping
    public R<Long> add(@PathVariable Long kbId, @RequestBody @Valid KbMemberRequest req) {
        return R.ok(kbMemberService.add(kbId, req));
    }

    /**
     * 移除成员
     *
     * <p>创建者不可移除（400）；移除不存在的授权返回 404。
     *
     * @param kbId   知识库主键
     * @param userId 被移除的用户主键
     * @return 空返回体
     */
    @DeleteMapping("/{userId}")
    public R<Void> remove(@PathVariable Long kbId, @PathVariable Long userId) {
        kbMemberService.remove(kbId, userId);
        return R.ok();
    }
}
