package com.qidianit.rag.auth.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.qidianit.rag.auth.dto.LoginRequest;
import com.qidianit.rag.auth.entity.SysLoginLog;
import com.qidianit.rag.auth.entity.SysMenu;
import com.qidianit.rag.auth.entity.SysUser;
import com.qidianit.rag.auth.mapper.SysMenuMapper;
import com.qidianit.rag.auth.mapper.SysUserMapper;
import com.qidianit.rag.auth.service.AuthService;
import com.qidianit.rag.auth.service.PasswordService;
import com.qidianit.rag.auth.service.SysLogService;
import com.qidianit.rag.auth.vo.LoginVO;
import com.qidianit.rag.auth.vo.MenuVO;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.common.jwt.JwtTemplate;
import io.jsonwebtoken.Claims;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 认证服务实现
 *
 * <p>登录这一条链路串起了本项目几乎所有基础能力：BCrypt 校验、失败锁定、
 * 多表查询角色、菜单树组装、JWT 签发。课上按方法顺序讲即可。
 *
 * <p><b>为什么 {@code @Service} 和 {@code @Transactional} 写在这里而不是接口上</b>：
 * 这两个注解描述的是"这个类要被 Spring 管理""这些方法要开事务"，
 * 是<b>实现细节</b>，不是契约。如果有人写第二个实现（比如短信登录），
 * 它的注解应该由它自己决定。
 *
 * @author 戴着假发的程序员
 */
