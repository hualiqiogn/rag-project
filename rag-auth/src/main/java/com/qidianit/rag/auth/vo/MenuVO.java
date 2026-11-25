package com.qidianit.rag.auth.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 菜单树节点（登录后返回给前端，用于动态渲染侧边栏）
 *
 * <p>只保留前端渲染真正需要的字段。不要把实体 {@code SysMenu} 直接返回：
 * 那样会把 create_by、deleted 这些与界面无关的字段也吐出去，
 * 接口一变宽，前端就开始依赖不该依赖的东西。
 *
 * @author 戴着假发的程序员
 */
@Data
public class MenuVO {

    private Long id;

    private Long parentId;

    /** 菜单名，如"大模型管理" */
    private String name;

    /** 前端路由路径，如 /admin/model */
    private String path;

    /** Element Plus 图标组件名，如 Cpu */
    private String icon;

    /** M 目录 / C 菜单（F 按钮不下发，只下发 perms） */
    private String type;

    private List<MenuVO> children = new ArrayList<>();
}
