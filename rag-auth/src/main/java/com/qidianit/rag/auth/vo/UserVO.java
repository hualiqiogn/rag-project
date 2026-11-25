package com.qidianit.rag.auth.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 用户列表项（后台用户管理页用）
 *
 * <p>和 {@code SysUser} 的差别：没有 password（哪怕加了 @JsonIgnore 也不该把
 * 密文字段带进 VO）、没有 deleted 之类的内部字段。
 * <b>VO 不是实体的别名，而是接口的契约</b>——实体加字段，接口不一定跟着变。
 *
 * <p>比实体多出来的三个字段都要经过额外查询，不是直接映射：
 * <ul>
 *   <li>{@code deptName}：join {@code sys_dept} 取名字，前端不该拿 deptId 再查一次；</li>
 *   <li>{@code roleNames}：来自 {@code sys_user_role} 的关联查询（MyBatis 嵌套 select）；</li>
 *   <li>{@code userType}：1 后台管理用户 / 2 前台注册用户，前端按它决定显示哪些列和按钮。</li>
 * </ul>
 *
 * @author 戴着假发的程序员
 */
@Data
public class UserVO {

    private Long id;

    private String username;

    /** 1 后台管理用户 / 2 前台注册用户 */
    private Integer userType;

    private String nickname;

    private String avatar;

    private String email;

    private String phone;

    /** 0未知 1男 2女 */
    private Integer gender;

    private Long deptId;

    /** 部门名称，前台用户为 null */
    private String deptName;

    /** 0正常 1禁用 */
    private Integer status;

    /** 角色名称列表，如 [超级管理员] / [普通用户] */
    private List<String> roleNames = new ArrayList<>();

    private LocalDateTime lastLoginTime;

    private String lastLoginIp;

    private String remark;

    private LocalDateTime createTime;
}
