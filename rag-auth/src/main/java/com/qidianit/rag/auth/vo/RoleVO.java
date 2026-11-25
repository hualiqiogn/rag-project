package com.qidianit.rag.auth.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 角色列表行（后台角色管理页）
 *
 * <p>{@code userCount} 是"挂在这个角色下的用户数"，由 Mapper 的子查询带出来——
 * 前端一眼能看到"这个角色还有没有人用"，删除按钮也靠它做第一道提示。
 *
 * @author 戴着假发的程序员
 */
@Data
public class RoleVO {

    private Long id;

    private String roleName;

    private String roleKey;

    /** 数据范围：1全部 2本部门 3仅本人 */
    private Integer dataScope;

    private Integer sort;

    /** 0正常 1停用 */
    private Integer status;

    private String remark;

    /** 挂在该角色下的用户数 */
    private Long userCount;

    private LocalDateTime createTime;
}
