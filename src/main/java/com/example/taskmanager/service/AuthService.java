package com.example.taskmanager.service;

import com.example.taskmanager.dto.ChangePasswordRequest;
import com.example.taskmanager.dto.LoginRequest;
import com.example.taskmanager.dto.LoginResponse;
import com.example.taskmanager.dto.RegisterRequest;
import com.example.taskmanager.dto.UserProfileResponse;

/**
 * 认证服务接口
 */
public interface AuthService {

    /**
     * 用户名密码登录
     *
     * @param request 登录请求（已通过 @Valid 校验）
     * @return token 与展示信息
     * @throws com.example.taskmanager.exception.BusinessException 用户名或密码错误、账号禁用
     */
    LoginResponse login(LoginRequest request);

    /**
     * 注册并直接登录
     *
     * @param request 注册请求（已通过 @Valid 校验）
     * @return token 与展示信息
     * @throws com.example.taskmanager.exception.BusinessException 用户名已被占用
     */
    LoginResponse register(RegisterRequest request);

    /**
     * 查询当前登录用户信息
     *
     * @param userId 当前登录用户ID
     * @return 用户资料（不含任何密码字段）
     */
    UserProfileResponse getProfile(Long userId);

    /**
     * 注销 token
     *
     * @param jti        token 唯一编号
     * @param ttlSeconds token 剩余寿命
     */
    void logout(String jti, long ttlSeconds);

    /**
     * 修改密码
     *
     * 要先验旧密码：光有 token 不够，token 可能是被顺走的。
     * 改完 token_version +1，除当前这一次以外，其他设备上的 token 全部失效。
     *
     * @param userId  当前登录用户ID
     * @param request 旧密码与新密码
     * @return 用新版本号重新签发的 token，当前设备无缝续期
     * @throws com.example.taskmanager.exception.BusinessException 旧密码错误、新旧密码相同
     */
    LoginResponse changePassword(Long userId, ChangePasswordRequest request);

    /**
     * 注销账号（不可逆）
     *
     * 一个事务里删掉该用户名下的全部任务再删账号；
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