@Service
public class AuthServiceImpl implements AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthServiceImpl.class);

    private final SysUserMapper userMapper;
    private final SysMenuMapper menuMapper;
    private final PasswordService passwordService;
    private final JwtTemplate jwtTemplate;
    private final SysLogService sysLogService;

    /** 登录日志：成功 */
    private static final int LOGIN_SUCCESS = 0;
    /** 登录日志：失败 */
    private static final int LOGIN_FAIL = 1;

    /** 连续失败几次锁定 */
    private final int maxLoginFail;
    /** 锁定时长（分钟） */
    private final int lockMinutes;
    /** Token 有效期（毫秒），与签署时用的是同一个配置项 */
    private final long expireMillis;

    public AuthServiceImpl(SysUserMapper userMapper,
                           SysMenuMapper menuMapper,
                           PasswordService passwordService,
                           JwtTemplate jwtTemplate,
                           SysLogService sysLogService,
                           @Value("${rag.auth.max-login-fail:5}") int maxLoginFail,
                           @Value("${rag.auth.lock-minutes:15}") int lockMinutes,
                           @Value("${jwt.expire-millis:7200000}") long expireMillis) {
        this.userMapper = userMapper;
        this.menuMapper = menuMapper;
        this.passwordService = passwordService;
        this.jwtTemplate = jwtTemplate;
        this.sysLogService = sysLogService;
        this.maxLoginFail = maxLoginFail;
        this.lockMinutes = lockMinutes;
        this.expireMillis = expireMillis;
    }

    /**
     * 登录
     *
     * <p>五道关卡，顺序不能乱：
     * ①查用户 → ②是否禁用 → ③是否锁定 → ④密码是否正确 → ⑤角色是否为空。
     *
     * <p><b>为什么"用户不存在"和"密码错误"返回同一句提示</b>：
     * 分开提示等于送人一个用户名枚举接口——攻击者能批量试探出哪些账号真实存在，
     * 再去撞库。安全与体验冲突时，这里选安全。
     */
    @Override
    public LoginVO login(LoginRequest req, String ip, String userAgent) {
        // 登录日志在 try 外先建：无论成败都要落一行，
        // 排查撞库看的是失败记录（username + 失败原因），不是成功记录
        SysLoginLog loginLog = newLoginLog(req.getUsername().trim(), ip, userAgent);
        try {
            LoginVO vo = doLogin(req, loginLog);
            loginLog.setUserId(vo.getUserId());
            loginLog.setLoginStatus(LOGIN_SUCCESS);
            loginLog.setMsg("登录成功");
            sysLogService.recordLogin(loginLog);
            return vo;
        } catch (BizException e) {
            loginLog.setLoginStatus(LOGIN_FAIL);
            loginLog.setMsg(e.getMessage());
            sysLogService.recordLogin(loginLog);
            throw e;
        }
    }

    /**
     * 登录主流程（原 login 逻辑搬家，日志埋点留在包装层）
     *
     * <p>把校验逻辑与日志记录分开：校验代码里不用到处写 recordLogin，
     * "成功失败各记一次"只发生在一处。
     *
     * @param req      登录请求
     * @param loginLog 预构建的日志对象（包装层负责填结果字段）
     * @return 登录成功信息
     */
    private LoginVO doLogin(LoginRequest req, SysLoginLog loginLog) {
        String username = req.getUsername().trim();

        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, username));
        if (user == null) {
            log.warn("登录失败：用户不存在 username={}", username);
            throw new BizException(401, "用户名或密码错误");
        }

        if (user.getStatus() != null && user.getStatus() == 1) {
            throw new BizException(403, "账号已被禁用，请联系管理员");
        }

        LocalDateTime now = LocalDateTime.now();
        if (user.getLockUntil() != null && user.getLockUntil().isAfter(now)) {
            long minutes = Duration.between(now, user.getLockUntil()).toMinutes() + 1;
            throw new BizException(403, "密码错误次数过多，账号已锁定，请 " + minutes + " 分钟后再试");
        }

        if (!passwordService.matches(req.getPassword(), user.getPassword())) {
            handleLoginFail(user, now);
        }

        // 登录成功：清零失败计数、解除锁定、记录登录痕迹
        // 【课堂重点】这里必须用 UpdateWrapper 而不是 updateById：
        // updateById 默认忽略 null 字段，lockUntil 想置回 null 根本写不进去，
        // 结果就是"明明登录成功了，账号还锁着"。
        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, user.getId())
                .set(SysUser::getLoginFailCount, 0)
                .set(SysUser::getLockUntil, null)
                .set(SysUser::getLastLoginTime, now)
                .set(SysUser::getLastLoginIp, loginLog.getIp()));

        List<String> roles = userMapper.selectRoleKeysByUserId(user.getId());
        if (roles.isEmpty()) {
            throw new BizException(403, "该账号尚未分配角色，请联系管理员");
        }

        String token = jwtTemplate.create(user.getId(), user.getUsername(), roles);
        String refreshToken = jwtTemplate.createRefresh(user.getId(), user.getUsername(), roles);
        log.info("登录成功 userId={} username={} roles={} ip={}", user.getId(), username, roles, loginLog.getIp());
        LoginVO vo = buildVO(user, token, roles);
        vo.setRefreshToken(refreshToken);
        return vo;
    }

    /**
     * 刷新令牌换新的访问令牌
     *
     * <p>验签时强制 type=refresh，防止有人拿 access token 来续命；
     * 用户状态/角色每次都重查，禁用账号或被撤权的用户不能靠旧 refresh token 继续访问。
     *
     * @param refreshToken 登录时下发的刷新令牌
     * @return 新的登录信息
     */
    @Override
    public LoginVO refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new BizException(401, "刷新令牌缺失");
        }
        Claims claims;
        try {
            claims = jwtTemplate.parseRefresh(refreshToken);
        } catch (Exception e) {
            log.warn("刷新令牌无效：{}", e.getMessage());
            throw new BizException(401, "刷新令牌无效或已过期，请重新登录");
        }

        Long userId;
        try {
            userId = Long.valueOf(claims.getSubject());
        } catch (NumberFormatException e) {
            throw new BizException(401, "刷新令牌内容非法");
        }

        SysUser user = userMapper.selectById(userId);
        if (user == null || user.getDeleted() != null && user.getDeleted() == 1) {
            throw new BizException(401, "账号不存在或已被删除");
        }
        if (user.getStatus() != null && user.getStatus() == 1) {
            throw new BizException(403, "账号已被禁用");
        }
        LocalDateTime lockUntil = user.getLockUntil();
        if (lockUntil != null && lockUntil.isAfter(LocalDateTime.now())) {
            throw new BizException(403, "账号已被锁定，请稍后再试");
        }
        List<String> roles = userMapper.selectRoleKeysByUserId(userId);
        if (roles.isEmpty()) {
            throw new BizException(403, "该账号尚未分配角色");
        }

        String newToken = jwtTemplate.create(userId, user.getUsername(), roles);
        String newRefreshToken = jwtTemplate.createRefresh(userId, user.getUsername(), roles);
        log.info("令牌刷新成功 userId={}", userId);
        LoginVO vo = buildVO(user, newToken, roles);
        vo.setRefreshToken(newRefreshToken);
        return vo;
    }

    /**
     * 密码错误处理：累加失败次数，达到阈值锁定
     */
    /**
     * 构建登录日志骨架：账号 / IP / UA 粗解析，结果字段由调用方补
     *
     * @param username  登录账号
     * @param ip        客户端 IP
     * @param userAgent 浏览器 UA 原文，可为 null
     * @return 日志对象
     */
    private SysLoginLog newLoginLog(String username, String ip, String userAgent) {
        SysLoginLog loginLog = new SysLoginLog();
        loginLog.setUsername(username);
        loginLog.setIp(ip);
        loginLog.setLoginStatus(LOGIN_FAIL);
        if (!StringUtils.hasText(userAgent)) {
            return loginLog;
        }
        // UA 粗解析：登录日志要的是"大概什么浏览器什么系统"，不是精确版本
        String ua = userAgent.toLowerCase();
        if (ua.contains("edg")) {
            loginLog.setBrowser("Edge");
        } else if (ua.contains("chrome")) {
            loginLog.setBrowser("Chrome");
        } else if (ua.contains("firefox")) {
            loginLog.setBrowser("Firefox");
        } else if (ua.contains("safari")) {
            loginLog.setBrowser("Safari");
        }
        if (ua.contains("windows")) {
            loginLog.setOs("Windows");
        } else if (ua.contains("mac os")) {
            loginLog.setOs("macOS");
        } else if (ua.contains("linux")) {
            loginLog.setOs("Linux");
        } else if (ua.contains("android")) {
            loginLog.setOs("Android");
        } else if (ua.contains("iphone") || ua.contains("ipad")) {
            loginLog.setOs("iOS");
        }
        return loginLog;
    }

    private void handleLoginFail(SysUser user, LocalDateTime now) {
        // 原子自增：并发失败请求各自 +1，不会读到同一个旧值互相覆盖。
        // 达阈值时 SQL 顺带写 lock_until，未达阈值原样保留。
        userMapper.incrLoginFailCount(user.getId(), maxLoginFail, now.plusMinutes(lockMinutes));
        Integer count = userMapper.getLoginFailCount(user.getId());
        int fail = count == null ? 0 : count;

        if (fail >= maxLoginFail) {
            log.warn("账号锁定 userId={} 连续失败={}次", user.getId(), fail);
            throw new BizException(401, "密码连续错误 " + fail + " 次，账号已锁定 " + lockMinutes + " 分钟");
        }
        log.warn("登录失败：密码错误 userId={} 第{}次", user.getId(), fail);
        throw new BizException(401, "用户名或密码错误，还可尝试 " + (maxLoginFail - fail) + " 次");
    }

    /**
     * 当前登录用户（前端刷新页面后用它恢复状态，不返回 token）
     */
    @Override
    public LoginVO currentUser(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(401, "用户不存在或已被删除");
        }
        if (user.getStatus() != null && user.getStatus() == 1) {
            throw new BizException(403, "账号已被禁用");
        }
        List<String> roles = userMapper.selectRoleKeysByUserId(userId);
        return buildVO(user, null, roles);
    }

    // ------------------------------------------------------------------
    // 组装（私有方法只属于实现，不进接口）
    // ------------------------------------------------------------------

    private LoginVO buildVO(SysUser user, String token, List<String> roles) {
        List<SysMenu> all = menuMapper.selectByUserId(user.getId());

        // 同一份菜单数据，两种用法：F 按钮抽 perms，M/C 组菜单树
        List<String> perms = all.stream()
                .map(SysMenu::getPerms)
                .filter(StringUtils::hasText)
                .distinct()
                .collect(Collectors.toList());

        LoginVO vo = new LoginVO();
        vo.setToken(token);
        vo.setExpiresIn(token == null ? null : expireMillis / 1000);
        vo.setUserId(user.getId());
        vo.setUsername(user.getUsername());
        vo.setNickname(user.getNickname());
        vo.setAvatar(user.getAvatar());
        // 前端靠它分流首页：1 进后台控制台，2 进 AI 助手
        vo.setUserType(user.getUserType());
        vo.setRoles(roles);
        vo.setPerms(perms);
        vo.setMenus(buildMenuTree(all));
        // 这里的 user 是"更新前"查出来的对象，所以拿到的是上一次登录时间
        vo.setLastLoginTime(user.getLastLoginTime());
        return vo;
    }

    /**
     * 平铺列表 → 两层菜单树
     *
     * <p>为什么只支持两层？后台菜单本来就是"目录 + 菜单"两层结构，
     * 做无限层级递归会让前端渲染和权限校验都变复杂，收益极低。
     * 真需要三层时再扩展到递归，别提前设计。
     */
    private List<MenuVO> buildMenuTree(List<SysMenu> all) {
        List<SysMenu> visibleMenus = all.stream()
                .filter(m -> !"F".equalsIgnoreCase(m.getMenuType()))
                .filter(m -> m.getVisible() == null || m.getVisible() == 0)
                .toList();

        Map<Long, MenuVO> nodeMap = new LinkedHashMap<>();
        for (SysMenu m : visibleMenus) {
            MenuVO node = new MenuVO();
            node.setId(m.getId());
            node.setParentId(m.getParentId());
            node.setName(m.getMenuName());
            node.setPath(m.getPath());
            node.setIcon(m.getIcon());
            node.setType(m.getMenuType());
            nodeMap.put(m.getId(), node);
        }

        List<MenuVO> roots = new ArrayList<>();
        for (MenuVO node : nodeMap.values()) {
            MenuVO parent = nodeMap.get(node.getParentId());
            // 父节点不在结果集里（没授权 / 被停用）时，当前节点自己升为根，
            // 否则这条菜单会凭空消失——这是菜单树最常见的"丢了半棵树"问题
            if (parent == null || node.getParentId() == null || node.getParentId() == 0L) {
                roots.add(node);
            } else {
                parent.getChildren().add(node);
            }
        }
        return roots;
    }
}
