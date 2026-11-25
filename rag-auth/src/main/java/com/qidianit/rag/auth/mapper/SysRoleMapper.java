package com.qidianit.rag.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.auth.entity.SysRole;
import com.qidianit.rag.auth.vo.RoleVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 角色 Mapper
 *
 * <p>接口只写方法签名，SQL 一律在 {@code resources/mapper/SysRoleMapper.xml}。
 * 中间表 {@code sys_role_menu} 没有实体类——它只是"关系"，为它建实体纯属多余，
 * 增删都走这里的 XML SQL。
 *
 * <p><b>分页为什么能直接作用在 XML 自定义 SQL 上</b>：MyBatis-Plus 的分页插件
 * 拦截的是 {@code StatementHandler}，不管 SQL 来自注解、XML 还是 BaseMapper，
 * 只要方法第一个参数是 {@code Page}，它就会自动拼 limit 并补一次 count。
 * 这也是"SQL 进 XML"之后分页不退化的证据，课上可以打开 SQL 日志指给学生看。
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface SysRoleMapper extends BaseMapper<SysRole> {

    /**
     * 分页查角色列表，附带每个角色的用户数
     *
     * @param page    MP 分页对象（插件自动拼 limit / count）
     * @param keyword 模糊匹配角色名或标识，为空则不过滤
     */
    Page<RoleVO> selectRolePage(Page<RoleVO> page, @Param("keyword") String keyword);

    /**
     * 数某角色下挂了多少用户（删除角色前的校验）
     */
    long countUsersByRoleId(@Param("roleId") Long roleId);

    /**
     * 查角色已授权的菜单 ID 集合（分配菜单弹窗回显用）
     */
    List<Long> selectMenuIdsByRoleId(@Param("roleId") Long roleId);

    /**
     * 清空角色的菜单授权（分配菜单 = 先全删再全插）
     */
    int deleteRoleMenusByRoleId(@Param("roleId") Long roleId);

    /**
     * 批量写入角色-菜单授权（XML foreach 拼 values）
     */
    int insertRoleMenus(@Param("roleId") Long roleId, @Param("menuIds") List<Long> menuIds);

    /**
     * 按菜单清理授权关联（删除菜单时调用）
     *
     * <p>方向与 {@link #deleteRoleMenusByRoleId} 相反：那个是"这个角色不要任何菜单了"，
     * 这个是"这条菜单没了，所有角色都别再引用它"。
     *
     * <p><b>不做这一步会怎样</b>：{@code sys_role_menu} 里留下指向已删菜单的孤儿记录。
     * 因为查询都走 join，界面上看不出异常，但数据在慢慢变脏，
     * 而且新菜单一旦复用了同一个自增 ID（比如手工 reset 过自增值），
     * 老角色会莫名其妙"继承"一个从未授权过的新菜单——这类 bug 极难排查。
     */
    int deleteRoleMenusByMenuId(@Param("menuId") Long menuId);
}
