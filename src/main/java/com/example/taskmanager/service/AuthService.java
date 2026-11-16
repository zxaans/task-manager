package com.example.taskmanager.service;

import com.example.taskmanager.dto.AuthSession;
import com.example.taskmanager.dto.ChangePasswordRequest;
import com.example.taskmanager.dto.LoginRequest;
import com.example.taskmanager.dto.RecoveryResetRequest;
import com.example.taskmanager.dto.RegisterRequest;
import com.example.taskmanager.dto.RegisterSession;
import com.example.taskmanager.dto.UpdateProfileRequest;
import com.example.taskmanager.dto.UserProfileResponse;

/**
 * 认证服务接口
 *
 * 返回 AuthSession 而不是裸 LoginResponse：refresh 原串只给控制器写 Cookie 用，
 * 绝不能跟着 JSON 响应体出门。
 */
public interface AuthService {

    /**
     * 用户名密码登录
     *
     * @param request  登录请求（已通过 @Valid 校验）
     * @param clientIp 客户端 IP，用于按来源限流；取不到时传 null，只按用户名限流
     * @return access token 与展示信息，外加一枚新的 refresh 原串
     * @throws com.example.taskmanager.exception.BusinessException 用户名或密码错误、账号禁用
     */
    AuthSession login(LoginRequest request, String clientIp);

    /**
     * 注册并直接登录
     *
     * @param request 注册请求（已通过 @Valid 校验）
     * @return 会话 + 一次性恢复码（库里只存哈希）
     * @throws com.example.taskmanager.exception.BusinessException 用户名不可用
     */
    RegisterSession register(RegisterRequest request);

    /**
     * 重新生成恢复码
     *
     * 要验当前密码：这张码能重置密码，不能只凭一个登录态就发出去。
     * 只生成新码、旧码立刻作废，不提供任何读取已有码的路径。
     *
     * @param userId   当前登录用户ID
     * @param password 当前登录密码
     * @return 新的恢复码（只出现这一次）
     */
    String regenerateRecoveryCode(Long userId, String password);

    /**
     * 用恢复码重置密码
     *
     * 成功后：换密码、token_version + 1、清强制改密标记、作废恢复码、撤销全部 refresh 链。
     *
     * @param request  用户名 + 恢复码 + 新密码
     * @param clientIp 客户端 IP，用于按来源限流
     */
    void resetPasswordByRecoveryCode(RecoveryResetRequest request, String clientIp);

    /**
     * 用 refresh 原串换新的 access token
     *
     * @param rawRefreshToken Cookie 里的 refresh 原串，可为 null
     * @return 新 access token 和（轮换后的）refresh 原串
     * @throws com.example.taskmanager.exception.RefreshTokenException 票无效、过期、链作废或重放
     */
    AuthSession refresh(String rawRefreshToken);

    /**
     * 查询当前登录用户信息
     *
     * @param userId 当前登录用户ID
     * @return 用户资料（不含任何密码字段）
     */
    UserProfileResponse getProfile(Long userId);

    /**
     * 注销
     *
     * @param jti              access token 唯一编号，已过期或非法时为 null
     * @param ttlSeconds       黑名单保留时间，jti 为 null 时忽略
     * @param rawRefreshToken  Cookie 里的 refresh 原串，整条会话链会被作废
     */
    void logout(String jti, long ttlSeconds, String rawRefreshToken);

    /**
     * 修改密码
     *
     * 要先验旧密码：光有 token 不够，token 可能是被顺走的。
     * 改完 token_version +1，其他设备的 token 和 refresh 链全部失效；
     * 当前设备换一条新链，无缝续期。
     *
     * @param userId  当前登录用户ID
     * @param request 旧密码与新密码
     * @return 用新版本号重新签发的 token + 新 refresh 原串
     * @throws com.example.taskmanager.exception.BusinessException 旧密码错误、新旧密码相同
     */
    AuthSession changePassword(Long userId, ChangePasswordRequest request);

    /**
     * 编辑资料：昵称和预设头像
     *
     * 部分更新：传了才改，没传保持原样。clearAvatar 和 avatar 互斥，
     * 两个同时出现或者一个有效字段都没有都按参数错误拒掉。
     *
     * @param userId  当前登录用户ID
     * @param request 昵称、头像、是否清空头像
     * @return 改完之后的资料
     * @throws com.example.taskmanager.exception.BusinessException 昵称不合规、头像不在预设里、请求里没有可改的字段
     */
    UserProfileResponse updateProfile(Long userId, UpdateProfileRequest request);

    /**
     * 注销账号（不可逆）
     *
     * 一个事务里删掉该用户名下的全部任务、refresh 记录，再删账号；
     * 账号没了，残留 token 在过滤器里会因为查不到用户而被拒绝。
     *
     * @param userId    当前登录用户ID
     * @param password  登录密码
     * @param username  用户手动输入的用户名，必须与账号一致
     * @param jti       当前 token 编号，注销成功后顺手拉黑
     * @param ttlSeconds 当前 token 剩余寿命
     * @throws com.example.taskmanager.exception.BusinessException 密码错误、用户名不匹配
     */
    void deleteAccount(Long userId, String password, String username, String jti, long ttlSeconds);
}
