package com.example.taskmanager.service;

import com.example.taskmanager.common.PageResult;
import com.example.taskmanager.dto.admin.AdminUserView;
import com.example.taskmanager.dto.admin.ResetPasswordResponse;
import com.example.taskmanager.dto.admin.ResetRecoveryCodeResponse;

/**
 * 管理后台的业务编排
 *
 * 权限判断不在这一层：由 AdminInterceptor 统一处理，Service 只做业务规则。
 * 但「不能对自己动手」这类业务规则必须在 Service 里，因为它是行为约束不是鉴权。
 */
public interface AdminService {

    /**
     * 分页查询用户
     *
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页条数
     * @param keyword  搜索词，匹配用户名或昵称，可为 null
     * @param status   状态过滤，可为 null
     * @return 带任务数的分页列表
     */
    PageResult<AdminUserView> pageUsers(int pageNum, int pageSize, String keyword, Integer status);

    /**
     * 管理员重置目标用户的密码：生成临时密码，并强制对方下次登录改掉
     *
     * @param operatorId 当前管理员
     * @param targetId   目标用户
     * @return 用户名 + 一次性临时密码
     * @throws com.example.taskmanager.exception.BusinessException 目标不存在、对自己操作
     */
    ResetPasswordResponse resetPassword(Long operatorId, Long targetId);

    /**
     * 管理员重置目标用户的恢复码
     *
     * 不能对自己操作：用户在自己资料页换码要验当前密码，后台这条如果放行，
     * 就等于留了一条绕过验密的道。要换自己的码走工作台的「重新生成恢复码」。
     *
     * @param operatorId 当前管理员
     * @param targetId   目标用户
     * @return 用户名 + 一次性新恢复码
     */
    ResetRecoveryCodeResponse resetRecoveryCode(Long operatorId, Long targetId);

    /**
     * 启用 / 禁用账号
     *
     * 不能禁用自己：唯一管理员把自己锁死，之后只能改库。
     *
     * @param operatorId 当前管理员
     * @param targetId   目标用户
     * @param status     0=禁用，1=启用
     */
    void updateStatus(Long operatorId, Long targetId, Integer status);
}
