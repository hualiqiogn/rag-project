package com.qidianit.rag.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 部门实体（对应 rag_auth.sys_dept）
 *
 * <p>目前只用到"给用户选部门"这一个场景，所以本阶段只做只读查询，
 * 部门管理的增删改放到 Day 6 的 CRUD 收尾。
 *
 * <p>{@code ancestors} 是本表最有意思的字段：它把整条父链存成一个字符串
 * （如 {@code 0,100,101}），查某部门下的所有子孙只要
 * {@code ancestors like '0,100,101,%'} 一条 like，不用递归查询。
 * 代价是移动部门时要批量更新子孙的 ancestors——典型的"读多写少"取舍。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("sys_dept")
public class SysDept {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 父部门 ID，0 = 根部门 */
    private Long parentId;

    /** 祖级路径，如 0,100,101 */
    private String ancestors;

    private String deptName;

    private Integer sort;

    private String leader;

    private String phone;

    private String email;

    /** 0正常 1停用 */
    private Integer status;

    /** 0未删 1已删（全局逻辑删除字段） */
    private Integer deleted;

    private Long createBy;

    private LocalDateTime createTime;

    private Long updateBy;

    private LocalDateTime updateTime;
}
