package com.qidianit.rag.ingest.service.impl;

import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.ingest.dto.KbMemberRequest;
import com.qidianit.rag.ingest.entity.KbMember;
import com.qidianit.rag.ingest.enums.KbMemberRoleEnum;
import com.qidianit.rag.ingest.interceptor.UserContext;
import com.qidianit.rag.ingest.mapper.KbKnowledgeMapper;
import com.qidianit.rag.ingest.mapper.KbMemberMapper;
import com.qidianit.rag.ingest.service.KbMemberService;
import com.qidianit.rag.ingest.vo.KbKnowledgeVO;
import com.qidianit.rag.ingest.vo.KbMemberVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 知识库成员授权实现
 *
 * <p><b>权限收口的边界是刻意的</b>：查看（成员列表）任何登录用户都可以；
 * 写操作（加/移成员，以及知识库的编辑/删除）要求"创建者或管理员"。
 * 读开放、写收口，是因为成员列表本身不是敏感数据，而写错人的代价高。
 *
 * @author 戴着假发的程序员
 */
@Service
public class KbMemberServiceImpl implements KbMemberService {

    private static final Logger log = LoggerFactory.getLogger(KbMemberServiceImpl.class);

    private final KbKnowledgeMapper kbMapper;
    private final KbMemberMapper memberMapper;

    public KbMemberServiceImpl(KbKnowledgeMapper kbMapper, KbMemberMapper memberMapper) {
        this.kbMapper = kbMapper;
        this.memberMapper = memberMapper;
    }

    @Override
    public List<KbMemberVO> list(Long kbId) {
        requireKb(kbId);
        List<KbMember> members = memberMapper.listByKbId(kbId);
        List<KbMemberVO> result = new ArrayList<>(members.size());
        for (KbMember member : members) {
            result.add(toVO(member));
        }
        return result;
    }

    @Override
    public Long add(Long kbId, KbMemberRequest req) {
        Long operatorId = currentUserId();
        requireKb(kbId);
        requireManager(kbId);

        // 角色合法性先于重复性：传个非法角色就该 400，而不是等唯一约束炸
        KbMemberRoleEnum role = KbMemberRoleEnum.of(req.getMemberRole());
        if (role == null) {
            throw new BizException(400, "角色只能是 editor 或 viewer");
        }
        if (KbMemberRoleEnum.OWNER == role) {
            // owner 只在创建知识库时自动写入：两个 owner 互相移除是权限模型的死循环
            throw new BizException(400, "创建者角色不可手动授予，如需转移请新建知识库");
        }

        if (memberMapper.getByKbIdAndUserId(kbId, req.getUserId()) != null) {
            throw new BizException(409, "该用户已在成员列表中，如需调整角色请先移除再重新授权");
        }

        KbMember member = new KbMember();
        member.setKbId(kbId);
        member.setUserId(req.getUserId());
        member.setMemberName(StringUtils.hasText(req.getMemberName())
                ? req.getMemberName().trim() : null);
        member.setMemberRole(role.getCode());
        member.setCreateBy(operatorId);
        memberMapper.insertMember(member);
        log.info("知识库授权：kbId={} userId={} role={} operator={}",
                kbId, req.getUserId(), role.getCode(), operatorId);
        return member.getId();
    }

    @Override
    public void remove(Long kbId, Long userId) {
        Long operatorId = currentUserId();
        requireKb(kbId);
        requireManager(kbId);

        KbMember member = memberMapper.getByKbIdAndUserId(kbId, userId);
        if (member == null) {
            throw new BizException(404, "该用户不在成员列表中");
        }
        if (KbMemberRoleEnum.OWNER.getCode().equals(member.getMemberRole())) {
            // 移除创建者等于把库变成无主：先删库再谈，或者永远别删
            throw new BizException(400, "创建者不可移除，删除知识库时成员会随之清理");
        }

        memberMapper.deleteByKbIdAndUserId(kbId, userId);
        log.info("移除知识库成员：kbId={} userId={} operator={}", kbId, userId, operatorId);
    }

    @Override
    public void initOwner(Long kbId, Long ownerId, String ownerName) {
        KbMember member = new KbMember();
        member.setKbId(kbId);
        member.setUserId(ownerId);
        member.setMemberName(StringUtils.hasText(ownerName) ? ownerName.trim() : null);
        member.setMemberRole(KbMemberRoleEnum.OWNER.getCode());
        member.setCreateBy(ownerId);
        memberMapper.insertMember(member);
        log.info("写入知识库创建者授权：kbId={} ownerId={}", kbId, ownerId);
    }

    @Override
    public void removeByKbId(Long kbId) {
        int affected = memberMapper.deleteByKbId(kbId);
        if (affected > 0) {
            log.info("清理知识库成员授权：kbId={} 共 {} 条", kbId, affected);
        }
    }

    // ------------------------------------------------------------------
    // 私有校验
    // ------------------------------------------------------------------

    /**
     * 取当前登录用户
     *
     * @return 当前用户主键
     */
    private Long currentUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录或令牌缺失");
        }
        return userId;
    }

    /**
     * 按主键取知识库，不存在就抛 404
     *
     * @param kbId 知识库主键
     * @return 未删除的知识库
     */
    private KbKnowledgeVO requireKb(Long kbId) {
        KbKnowledgeVO vo = kbMapper.selectVoById(kbId);
        if (vo == null) {
            throw new BizException(404, "知识库不存在或已被删除");
        }
        return vo;
    }

    /**
     * 写操作权限收口：创建者或管理员才放行
     *
     * <p>判定顺序：管理员直接过（兜底救场用）；kb_knowledge.owner_id 与当前用户
     * 一致直接过——这一条同时兼容存量库（建表前创建的库没有 kb_member 记录）；
     * 最后查 kb_member 里的 owner 记录，覆盖"创建者主键被修正过"的场景。
     * 三条都不满足才 403。
     *
     * @param kbId 知识库主键
     */
    @Override
    public void requireManager(Long kbId) {
        if (UserContext.isAdmin()) {
            return;
        }
        Long userId = currentUserId();
        KbKnowledgeVO kb = kbMapper.selectVoById(kbId);
        if (kb != null && userId.equals(kb.getOwnerId())) {
            return;
        }
        KbMember member = memberMapper.getByKbIdAndUserId(kbId, userId);
        if (member != null && KbMemberRoleEnum.OWNER.getCode().equals(member.getMemberRole())) {
            return;
        }
        throw new BizException(403, "仅知识库创建者或管理员可执行该操作");
    }

    /** 实体转 VO，补角色展示名 */
    private KbMemberVO toVO(KbMember member) {
        KbMemberVO vo = new KbMemberVO();
        vo.setId(member.getId());
        vo.setUserId(member.getUserId());
        vo.setMemberName(member.getMemberName());
        vo.setMemberRole(member.getMemberRole());
        KbMemberRoleEnum role = KbMemberRoleEnum.of(member.getMemberRole());
        vo.setMemberRoleDesc(role == null ? member.getMemberRole() : role.getDesc());
        vo.setCreateTime(member.getCreateTime());
        return vo;
    }
}
