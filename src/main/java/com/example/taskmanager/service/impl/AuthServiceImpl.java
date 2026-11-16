package com.example.taskmanager.service.impl;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.dto.AuthSession;
import com.example.taskmanager.dto.ChangePasswordRequest;
import com.example.taskmanager.dto.LoginRequest;
import com.example.taskmanager.dto.LoginResponse;
import com.example.taskmanager.dto.RecoveryResetRequest;
import com.example.taskmanager.dto.RegisterRequest;
import com.example.taskmanager.dto.RegisterSession;
import com.example.taskmanager.dto.UpdateProfileRequest;
import com.example.taskmanager.dto.UserProfileResponse;
import com.example.taskmanager.entity.SysUser;
import com.example.taskmanager.exception.BusinessException;
import com.example.taskmanager.exception.RefreshTokenException;
import com.example.taskmanager.mapper.SysUserMapper;
import com.example.taskmanager.mapper.TaskCompletionMapper;
import com.example.taskmanager.mapper.TaskMapper;
import com.example.taskmanager.service.AuthService;
import com.example.taskmanager.service.LoginAttemptService;
import com.example.taskmanager.config.RegisterProperties;
import com.example.taskmanager.service.NotificationService;
import com.example.taskmanager.service.PasswordPolicy;
import com.example.taskmanager.service.RecoveryAttemptService;
import com.example.taskmanager.service.RefreshTokenService;
import com.example.taskmanager.service.TokenBlacklistService;
import com.example.taskmanager.service.UserPasswordVerifier;
import com.example.taskmanager.util.JwtUtil;
import com.example.taskmanager.util.RecoveryCodeUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 认证服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthServiceImpl implements AuthService {

    /**
     * 用户不存在时用来陪跑一次 BCrypt 校验的占位哈希。
     * 目的：让"用户不存在"和"密码错误"的响应耗时接近，避免通过时间差猜用户名。
     * 这个哈希对应的明文不使用，也不在任何地方出现。
     */
    private static final String DUMMY_HASH =
            "$2b$10$On5JyJId5JNCEPOnCyiK..v.VCbnZm.2k1KdYwXqudyXqw.8mmZVa";

    /**
     * 用户名不可用的对外文案
     *
     * 刻意不写「已被占用」：注册接口靠成功/失败本来就能试出占用，
     * 这句只是少给一句明确确认。真想堵枚举得靠邮箱验证或管理员发号。
     */
    private static final String USERNAME_TAKEN_MESSAGE = "用户名不可用，请换一个";

    private final SysUserMapper sysUserMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final TokenBlacklistService tokenBlacklistService;
    private final UserPasswordVerifier userPasswordVerifier;
    private final TaskMapper taskMapper;
    private final TaskCompletionMapper taskCompletionMapper;
    private final LoginAttemptService loginAttemptService;
    private final RefreshTokenService refreshTokenService;
    private final NotificationService notificationService;
    private final RegisterProperties registerProperties;
    private final PasswordPolicy passwordPolicy;
    private final RecoveryAttemptService recoveryAttemptService;

    @Override
    @Transactional
    public AuthSession login(LoginRequest request, String clientIp) {
        // 限流放在最前面：已经被锁的用户名连 BCrypt 都不用算，省 CPU 也省数据库
        if (loginAttemptService.isBlocked(request.getUsername(), clientIp)) {
            log.warn("登录失败，尝试次数过多: username={}, ip={}", request.getUsername(), clientIp);
            throw new BusinessException(Constants.ErrorCode.LOGIN_RATE_LIMITED,
                    "登录失败次数过多，请稍后再试");
        }

        SysUser user = sysUserMapper.selectByUsername(request.getUsername());

        // 统一提示"用户名或密码错误"：区分两者等于免费给攻击者做用户名枚举
        if (user == null) {
            passwordEncoder.matches(request.getPassword(), DUMMY_HASH);
            loginAttemptService.recordFailure(request.getUsername(), clientIp);
            log.warn("登录失败，用户不存在: username={}", request.getUsername());
            throw new BusinessException(Constants.ErrorCode.LOGIN_FAILED, "用户名或密码错误");
        }

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            loginAttemptService.recordFailure(request.getUsername(), clientIp);
            log.warn("登录失败，密码错误: userId={}", user.getId());
            throw new BusinessException(Constants.ErrorCode.LOGIN_FAILED, "用户名或密码错误");
        }

        if (!Integer.valueOf(Constants.UserStatus.ENABLED).equals(user.getStatus())) {
            log.warn("登录失败，账号已禁用: userId={}", user.getId());
            throw new BusinessException(Constants.ErrorCode.UNAUTHORIZED, "账号已被禁用");
        }

        // 成功一次就把失败计数清掉，别让历史失败拖累正常用户
        loginAttemptService.clear(request.getUsername());

        // 登录成功后顺手清该用户的老行；不放在刷新事务里，避免拉长 FOR UPDATE 临界区
        refreshTokenService.cleanupForUser(user.getId());

        // 敏感字段不外泄：这里只打 ID 和用户名，密码哈希不进日志
        log.info("登录成功: userId={}, username={}", user.getId(), user.getUsername());

        return buildAuthSession(user);
    }

    @Override
    @Transactional
    public RegisterSession register(RegisterRequest request) {
        // 紧急制动：注册通道关掉时一律拒绝，连用户名都不查
        if (!registerProperties.isEnabled()) {
            throw new BusinessException(Constants.ErrorCode.REGISTER_DISABLED, "注册暂未开放");
        }
        passwordPolicy.validate(request.getPassword());
        // 配了邀请码就校验；常量时间比较，避免按响应时间逐位猜
        String requiredCode = registerProperties.getInviteCode();
        if (StringUtils.hasText(requiredCode)) {
            String provided = request.getInviteCode() == null ? "" : request.getInviteCode().trim();
            if (!MessageDigest.isEqual(
                    requiredCode.getBytes(StandardCharsets.UTF_8),
                    provided.getBytes(StandardCharsets.UTF_8))) {
                throw new BusinessException(Constants.ErrorCode.INVITE_CODE_WRONG, "邀请码不正确");
            }
        }

        String username = request.getUsername().trim();

        // 先查一次是为了给出友好提示；并发注册时下面 catch 唯一索引冲突才是最终防线
        // 文案刻意不写「已存在」：注册接口靠成功/失败本来就能试出用户名占用，
        // 这里只是少给一句确认，真要堵枚举得靠邮箱验证或管理员发号，不是改文案能解决的
        if (sysUserMapper.selectByUsername(username) != null) {
            throw new BusinessException(Constants.ErrorCode.USERNAME_TAKEN, USERNAME_TAKEN_MESSAGE);
        }

        // 昵称字符集由 DTO 的 @Pattern 挡住，长度得按码点自己数（@Size 数的是 UTF-16）
        String nickname = StringUtils.hasText(request.getNickname())
                ? request.getNickname().trim() : username;
        if (StringUtils.hasText(request.getNickname())) {
            int codePoints = nickname.codePointCount(0, nickname.length());
            if (codePoints < Constants.Nickname.MIN_CODE_POINTS
                    || codePoints > Constants.Nickname.MAX_CODE_POINTS) {
                throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                        "昵称长度必须是 " + Constants.Nickname.MIN_CODE_POINTS
                                + "-" + Constants.Nickname.MAX_CODE_POINTS + " 个字");
            }
        }
        // 默认昵称直接取用户名，可能超过 20 码点：那是系统给的，不算用户主动设置，
        // 不在这条规则里拦；用户想改的时候才会被 2-20 挡住

        SysUser user = SysUser.builder()
                .username(username)
                // 只存哈希，BCrypt 自带随机盐；日志和响应里都不出现明文
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .nickname(nickname)
                .status(Constants.UserStatus.ENABLED)
                .build();

        try {
            sysUserMapper.insert(user);
        } catch (DuplicateKeyException e) {
            // 两个请求同时通过上面的查询时，靠 uk_username 兜底
            log.warn("注册撞唯一索引: username={}", username);
            throw new BusinessException(Constants.ErrorCode.USERNAME_TAKEN, USERNAME_TAKEN_MESSAGE);
        }

        // 恢复码只在注册这一刻返回一次，库里只留哈希
        String recoveryCode = RecoveryCodeUtil.generate();
        sysUserMapper.updateRecoveryCodeHash(user.getId(), RecoveryCodeUtil.hash(recoveryCode));

        log.info("注册成功: userId={}, username={}", user.getId(), user.getUsername());
        return new RegisterSession(buildAuthSession(user), recoveryCode);
    }

    /**
     * 重新生成恢复码
     *
     * 只生成、不查询：能随时取回旧码等于把恢复码变成明文密码，
     * 一次会话劫持就能升级成永久后门。
     */
    @Override
    @Transactional
    public String regenerateRecoveryCode(Long userId, String password) {
        userPasswordVerifier.verify(userId, password);

        String recoveryCode = RecoveryCodeUtil.generate();
        sysUserMapper.updateRecoveryCodeHash(userId, RecoveryCodeUtil.hash(recoveryCode));
        log.info("重新生成恢复码: userId={}", userId);
        return recoveryCode;
    }

    /**
     * 用恢复码重置密码
     *
     * 顺序：限流 → 查用户 + 验码 → 验密码强度 → CAS 重置。密码太弱时直接返回，
     * 码不会被消耗，用户可以改个强密码再来。
     */
    @Override
    @Transactional
    public void resetPasswordByRecoveryCode(RecoveryResetRequest request, String clientIp) {
        String username = request.getUsername().trim();

        if (recoveryAttemptService.isBlocked(username, clientIp)) {
            log.warn("恢复码尝试次数过多: username={}", username);
            throw new BusinessException(Constants.ErrorCode.RECOVERY_RATE_LIMITED,
                    "尝试次数过多，请稍后再试");
        }

        SysUser user = sysUserMapper.selectByUsername(username);
        String stored = user == null ? null : user.getRecoveryCodeHash();
        boolean matched = stored != null && MessageDigest.isEqual(
                stored.getBytes(StandardCharsets.UTF_8),
                RecoveryCodeUtil.hash(request.getRecoveryCode()).getBytes(StandardCharsets.UTF_8));

        // 用户名不存在、没有恢复码、码不对，对外是同一句话：区分等于送枚举
        if (!matched) {
            recoveryAttemptService.recordFailure(username, clientIp);
            log.warn("恢复码校验失败: username={}", username);
            throw new BusinessException(Constants.ErrorCode.RECOVERY_CODE_INVALID,
                    "用户名或恢复码无效");
        }

        passwordPolicy.validate(request.getNewPassword());

        int rows = sysUserMapper.resetPasswordByRecoveryCode(user.getId(), stored,
                passwordEncoder.encode(request.getNewPassword()));
        if (rows != 1) {
            // 并发下同一张码已经被别人用掉：CAS 条件没命中
            recoveryAttemptService.recordFailure(username, clientIp);
            throw new BusinessException(Constants.ErrorCode.RECOVERY_CODE_INVALID,
                    "用户名或恢复码无效");
        }

        // token_version 只让 access token 失效，refresh 链要单独撤，否则旧设备还能续
        refreshTokenService.revokeAllForUser(user.getId());
        recoveryAttemptService.clear(username);
        log.info("恢复码重置密码成功: userId={}", user.getId());
    }

    /**
     * 用 refresh 原串换新 token
     *
     * 事务边界必须 noRollbackFor：rotate 检测到重放/家族到期时会先作废整条链再抛异常，
     * 外层默认回滚会把作废一起撤掉。
     */
    @Override
    @Transactional(noRollbackFor = RefreshTokenException.class)
    public AuthSession refresh(String rawRefreshToken) {
        RefreshTokenService.Rotation rotation = refreshTokenService.rotate(rawRefreshToken);
        return new AuthSession(buildLoginResponse(rotation.user()), rotation.rawToken());
    }

    @Override
    @Transactional(readOnly = true)
    public UserProfileResponse getProfile(Long userId) {
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) {
            // token 签名有效但用户已被删除：按未授权处理，不泄露"这个 ID 曾经存在"
            throw new BusinessException(Constants.ErrorCode.UNAUTHORIZED, "用户不存在或已被删除");
        }
        return UserProfileResponse.builder()
                .id(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .avatar(user.getAvatar())
                .role(user.getRole() == null ? Constants.UserRole.NORMAL : user.getRole())
                .mustChangePassword(Integer.valueOf(1).equals(user.getMustChangePassword()))
                .build();
    }

    /**
     * 编辑资料
     *
     * 缺省字段一律填原值再落库：这样只有一条 UPDATE，不会出现
     * "昵称存进去了、头像那半截失败了"的中间态。
     * 校验顺序按"先拒掉自相矛盾的请求，再验具体字段"，
     * 免得同时传错三样时只报一个不相干的错。
     */
    @Override
    @Transactional
    public UserProfileResponse updateProfile(Long userId, UpdateProfileRequest request) {
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(Constants.ErrorCode.UNAUTHORIZED, "用户不存在或已被删除");
        }

        String nickname = request.getNickname();
        String avatar = request.getAvatar();
        boolean clearAvatar = Boolean.TRUE.equals(request.getClearAvatar());

        // 1. 一个说换成哪个、一个说清空，同时出现分不清想干什么，两条都不执行
        if (clearAvatar && avatar != null) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "头像要么换成预设，要么清空，不能同时选");
        }

        // 2. clearAvatar=false 什么也不改，不算有效字段；全空就直说没有可改的内容
        boolean changeNickname = nickname != null;
        boolean changeAvatar = clearAvatar || avatar != null;
        if (!changeNickname && !changeAvatar) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "没有要修改的内容");
        }

        // 3. 昵称长度按码点算：@Pattern 只管字符集，不管几个字
        if (changeNickname) {
            int codePoints = nickname.codePointCount(0, nickname.length());
            if (codePoints < Constants.Nickname.MIN_CODE_POINTS
                    || codePoints > Constants.Nickname.MAX_CODE_POINTS) {
                throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                        "昵称长度必须是 " + Constants.Nickname.MIN_CODE_POINTS
                                + "-" + Constants.Nickname.MAX_CODE_POINTS + " 个字");
            }
        }

        // 4. 头像只认预设标识，前端认不出的字符串不放进去
        if (avatar != null && !Constants.UserAvatar.isValid(avatar)) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "头像不在可选范围内");
        }

        String finalNickname = changeNickname ? nickname : user.getNickname();
        String finalAvatar = clearAvatar ? null : (avatar != null ? avatar : user.getAvatar());

        int rows = sysUserMapper.updateProfile(userId, finalNickname, finalAvatar);
        if (rows != 1) {
            log.error("修改资料失败，影响行数异常: userId={}, rows={}", userId, rows);
            throw new BusinessException(Constants.ErrorCode.SYSTEM_ERROR, "修改资料失败");
        }

        log.info("修改资料成功: userId={}, nicknameChanged={}, avatar={}",
                userId, changeNickname, finalAvatar);

        return UserProfileResponse.builder()
                .id(user.getId())
                .username(user.getUsername())
                .nickname(finalNickname)
                .avatar(finalAvatar)
                .build();
    }

    @Override
    @Transactional
    public void logout(String jti, long ttlSeconds, String rawRefreshToken) {
        // 旧版本签发的 token 可能没有 jti；这类 token 只能等它自然过期。
        // 黑名单写失败不该让退出失败：access token 最迟 30 分钟后自然过期。
        if (jti != null && !jti.isBlank()) {
            try {
                tokenBlacklistService.revoke(jti, ttlSeconds);
            } catch (RuntimeException e) {
                // 不让退出失败，但这是安全降级：access token 无法立刻拉黑，
                // 只能等它自然过期（≤30 分钟）；refresh 链走 MySQL，下面照常撤销
                log.error("注销时写黑名单失败，access token 将在剩余寿命内继续有效: {}", e.getMessage());
            }
        }

        // 真正让"退出后七天内又回来"失效的是这一步
        refreshTokenService.revokeByRawToken(rawRefreshToken);
        log.info("用户注销成功: jti={}", jti);
    }

    /**
     * 修改密码
     *
     * 顺序很重要：先验旧密码，再判断新旧是否相同，最后才落库。
     * 落库和 token_version+1 在同一条 SQL 里，不会出现"密码改了但旧 token 还能用"的中间态。
     */
    @Override
    @Transactional
    public AuthSession changePassword(Long userId, ChangePasswordRequest request) {
        // 1. 旧密码不对就没必要往下走
        userPasswordVerifier.verify(userId, request.getOldPassword());

        // 2. 新旧一样等于没改，还白白把其他设备踢下线
        if (request.getOldPassword().equals(request.getNewPassword())) {
            throw new BusinessException(Constants.ErrorCode.PASSWORD_SAME, "新密码不能与旧密码相同");
        }
        passwordPolicy.validate(request.getNewPassword());

        // 3. 更新密码 + 版本号 +1
        int rows = sysUserMapper.updatePassword(userId, passwordEncoder.encode(request.getNewPassword()));
        if (rows != 1) {
            log.error("修改密码失败，影响行数异常: userId={}, rows={}", userId, rows);
            throw new BusinessException(Constants.ErrorCode.SYSTEM_ERROR, "修改密码失败");
        }

        // 4. 用新版本号重新签发，当前设备继续用，其他设备的旧 token 立刻失效
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(Constants.ErrorCode.UNAUTHORIZED, "用户不存在或已被删除");
        }

        // 其他设备的 refresh 全部作废，再给当前设备开一条新链
        refreshTokenService.revokeAllForUser(userId);

        log.info("修改密码成功: userId={}, newTokenVersion={}", userId, user.getTokenVersion());
        return buildAuthSession(user);
    }

    /**
     * 注销账号
     *
     * 不可逆：先删任务再删账号，两步在同一个事务里。
     * 任务表的 user_id 没有外键约束，不在应用层删就会留下永远查不到的孤儿数据。
     */
    @Override
    @Transactional
    public void deleteAccount(Long userId, String password, String username, String jti, long ttlSeconds) {
        // 1. 密码验证
        userPasswordVerifier.verify(userId, password);

        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(Constants.ErrorCode.UNAUTHORIZED, "用户不存在或已被删除");
        }

        // 2. 手打用户名必须完全一致，防的是"点错了但密码是对的"
        String typed = username == null ? "" : username.trim();
        if (!user.getUsername().equals(typed)) {
            log.warn("注销账号确认失败，用户名不匹配: userId={}", userId);
            throw new BusinessException(Constants.ErrorCode.ACCOUNT_CONFIRM_MISMATCH, "用户名不匹配，账号未注销");
        }

        // 3. 先清通知、任务和 refresh 记录，再删账号；几步同一个事务
        //    完成记录表没有外键，必须显式删，否则删完任务会留下孤儿行
        //    通知没有外键，理由一样；顺序照设计定的「通知 -> 任务 -> 账号」
        notificationService.deleteAllForUser(userId);
        taskCompletionMapper.deleteByUserId(userId);
        int deletedTasks = taskMapper.deleteByUserId(userId);
        refreshTokenService.deleteAllForUser(userId);
        int rows = sysUserMapper.deleteById(userId);
        if (rows != 1) {
            log.error("注销账号失败，影响行数异常: userId={}, rows={}", userId, rows);
            throw new BusinessException(Constants.ErrorCode.SYSTEM_ERROR, "注销账号失败");
        }

        // 4. 顺手拉黑当前 token。
        // 其实账号都没了，过滤器查不到用户也会拒绝；这一步是第二道保险。
        // Redis 挂了不该让注销失败，所以这里只记日志，不往外抛。
        if (jti != null && !jti.isBlank()) {
            try {
                tokenBlacklistService.revoke(jti, ttlSeconds);
            } catch (RuntimeException e) {
                log.warn("注销账号后写入黑名单失败，账号已删除不影响生效: {}", e.getMessage());
            }
        }

        log.info("账号已注销: userId={}, username={}, 删除任务数={}", userId, user.getUsername(), deletedTasks);
    }

    /**
     * 登录与注册共用的响应组装
     * 用户实体只在这里转成 DTO，passwordHash 不会离开 Service
     */
    private LoginResponse buildLoginResponse(SysUser user) {
        return LoginResponse.builder()
                .token(jwtUtil.generateToken(user))
                .tokenType("Bearer")
                .expiresIn(jwtUtil.getExpirationSeconds())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .role(user.getRole() == null ? Constants.UserRole.NORMAL : user.getRole())
                .mustChangePassword(Integer.valueOf(1).equals(user.getMustChangePassword()))
                .build();
    }

    /**
     * access token + 新开的 refresh 链
     *
     * 只有控制器知道哪一步该把 refresh 原串写进 Cookie，Service 这里只负责发。
     */
    private AuthSession buildAuthSession(SysUser user) {
        return new AuthSession(buildLoginResponse(user), refreshTokenService.issue(user.getId()));
    }
}
