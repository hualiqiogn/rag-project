package com.qidianit.rag.ingest.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识库成员实体（对应表 kb_member）
 *
 * <p>知识库与用户的授权关系，一行 = 某人对某个库拥有某种角色。
 * {@code memberName} 是冗余列：ingest 连的是 PG 库，查不到 auth 库的
 * sys_user，授权时由前端从用户列表接口把昵称一起带过来存下，
 * 成员列表页就不用跨服务查用户名了。
 *
 * @author 戴着假发的程序员
 */
@Data
public class KbMember {

    /** 主键 */
    private Long id;

    /** 知识库主键，逻辑关联 kb_knowledge.id */
    private Long kbId;

    /** 成员用户主键，逻辑关联 auth 库 sys_user.id */
    private Long userId;

    /** 成员昵称（冗余，授权时从前端带入，避免跨服务查用户名） */
    private String memberName;

    /** 角色：owner / editor / viewer，见 KbMemberRoleEnum */
    private String memberRole;

    /** 授权操作人 */
    private Long createBy;

    /** 授权时间 */
    private LocalDateTime createTime;
}
