package com.example.taskmanager.service.impl;

import com.example.taskmanager.common.PageResult;
import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.dto.admin.AdminUserView;
import com.example.taskmanager.dto.admin.ResetPasswordResponse;
import com.example.taskmanager.dto.admin.ResetRecoveryCodeResponse;
import com.example.taskmanager.entity.SysUser;
import com.example.taskmanager.exception.BusinessException;
import com.example.taskmanager.mapper.SysUserMapper;
import com.example.taskmanager.mapper.TaskMapper;
import com.example.taskmanager.service.AdminService;
import com.example.taskmanager.service.PasswordPolicy;
import com.example.taskmanager.service.RefreshTokenService;
import com.example.taskmanager.util.RecoveryCodeUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理后台实现
 *
 * 三条硬规则写在方法里，不靠调用方自觉：
 *   - 不能禁用自己（唯一管理员被锁死就只能改库）
 *   - 不能重置自己的密码（自己知道密码，走正常改密；真忘了用恢复码）
 *   - 重置恢复码允许对自己操作
 *
 * 敏感操作只打 operatorId / targetId / action，密码和恢复码一个字都不进日志。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminServiceImpl implements AdminService {

    /** 临时密码字符集：去掉 0/O/1/l/I，念给用户时不至于听错 */
    private static final String PASSWORD_LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz";
    private static final String PASSWORD_DIGITS = "23456789";
    private static final String PASSWORD_ALPHABET = PASSWORD_LETTERS + PASSWORD_DIGITS;
    private static final int TEMP_PASSWORD_LENGTH = 12;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final SysUserMapper sysUserMapper;
    private final TaskMapper taskMapper;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicy passwordPolicy;
    private final RefreshTokenService refreshTokenService;

    @Override
    @Transactional(readOnly = true)
    public PageResult<AdminUserView> pageUsers(int pageNum, int pageSize, String keyword, Integer status) {
        int safePageNum = Math.max(1, Math.min(pageNum, Constants.Page.MAX_PAGE_NUM));
        int safePageSize = Math.max(1, Math.min(pageSize, Constants.Page.MAX_PAGE_SIZE));
        String safeKeyword = StringUtils.hasText(keyword) ? keyword.trim() : null;
        if (safeKeyword != null && safeKeyword.length() > 50) {
            safeKeyword = safeKeyword.substring(0, 50);
        }

        long total = sysUserMapper.countUsers(safeKeyword, status);
        if (total == 0) {
            return PageResult.<AdminUserView>builder()
                    .list(Collections.emptyList())
                    .pageNum(safePageNum)
                    .pageSize(safePageSize)
                    .build()
                    .withTotal(0);
        }

        int offset = (safePageNum - 1) * safePageSize;
        List<SysUser> users = sysUserMapper.selectPage(safeKeyword, status, offset, safePageSize);

        Map<Long, Long> taskCounts = countTasks(users);
        List<AdminUserView> views = new ArrayList<>(users.size());
        for (SysUser user : users) {
            views.add(AdminUserView.builder()
                    .id(user.getId())
                    .username(user.getUsername())
                    .nickname(user.getNickname())
                    .role(user.getRole())
                    .status(user.getStatus())
                    .mustChangePassword(user.getMustChangePassword())
                    .taskCount(taskCounts.getOrDefault(user.getId(), 0L))
                    .createTime(user.getCreateTime())
                    .build());
        }

        return PageResult.<AdminUserView>builder()
                .list(views)
                .pageNum(safePageNum)
                .pageSize(safePageSize)
                .build()
                .withTotal(total);
    }

    @Override
    @Transactional
    public ResetPasswordResponse resetPassword(Long operatorId, Long targetId) {
        if (operatorId != null && operatorId.equals(targetId)) {
            throw new BusinessException(Constants.ErrorCode.ADMIN_SELF_ACTION,
                    "不能重置自己的密码，请走正常修改密码");
        }

        SysUser target = requireUser(targetId);
        String tempPassword = generateTempPassword();

        sysUserMapper.updatePasswordAndForceChange(target.getId(), passwordEncoder.encode(tempPassword));
        // token_version 只拦 access token，旧 refresh Cookie 还能续 30 天
        refreshTokenService.revokeAllForUser(target.getId());

        log.info("管理员操作: operatorId={}, targetId={}, action=RESET_PASSWORD", operatorId, target.getId());
        return new ResetPasswordResponse(target.getUsername(), tempPassword);
    }

    @Override
    @Transactional
    public ResetRecoveryCodeResponse resetRecoveryCode(Long operatorId, Long targetId) {
        // 跟重置密码同一条规则：不能对自己操作。
        // 用户在自己资料页换恢复码要验当前密码，管理员在后台给自己换却不验，
        // 就等于留了一条绕过验密的道。要换自己的码，回工作台走验密那条路。
        if (operatorId != null && operatorId.equals(targetId)) {
            throw new BusinessException(Constants.ErrorCode.ADMIN_SELF_ACTION,
                    "不能重置自己的恢复码，请到工作台「重新生成恢复码」验证密码后操作");
        }

        SysUser target = requireUser(targetId);

        String recoveryCode = RecoveryCodeUtil.generate();
        sysUserMapper.updateRecoveryCodeHash(target.getId(), RecoveryCodeUtil.hash(recoveryCode));

        log.info("管理员操作: operatorId={}, targetId={}, action=RESET_RECOVERY_CODE", operatorId, target.getId());
        return new ResetRecoveryCodeResponse(target.getUsername(), recoveryCode);
    }

    @Override
    @Transactional
    public void updateStatus(Long operatorId, Long targetId, Integer status) {
        if (status == null || (status != Constants.UserStatus.DISABLED
                && status != Constants.UserStatus.ENABLED)) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "状态只能是 0 或 1");
        }
        if (operatorId != null && operatorId.equals(targetId)) {
            throw new BusinessException(Constants.ErrorCode.ADMIN_SELF_ACTION,
                    "不能禁用自己，需要用到唯一管理员时只能改库");
        }

        SysUser target = requireUser(targetId);
        sysUserMapper.updateStatus(target.getId(), status);

        // 禁用时顺手撤掉 refresh 链：不撤的话对方手里那张 Cookie 还能续出新 token
        // （虽然每个请求都会被 status 拦掉，但语义上"禁用"应该是干净利落地断掉）。
        // 代价是重新启用后要重新登录——这正是想要的效果。
        if (status == Constants.UserStatus.DISABLED) {
            refreshTokenService.revokeAllForUser(target.getId());
        }

        log.info("管理员操作: operatorId={}, targetId={}, action=UPDATE_STATUS, status={}",
                operatorId, target.getId(), status);
    }

    /**
     * 目标用户不存在统一按「不存在」处理，不回「这个 id 是别人」
     */
    private SysUser requireUser(Long targetId) {
        SysUser user = targetId == null ? null : sysUserMapper.selectById(targetId);
        if (user == null) {
            throw new BusinessException(Constants.ErrorCode.USER_NOT_FOUND, "用户不存在");
        }
        return user;
    }

    /**
     * 批量取任务数；空列表直接返回空 Map（IN () 是语法错误），没出现的 id 由调用方补 0
     */
    private Map<Long, Long> countTasks(List<SysUser> users) {
        if (users.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> ids = new ArrayList<>(users.size());
        for (SysUser user : users) {
            ids.add(user.getId());
        }

        Map<Long, Long> result = new HashMap<>();
        for (Map<String, Object> row : taskMapper.countByUserIds(ids)) {
            Object userId = row.get("userId");
            Object taskCount = row.get("taskCount");
            if (userId instanceof Number && taskCount instanceof Number) {
                result.put(((Number) userId).longValue(), ((Number) taskCount).longValue());
            }
        }
        return result;
    }

    /**
     * 临时密码：先塞字母和数字，再补齐、洗牌，最后过一遍策略兜底
     *
     * 纯随机取 12 位大约有 16% 概率一个数字都没有，会被 PasswordPolicy 自己拒掉。
     */
    private String generateTempPassword() {
        for (int attempt = 0; attempt < 5; attempt++) {
            StringBuilder raw = new StringBuilder(TEMP_PASSWORD_LENGTH);
            raw.append(PASSWORD_LETTERS.charAt(RANDOM.nextInt(PASSWORD_LETTERS.length())));
            raw.append(PASSWORD_LETTERS.charAt(RANDOM.nextInt(PASSWORD_LETTERS.length())));
            raw.append(PASSWORD_DIGITS.charAt(RANDOM.nextInt(PASSWORD_DIGITS.length())));
            raw.append(PASSWORD_DIGITS.charAt(RANDOM.nextInt(PASSWORD_DIGITS.length())));
            while (raw.length() < TEMP_PASSWORD_LENGTH) {
                raw.append(PASSWORD_ALPHABET.charAt(RANDOM.nextInt(PASSWORD_ALPHABET.length())));
            }

            char[] chars = raw.toString().toCharArray();
            for (int i = chars.length - 1; i > 0; i--) {
                int j = RANDOM.nextInt(i + 1);
                char tmp = chars[i];
                chars[i] = chars[j];
                chars[j] = tmp;
            }

            String candidate = new String(chars);
            try {
                passwordPolicy.validate(candidate);
                return candidate;
            } catch (BusinessException ignored) {
                // 理论到不了这里（字母数字都塞了）；真撞上就重来一次
            }
        }
        throw new BusinessException(Constants.ErrorCode.SYSTEM_ERROR, "临时密码生成失败，请重试");
    }
}
