package com.qidianit.rag.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qidianit.rag.auth.entity.SysMenu;
import com.qidianit.rag.auth.vo.MenuTreeVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 菜单 Mapper
 *
 * <p>SQL 见 {@code resources/mapper/SysMenuMapper.xml}。
 *
 * <p><b>两类方法的分工</b>：单表按主键的增删改（insert / updateById / deleteById）
 * 直接用 {@code BaseMapper}，没必要为一个 {@code select * from sys_menu where id = ?}
 * 再手写一遍；只有带子查询、带条件拼装、多表 join 的才在这里声明。
 * 判断标准不是"必须全手写"，而是"<b>手写能不能带来收益</b>"。
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface SysMenuMapper extends BaseMapper<SysMenu> {

    /**
     * 查某个用户可见的全部菜单与权限点（三表 join：菜单 ← 角色菜单 ← 用户角色）
     *
     * <p>{@code distinct} 不能省：一个用户挂两个角色时，同一条菜单会被 join 出两遍，
     * 前端菜单树里就会出现重复项——这是权限模块最经典的 bug。
     *
     * <p>这里<b>不过滤</b> {@code menu_type} 和 {@code visible}，因为调用方需要同时拿到：
     * 菜单（M/C，visible=0）用于渲染侧边栏，按钮（F，visible=1）用于提取 perms。
     * 过滤放在 Java 里做，一条 SQL 服务两个用途。
     *
     * @param userId 用户主键
     * @return 该用户经角色授权且启用中的菜单，按 父ID → 排序号 → 主键 升序
     */
    List<SysMenu> selectByUserId(@Param("userId") Long userId);

    /**
     * 查全量菜单（菜单管理页的树形表格数据源）
     *
     * <p>与 {@link #selectByUserId} 的区别：
     * <ul>
     *   <li>不按用户过滤——管理页要看的是"系统里一共有哪些菜单"；</li>
     *   <li>不过滤停用（status=1）的菜单——管理页必须能看见并改回来，
     *       否则停用一次就再也编辑不了了；</li>
     *   <li>附带 {@code role_count}，删除前能看见这条菜单被多少个角色引用。</li>
     * </ul>
     *
     * @return 平铺列表（按 父ID → 排序号 → 主键 升序），树结构由 Service 组装
     */
    List<MenuTreeVO> selectAllMenus();

    /**
     * 数某菜单下有多少个未删除的子节点（删除前的拦截校验）
     *
     * @param parentId 父菜单 ID
     */
    long countChildren(@Param("parentId") Long parentId);

    /**
     * 数某个路由地址被多少条菜单占用（唯一性校验）
     *
     * @param path      路由地址
     * @param excludeId 排除的菜单 ID（修改时排除自己），可为 null
     */
    long countByPath(@Param("path") String path, @Param("excludeId") Long excludeId);

    /**
     * 数某个权限标识被多少条菜单占用（唯一性校验）
     *
     * <p>权限标识必须全局唯一：{@code @PreAuthorize("@ss.hasPerm('sys:menu:add')")}
     * 是按字符串匹配的，两条菜单挂着同一个 perms，等于一个权限点控制了两个按钮。
     *
     * @param perms     权限标识
     * @param excludeId 排除的菜单 ID（修改时排除自己），可为 null
     */
    long countByPerms(@Param("perms") String perms, @Param("excludeId") Long excludeId);
}
