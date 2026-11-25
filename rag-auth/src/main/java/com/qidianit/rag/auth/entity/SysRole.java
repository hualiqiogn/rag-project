package com.qidianit.rag.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 角色实体（对应 rag_auth.sys_role）
 *
 * <p>代码里判断权限只用 {@code roleKey}（ADMIN / USER），
 * 不用 {@code roleName}——中文名随时能被运营改掉。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("sys_role")
public class SysRole {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String roleName;

    /** 稳定标识：ADMIN / USER */
    private String roleKey;

    /** 数据范围：1全部 2本部门 3仅本人 */
    private Integer dataScope;

    private Integer sort;

    /** 0正常 1停用 */
    private Integer status;

    private String remark;

    private Integer deleted;

    private Long createBy;

    private LocalDateTime createTime;

    private Long updateBy;

    private LocalDateTime updateTime;
}
