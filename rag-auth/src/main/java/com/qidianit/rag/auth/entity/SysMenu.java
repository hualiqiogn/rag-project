package com.qidianit.rag.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 菜单 / 权限点实体（对应 rag_auth.sys_menu）
 *
 * <p>三种类型共存于一张表：
 * <ul>
 *   <li><b>M</b> 目录——只是分组，本身不可点；</li>
 *   <li><b>C</b> 菜单——对应前端一个路由，{@code path} 必须和 router 里的真实路径一致；</li>
 *   <li><b>F</b> 按钮——{@code path} 为 null、{@code visible=1}（隐藏），
 *       只提供 {@code perms} 字符串给前端做 v-if / 按钮级权限。</li>
 * </ul>
 * 所以"删掉一个按钮权限"要去菜单表找 F 类型记录，这是学生最常找错的地方。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("sys_menu")
public class SysMenu {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long parentId;

    private String menuName;

    /** M目录 / C菜单 / F按钮 */
    private String menuType;

    private String path;

    private String component;

    /** 权限标识，如 ai:model:add */
    private String perms;

    /** Element Plus 图标组件名，如 Cpu / DataLine */
    private String icon;

    private Integer sort;

    /** 0显示 1隐藏（F 按钮固定为 1） */
    private Integer visible;

    private Integer status;

    private String remark;

    private Integer deleted;

    private Long createBy;

    private LocalDateTime createTime;

    private Long updateBy;

    private LocalDateTime updateTime;
}
