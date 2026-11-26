package com.qidianit.rag.auth.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.auth.dto.PasswordRequest;
import com.qidianit.rag.auth.dto.ProfileRequest;
import com.qidianit.rag.auth.dto.RegisterRequest;
import com.qidianit.rag.auth.dto.UserCreateRequest;
import com.qidianit.rag.auth.dto.UserUpdateRequest;
import com.qidianit.rag.auth.entity.SysRole;
import com.qidianit.rag.auth.entity.SysUser;
import com.qidianit.rag.auth.mapper.SysRoleMapper;
import com.qidianit.rag.auth.mapper.SysUserMapper;
import com.qidianit.rag.auth.service.PasswordService;
import com.qidianit.rag.auth.service.UserService;
import com.qidianit.rag.auth.vo.UserVO;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户管理实现
 *
 * <p>这个类集中体现了"两类用户共表"的所有隔离手段，按下面的顺序读：
 * <ol>
 *   <li><b>写入时硬编码类型</b>：{@link #create} 写 1、{@link #register} 写 2，
 *       两条入口都不读请求里的类型字段——这是防参数提权的第一道闸；</li>
 *   <li><b>查询时强制过滤</b>：{@link #page} 把 userType 校验成 1/2 后交给 SQL 做 where，
 *       前端换个参数也翻不到另一类用户；</li>
 *   <li><b>跨类型操作拦截</b>：{@link #update} 对前台用户忽略部门/角色，
 *       {@code RoleService.assignRolesToUser} 直接拒绝给前台用户分配角色；</li>
 *   <li><b>自身保护</b>：不能禁用自己、不能删自己，不能动超级管理员。</li>
 * </ol>
 *
 * @author 戴着假发的程序员
 */
@Service
public class UserServiceImpl implements UserService {

    private static final Logger log = LoggerFactory.getLogger(UserServiceImpl.class);

    /** 后台管理用户 */
    private static final int TYPE_ADMIN = 1;
    /** 前台注册用户 */
    private static final int TYPE_FRONT = 2;

    /** 数据范围：全部 / 本部门 / 仅本人，与 sys_role.data_scope 字典一致 */
    private static final int SCOPE_ALL = 1;
    private static final int SCOPE_DEPT = 2;
    private static final int SCOPE_SELF = 3;

    /** 超级管理员角色标识：挂了它的账号不允许删除、不允许禁用 */
    private static final String ROLE_KEY_ADMIN = "ADMIN";
    /** 前台注册用户默认角色标识 */
    private static final String ROLE_KEY_USER = "USER";

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final PasswordService passwordService;

    public UserServiceImpl(SysUserMapper userMapper,
                           SysRoleMapper roleMapper,
                           PasswordService passwordService) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.passwordService = passwordService;
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    @Override
    public PageResult<UserVO> page(long pageNum, long pageSize, Integer userType, String keyword,
                                   Long operatorId) {
        // 【安全要点】只认 1 和 2，其它值一律拒绝。
        // 如果把 userType 当初普通筛选条件直接拼进 SQL，前端传个 3 或者 null
        // 就可能把两类用户混在一起，或者绕过类型隔离。
        if (userType == null || (userType != TYPE_ADMIN && userType != TYPE_FRONT)) {
            throw new BizException(400, "用户类型只能是 1（后台管理用户）或 2（前台注册用户）");
        }
        if (operatorId == null) {
            throw new BizException(401, "未登录或令牌缺失");
        }

        // 数据范围：1 全部 / 2 本部门 / 3 仅本人。多角色取最严格值，
        // 查不到角色（null）时也按"仅本人"处理——宁可少看，不可越权。
        // ADMIN 是超管，恒见全部：角色表 data_scope 配错也不会把管理员锁在自己的记录上。
        Long scopeDeptId = null;
        Long scopeUserId = null;
        boolean admin = userMapper.selectRoleKeysByUserId(operatorId).contains(ROLE_KEY_ADMIN);
        if (!admin) {
            Integer scope = userMapper.selectDataScopeByUserId(operatorId);
            if (scope == null || scope == SCOPE_SELF) {
                scopeUserId = operatorId;
            } else if (scope == SCOPE_DEPT) {
                SysUser operator = userMapper.selectById(operatorId);
                scopeDeptId = operator == null ? -1L : operator.getDeptId();
                // 操作者没有部门：本部门范围看不到任何人，用不可能的主键值兜底
                if (scopeDeptId == null) {
                    scopeDeptId = -1L;
                }
            }
            // 剩下 scope == SCOPE_ALL 时不带任何过滤条件，见全部
        }

        String kw = StringUtils.hasText(keyword) ? keyword.trim() : null;
        Page<UserVO> page = userMapper.selectUserPage(new Page<>(pageNum, pageSize),
                userType, kw, scopeDeptId, scopeUserId);
        return new PageResult<>(page.getCurrent(), page.getSize(), page.getTotal(), page.getRecords());
    }

    @Override
    public UserVO detail(Long id) {
        UserVO vo = userMapper.selectUserVoById(id);
        if (vo == null) {
            throw new BizException(404, "用户不存在或已被删除");
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 后台管理
    // ------------------------------------------------------------------

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long create(UserCreateRequest req, Long operatorId) {
        String username = req.getUsername().trim();
        checkUsernameUnique(username);

        if (req.getDeptId() == null) {
            throw new BizException(400, "后台管理用户必须选择所属部门");
        }
        if (req.getRoleIds() == null || req.getRoleIds().isEmpty()) {
            throw new BizException(400, "至少分配一个角色，否则新账号登录会被拒绝");
        }

        LocalDateTime now = LocalDateTime.now();
        SysUser user = new SysUser();
        user.setUsername(username);
        // 【关键】类型写死，请求体里根本没有这个字段
        user.setUserType(TYPE_ADMIN);
        user.setPassword(passwordService.encode(req.getPassword()));
        user.setNickname(StringUtils.hasText(req.getNickname()) ? req.getNickname().trim() : username);
        user.setEmail(blankToNull(req.getEmail()));
        user.setPhone(blankToNull(req.getPhone()));
        user.setGender(req.getGender() == null ? 0 : req.getGender());
        user.setDeptId(req.getDeptId());
        user.setStatus(req.getStatus() == null ? 0 : req.getStatus());
        user.setRemark(blankToNull(req.getRemark()));
        user.setPwdUpdateTime(now);
        user.setCreateBy(operatorId);
        user.setCreateTime(now);
        userMapper.insert(user);

        userMapper.insertUserRoles(user.getId(), req.getRoleIds());
        log.info("新增后台用户 id={} username={} operator={}", user.getId(), username, operatorId);
        return user.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(Long id, UserUpdateRequest req, Long operatorId) {
        SysUser user = requireUser(id);

        // 【跨类型拦截】前台用户的部门/角色不由后台维护：
        // 前台账号没有组织归属，角色是注册时系统绑定的 USER。
        // 这里选择"静默忽略"而不是报错，因为同一个编辑弹窗要服务两种用户，
        // 报错会让管理员以为操作失败。
        boolean isAdminUser = user.getUserType() != null && user.getUserType() == TYPE_ADMIN;

        // 用 UpdateWrapper 显式 set 每一个字段：
        // updateById 默认跳过 null 字段，导致"清空备注/清空手机号"永远存不进去。
        LambdaUpdateWrapper<SysUser> update = new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, id)
                .set(SysUser::getNickname, req.getNickname().trim())
                .set(SysUser::getEmail, blankToNull(req.getEmail()))
                .set(SysUser::getPhone, blankToNull(req.getPhone()))
                .set(SysUser::getGender, req.getGender() == null ? 0 : req.getGender())
                .set(SysUser::getRemark, blankToNull(req.getRemark()))
                // 编辑弹窗里能改状态，就必须写进去；漏 set 会静默忽略，
                // 管理员以为禁用了账号，实际状态没变——与独立的状态切换接口口径也要一致
                .set(SysUser::getStatus, req.getStatus() == null ? 0 : req.getStatus())
                .set(SysUser::getUpdateBy, operatorId)
                .set(SysUser::getUpdateTime, LocalDateTime.now());

        if (isAdminUser) {
            if (req.getDeptId() == null) {
                throw new BizException(400, "后台管理用户必须选择所属部门");
            }
            update.set(SysUser::getDeptId, req.getDeptId());
        }

        userMapper.update(null, update);

        if (isAdminUser && req.getRoleIds() != null && !req.getRoleIds().isEmpty()) {
            userMapper.deleteUserRolesByUserId(id);
            userMapper.insertUserRoles(id, req.getRoleIds());
        }
        log.info("编辑用户 id={} operator={}", id, operatorId);
    }

    @Override
    public void resetPassword(Long id, String newPassword, Long operatorId) {
        requireUser(id);
        // 重置密码时顺手解锁：否则会出现"密码已重置，但账号还锁着 15 分钟"，
        // 用户反复输入新密码也进不来，最后只能找 DBA 改库。
        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, id)
                .set(SysUser::getPassword, passwordService.encode(newPassword))
                .set(SysUser::getPwdUpdateTime, LocalDateTime.now())
                .set(SysUser::getLoginFailCount, 0)
                .set(SysUser::getLockUntil, null)
                .set(SysUser::getUpdateBy, operatorId)
                .set(SysUser::getUpdateTime, LocalDateTime.now()));
        log.info("重置密码 id={} operator={}", id, operatorId);
    }

    @Override
    public void changeStatus(Long id, Integer status, Long operatorId) {
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException(400, "状态只能是 0（正常）或 1（禁用）");
        }
        SysUser user = requireUser(id);

        if (status == 1) {
            // 红线一：不能禁用自己——相当于给自己上锁，且当场生效（Token 还能用，
            // 但 /auth/me 会 403，刷新页面就被踢出去）
            if (id.equals(operatorId)) {
                throw new BizException(400, "不能禁用自己的账号");
            }
            // 红线二：超级管理员不允许禁用——禁用之后没人能进后台恢复，只能改数据库
            if (hasRole(id, ROLE_KEY_ADMIN)) {
                throw new BizException(400, "超级管理员账号不允许禁用");
            }
        }

        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, id)
                .set(SysUser::getStatus, status)
                .set(SysUser::getUpdateBy, operatorId)
                .set(SysUser::getUpdateTime, LocalDateTime.now()));
        log.info("用户状态变更 id={} status={} operator={}", id, status, operatorId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void remove(Long id, Long operatorId) {
        SysUser user = requireUser(id);
        if (id.equals(operatorId)) {
            throw new BizException(400, "不能删除当前登录的账号");
        }
        if (hasRole(id, ROLE_KEY_ADMIN)) {
            throw new BizException(400, "超级管理员账号不允许删除");
        }

        // 逻辑删除：MP 全局配置了 logic-delete-field，deleteById 会改 deleted 而不是物理删
        userMapper.deleteById(id);
        // 关联表没有逻辑删除，手工清理，避免留下指向已删用户的孤儿授权
        userMapper.deleteUserRolesByUserId(id);
        log.info("删除用户 id={} username={} type={} operator={}",
                id, user.getUsername(), user.getUserType(), operatorId);
    }

    // ------------------------------------------------------------------
    // 前台自助
    // ------------------------------------------------------------------

    @Override
    @Transactional(rollbackFor = Exception.class)
    public UserVO register(RegisterRequest req) {
        String username = req.getUsername().trim();
        checkUsernameUnique(username);

        LocalDateTime now = LocalDateTime.now();
        SysUser user = new SysUser();
        user.setUsername(username);
        // 【关键】类型写死为前台用户；注册接口是全网可访问的，
        // 一旦允许前端指定类型，这里就是一个"自助注册成管理员"的漏洞。
        user.setUserType(TYPE_FRONT);
        user.setPassword(passwordService.encode(req.getPassword()));
        // 昵称不填就用账号名：注册步骤越少越好，这是产品决策
        user.setNickname(StringUtils.hasText(req.getNickname()) ? req.getNickname().trim() : username);
        user.setEmail(blankToNull(req.getEmail()));
        user.setPhone(blankToNull(req.getPhone()));
        user.setGender(0);
        user.setDeptId(null);          // 前台用户没有组织归属
        user.setStatus(0);
        user.setPwdUpdateTime(now);
        user.setCreateTime(now);
        userMapper.insert(user);

        // 自动绑 USER 角色：角色也由服务端决定，前端不参与
        Long userRoleId = roleIdOf(ROLE_KEY_USER);
        userMapper.insertUserRoles(user.getId(), List.of(userRoleId));

        log.info("前台注册成功 id={} username={}", user.getId(), username);
        return detail(user.getId());
    }

    @Override
    public void updateProfile(Long userId, ProfileRequest req) {
        requireUser(userId);
        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, userId)
                .set(SysUser::getNickname, req.getNickname().trim())
                .set(SysUser::getEmail, blankToNull(req.getEmail()))
                .set(SysUser::getPhone, blankToNull(req.getPhone()))
                .set(SysUser::getGender, req.getGender() == null ? 0 : req.getGender())
                .set(SysUser::getAvatar, blankToNull(req.getAvatar()))
                .set(SysUser::getUpdateTime, LocalDateTime.now()));
    }

    @Override
    public void changeOwnPassword(Long userId, PasswordRequest req) {
        SysUser user = requireUser(userId);
        if (!StringUtils.hasText(req.getOldPassword())) {
            throw new BizException(400, "请输入原密码");
        }
        if (!passwordService.matches(req.getOldPassword(), user.getPassword())) {
            throw new BizException(400, "原密码不正确");
        }
        if (passwordService.matches(req.getNewPassword(), user.getPassword())) {
            throw new BizException(400, "新密码不能与原密码相同");
        }
        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, userId)
                .set(SysUser::getPassword, passwordService.encode(req.getNewPassword()))
                .set(SysUser::getPwdUpdateTime, LocalDateTime.now()));
        log.info("用户修改密码 userId={}", userId);
    }

    // ------------------------------------------------------------------
    // 私有校验
    // ------------------------------------------------------------------

    private SysUser requireUser(Long id) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException(404, "用户不存在或已被删除");
        }
        return user;
    }

    private void checkUsernameUnique(String username) {
        if (userMapper.countUsername(username) > 0) {
            // 提示里不说"是后台账号还是前台账号"：那等于送人一个账号探测接口
            throw new BizException(400, "登录账号 " + username + " 已被占用，请换一个");
        }
    }

    private boolean hasRole(Long userId, String roleKey) {
        return userMapper.selectRoleKeysByUserId(userId).contains(roleKey);
    }

    /**
     * 按角色标识取角色主键
     *
     * <p>不用硬编码 id=2：角色表是数据不是常量，管理员完全可能删掉重建、
     * 或者把 USER 的 id 改成别的值。按业务标识查才是稳的。
     */
    private Long roleIdOf(String roleKey) {
        SysRole role = roleMapper.selectOne(new LambdaQueryWrapper<SysRole>()
                .eq(SysRole::getRoleKey, roleKey)
                .eq(SysRole::getStatus, 0)
                .last("limit 1"));
        if (role == null) {
            // 这是"系统数据缺失"，不是用户操作错误，用 500 更准确
            throw new BizException(500, "系统未配置角色 " + roleKey + "，请联系管理员");
        }
        return role.getId();
    }

    /** 空字符串统一存 null：否则数据库里会同时存在 '' 和 NULL 两种"空"，统计和查询都会踩坑 */
    private String blankToNull(String s) {
        return StringUtils.hasText(s) ? s.trim() : null;
    }
}
