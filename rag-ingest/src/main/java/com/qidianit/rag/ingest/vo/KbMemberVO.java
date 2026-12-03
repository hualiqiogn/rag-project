package com.qidianit.rag.ingest.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识库成员展示对象
 *
 * <p>比实体少 kb_id / create_by 两个内部字段：列表页已经知道是哪个库，
 * 谁授权的也不需要给前端看——VO 只暴露界面真正要用的列。
 *
 * @author 戴着假发的程序员
 */
@Data
public class KbMemberVO {

    /** 授权记录主键 */
    private Long id;

    /** 成员用户主键 */
    private Long userId;

    /** 成员昵称（授权时的快照） */
    private String memberName;

    /** 角色码值：owner / editor / viewer */
    private String memberRole;

    /** 角色展示名：创建者 / 可编辑 / 只读 */
    private String memberRoleDesc;

    /** 授权时间 */
    private LocalDateTime createTime;
}
