package com.qidianit.rag.ingest.service;

import com.qidianit.rag.ingest.dto.KbMemberRequest;
import com.qidianit.rag.ingest.vo.KbMemberVO;

import java.util.List;

/**
 * 知识库成员授权服务
 *
 * <p>权限模型：owner（创建者，自动写入）&gt; editor（可写）&gt; viewer（只读）。
 * 管理成员与知识库写操作（编辑/删除）要求"创建者或管理员"，
 * 校验集中在 {@link KbMemberServiceImpl#requireManager(Long)}。
 *
 * @author 戴着假发的程序员
 */
public interface KbMemberService {

    /**
     * 查某知识库的成员列表
     *
     * @param kbId 知识库主键
     * @return 成员列表，创建者排最前
     */
    List<KbMemberVO> list(Long kbId);

    /**
     * 给知识库添加成员
     *
     * @param kbId 知识库主键
     * @param req  授权请求（userId + memberName 快照 + 角色）
     * @return 新授权记录主键
     */
    Long add(Long kbId, KbMemberRequest req);

    /**
     * 移除知识库成员
     *
     * @param kbId   知识库主键
     * @param userId 被移除的用户主键
     */
    void remove(Long kbId, Long userId);

    /**
     * 写操作权限收口：创建者或管理员才放行
     *
     * <p>知识库的编辑 / 删除也走这条校验，判定口径只有一份。
     * 不满足时抛 403。
     *
     * @param kbId 知识库主键
     */
    void requireManager(Long kbId);

    /**
     * 创建知识库时写入创建者的 owner 授权
     *
     * <p>与建库同一个事务：库建成了但 owner 没写入等于库无主，
     * 必须一起成功一起失败。
     *
     * @param kbId     知识库主键
     * @param ownerId  创建者用户主键
     * @param ownerName 创建者昵称，可空
     */
    void initOwner(Long kbId, Long ownerId, String ownerName);

    /**
     * 删除知识库时清理全部成员授权
     *
     * <p>与删库同一个事务：库没了授权记录还在就是孤儿数据。
     *
     * @param kbId 知识库主键
     */
    void removeByKbId(Long kbId);
}
