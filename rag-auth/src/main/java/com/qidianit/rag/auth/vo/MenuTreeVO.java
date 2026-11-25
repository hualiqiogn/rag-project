package com.qidianit.rag.auth.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 菜单树节点（<b>管理端</b>视图，菜单管理页专用）
 *
 * <p>为什么不复用 {@link MenuVO}：那个是<b>登录侧渲染</b>视图，只带侧边栏用得上的
 * 五个字段（name / path / icon / type / children），字段少是刻意的——
 * 接口暴露得越窄，前端越不会依赖不该依赖的东西。
 * 菜单管理页要显示权限标识、排序、状态、角色引用数，需求完全不同，
 * 所以单独一个 VO。<b>别为了少写一个类，让两个场景共用同一个出参模型。</b>
 *
 * @author 戴着假发的程序员
 */
@Data
public class MenuTreeVO {

    private Long id;

    private Long parentId;

    /** 菜单名称（对应表字段 menu_name，管理页直接展示） */
    private String menuName;

    /** M 目录 / C 菜单 / F 按钮 */
    private String menuType;

    private String path;

    private String component;

    private String perms;

    private String icon;

    private Integer sort;

    /** 0 显示 1 隐藏 */
    private Integer visible;

    /** 0 正常 1 停用 */
    private Integer status;

    private String remark;

    /**
     * 被多少个角色引用（子查询统计）
     *
     * <p>删除菜单时把这个数字摆给操作者看：删掉之后哪些角色会失去入口，
     * 心里有数才点得下去。
     */
    private Long roleCount;

    private LocalDateTime createTime;

    private List<MenuTreeVO> children = new ArrayList<>();
}
