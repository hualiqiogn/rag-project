package com.qidianit.rag.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.auth.entity.SysUser;
import com.qidianit.rag.auth.vo.UserVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 用户 Mapper
 *
 * <p>本项目标准：<b>Mapper 接口只写方法签名，SQL 一律写在
 * {@code src/main/resources/mapper/XxxMapper.xml}</b>，接口里不出现 {@code @Select}
 * 这类注解 SQL。
 *
 * <p>理由（课上必讲）：
 * <ul>
 *   <li>注解里的 SQL 是字符串，没有语法高亮、没有格式化、改一个 where 也要重新编译；</li>
 *   <li>一旦出现 {@code <if>} 动态条件，注解会写成一坨 Java 字符串拼接，无法维护；</li>
 *   <li>XML 与接口同 namespace 绑定，DBA 可以直接审 SQL，不需要看 Java 代码。</li>
 * </ul>
 *
 * <p>XML 位置：{@code rag-auth/src/main/resources/mapper/SysUserMapper.xml}，
 * 由 {@code mybatis-plus.mapper-locations=classpath*:/mapper/**}{@code /*.xml} 自动加载
 * （在 Nacos 的 {@code rag-datasource-dev.yml} 里配置）。
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {

    /**
     * 用户分页列表（后台管理页）
     *
     * <p><b>{@code userType} 由 Service 层强制传入，不来自请求参数</b>：
     * 后台用户列表只看 type=1，前台用户列表只看 type=2，过滤写在 SQL 里，
     * 前端就算传别的值也改不了这个 where 条件。
     *
     * <p>返回 {@code UserVO} 而不是 {@code SysUser}：列表要展示部门名和角色名，
     * 这两个都得额外查询，让 SQL 一次做完比在 Java 里循环查更省事。
     *
     * <p>MyBatis-Plus 的分页插件对「自定义 XML + Page 作第一个参数」同样生效，
     * 不需要自己写 limit——插件会拦下执行并拼上 {@code limit ?,?} 和 count 查询。
     *
     * @param page     分页参数，必须是第一个参数（插件靠位置识别）
     * @param userType 1 后台管理用户 / 2 前台注册用户
     * @param keyword  模糊匹配账号或昵称，为空则不过滤
     */
    Page<UserVO> selectUserPage(Page<?> page,
                                @Param("userType") Integer userType,
                                @Param("keyword") String keyword,
                                @Param("scopeDeptId") Long scopeDeptId,
                                @Param("scopeUserId") Long scopeUserId);

    /**
     * 查当前用户所有启用角色中最严格的数据范围
     *
     * <p>data_scope：1 全部 / 2 本部门 / 3 仅本人。多角色取数值最大（最严格）的那个，
     * 权限不叠加——否则给用户多加一个"全部数据"角色就越权了。
     *
     * @param userId 用户主键
     * @return 数据范围；无有效角色返回 null，按最严格的"仅本人"处理
     */
    Integer selectDataScopeByUserId(@Param("userId") Long userId);

    /**
     * 按主键查单个用户（含部门名、角色名），编辑回显用
     */
    UserVO selectUserVoById(@Param("id") Long id);

    /**
     * 账号查重
     *
     * <p><b>刻意不带 {@code deleted = 0}</b>：{@code uk_username} 是普通唯一索引，
     * 逻辑删除的记录仍然占着这个名字。如果查重时排除已删记录，
     * 会出现"查重通过 → 插入时报 Duplicate entry"的诡异现象。
     * 一句话：<b>唯一索引怎么约束，查重就怎么查</b>。
     */
    int countUsername(@Param("username") String username);

    /**
     * 查用户拥有的角色标识（ADMIN / USER）
     *
     * <p>注意过滤条件一个都不能少：
     * <ul>
     *   <li>{@code r.status = 0} 停用的角色不该继续生效（这是"下线一个角色"的正确姿势）；</li>
     *   <li>{@code r.deleted = 0} 手写 SQL 不经过 MyBatis-Plus，逻辑删除要自己加。</li>
     * </ul>
     *
     * @param userId 用户主键
     * @return 角色标识列表，按 {@code sys_role.sort} 升序；无角色时返回空列表
     */
    List<String> selectRoleKeysByUserId(@Param("userId") Long userId);

    /**
     * 查用户的角色名称列表（列表页展示用）
     *
     * <p>不过滤 status：管理员要看得到"这个账号挂着哪些角色"，
     * 包括已停用的——否则会出现"用户登不进去、列表却看不出为什么"。
     */
    List<String> selectRoleNamesByUserId(@Param("userId") Long userId);

    /**
     * 查用户被分配的角色 ID 集合（分配角色弹窗回显用）
     *
     * <p>与 {@link #selectRoleKeysByUserId} 的区别：这里不过滤 status/deleted，
     * 因为回显要如实反映库里存了什么（角色被停用也要显示出来，否则保存时会把
     * "停用角色"静默丢掉——用户以为分配了，其实没写进去）。
     *
     * @param userId 用户主键
     */
    List<Long> selectRoleIdsByUserId(@Param("userId") Long userId);

    /**
     * 清空用户的角色分配（分配角色 = 先全删再全插）
     */
    int deleteUserRolesByUserId(@Param("userId") Long userId);

    /**
     * 批量写入用户-角色分配（XML foreach 拼 values）
     */
    int insertUserRoles(@Param("userId") Long userId, @Param("roleIds") List<Long> roleIds);

    /**
     * 登录失败原子自增，达阈值时顺带置锁定时间
     *
     * <p>必须在 SQL 里做 {@code login_fail_count = login_fail_count + 1}：
     * 先 select 出来在 Java 里 +1 再写回，并发失败请求会读到同一个旧值、
     * 写回同一个新值，计数丢失，锁定阈值被绕过。
     *
     * @param userId    用户主键
     * @param maxFail   锁定阈值
     * @param lockUntil 锁定截止时间；失败次数未达阈值时 SQL 不动 lock_until
     * @return 影响行数
     */
    int incrLoginFailCount(@Param("userId") Long userId,
                           @Param("maxFail") int maxFail,
                           @Param("lockUntil") java.time.LocalDateTime lockUntil);

    /**
     * 查当前失败次数（自增后回读，用于生成剩余次数提示）
     *
     * @param userId 用户主键
     * @return 失败次数
     */
    Integer getLoginFailCount(@Param("userId") Long userId);
}
