package com.qidianit.rag.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 菜单新增 / 修改请求
 *
 * <p>这里只做<b>单字段</b>格式校验。像"目录必须填路由地址""按钮必须填权限标识"
 * 这种<b>跨字段</b>规则放到 {@code MenuServiceImpl} 里——用自定义注解也能做，
 * 但一个两行的 if 就能说清的事，不值得引入一整套约束注解，学生也更容易看懂。
 *
 * @author 戴着假发的程序员
 */
@Data
public class MenuRequest {

    /** 上级菜单 ID，0 = 顶级菜单 */
    @NotNull(message = "请选择上级菜单")
    private Long parentId;

    @NotBlank(message = "菜单名称不能为空")
    @Size(max = 50, message = "菜单名称最长 50 字")
    private String menuName;

    /**
     * M 目录 / C 菜单 / F 按钮
     *
     * <p>类型决定了后面几个字段的必填性：
     * <ul>
     *   <li>M：path 必填（侧边栏要有索引），perms 通常留空；</li>
     *   <li>C：path 必填、perms 必填（页面级权限点）；</li>
     *   <li>F：perms 必填，path / component / icon 必须为空。</li>
     * </ul>
     */
    @NotBlank(message = "菜单类型不能为空")
    @Pattern(regexp = "^[MCF]$", message = "菜单类型只能是 M（目录）/ C（菜单）/ F（按钮）")
    private String menuType;

    @Size(max = 200, message = "路由地址最长 200 字")
    private String path;

    @Size(max = 255, message = "组件路径最长 255 字")
    private String component;

    @Size(max = 100, message = "权限标识最长 100 字")
    private String perms;

    @Size(max = 100, message = "图标名最长 100 字")
    private String icon;

    private Integer sort;

    /** 0 显示 1 隐藏（F 按钮由后端强制置 1） */
    private Integer visible;

    /** 0 正常 1 停用 */
    private Integer status;

    @Size(max = 500, message = "备注最长 500 字")
    private String remark;
}
