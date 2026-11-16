package com.example.taskmanager.mapper;

import com.example.taskmanager.entity.SysUser;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 用户数据访问接口
 *
 * 由 MyBatisPlusConfig 的 @MapperScan 统一注册。
 * 对应 XML：src/main/resources/mapper/SysUserMapper.xml
 */
public interface SysUserMapper {

    /**
     * 新增用户
     * 使用自增主键回填实体 id；username 唯一约束在数据库层兜底并发注册
     *
     * @param user 用户实体（username、passwordHash、nickname、status）
     * @return 影响行数
     */
    int insert(SysUser user);

    /**
     * 按登录名精确查询用户
     * 走 uk_username 唯一索引，登录链路的唯一查询
     *
     * @param username 登录名
     * @return 用户实体，不存在返回 null
     */
    SysUser selectByUsername(@Param("username") String username);

    /**
     * 按用户 ID 查询
     * /auth/me 用，只取资料，不参与登录校验
     *
     * @param id 用户ID
     * @return 用户实体，不存在返回 null
     */
    SysUser selectById(@Param("id") Long id);

    /**
     * 改密码：同时把 token_version + 1
     *
     * 两件事必须写在同一条 SQL 里：分开写万一中间挂了，
     * 会出现"密码变了但旧 token 还能用"的窗口。
     *
     * @param id           用户ID
     * @param passwordHash 新的 BCrypt 哈希（明文不进这一层）
     * @return 影响行数
     */
    int updatePassword(@Param("id") Long id, @Param("passwordHash") String passwordHash);

    /**
     * 改资料：昵称和头像一起写
     *
     * 缺省的字段由 Service 填成原值再传进来，SQL 只认最终结果，
     * 省掉「哪些列要更新」那一堆动态标签；这行数据也就一个用户自己改。
     *
     * @param id       用户ID
     * @param nickname 最终昵称
     * @param avatar   最终头像标识，null 表示用昵称首字
     * @return 影响行数
     */
    int updateProfile(@Param("id") Long id,
                      @Param("nickname") String nickname,
                      @Param("avatar") String avatar);

    /**
     * 写入新的恢复码哈希（旧码直接被覆盖）
     * 注册、资料页重新生成、管理员重置三处共用
     *
     * @param id   用户ID
     * @param hash 恢复码的 SHA-256 十六进制
     * @return 影响行数
     */
    int updateRecoveryCodeHash(@Param("id") Long id, @Param("hash") String hash);

    /**
     * 用恢复码重置密码：CAS，码对得上且还没用过才生效
     *
     * 同时把 recovery_code_hash 置 NULL：恢复码是明文展示过的东西，
     * 用一次就必须作废，否则泄露的码能无限重放。
     *
     * @param id           用户ID
     * @param hash         旧码哈希，作为 CAS 条件
     * @param passwordHash 新密码的 BCrypt 哈希
     * @return 影响行数；0 表示码已经被别人用掉或对不上
     */
    int resetPasswordByRecoveryCode(@Param("id") Long id,
                                    @Param("hash") String hash,
                                    @Param("passwordHash") String passwordHash);

    /**
     * 改角色：管理员引导用
     * 只提升不收回——变量清空不会把权限降回去，收回权限要改库
     *
     * @param id   用户ID
     * @param role 角色值，见 Constants.UserRole
     * @return 影响行数
     */
    int updateRole(@Param("id") Long id, @Param("role") Integer role);

    /**
     * 更新账号状态（管理后台启用/禁用）
     *
     * @param id     用户ID
     * @param status 0=禁用，1=启用
     * @return 影响行数
     */
    int updateStatus(@Param("id") Long id, @Param("status") Integer status);

    /**
     * 管理后台分页查用户
     *
     * keyword 同时匹配 username / nickname；status 为 null 表示不过滤。
     * 只查展示需要的列，password_hash 和 recovery_code_hash 不在 SQL 里出现。
     *
     * @param keyword 搜索词，可为 null
     * @param status  状态过滤，可为 null
     * @param offset  偏移量
     * @param limit   每页条数
     * @return 当前页用户
     */
    List<SysUser> selectPage(@Param("keyword") String keyword,
                             @Param("status") Integer status,
                             @Param("offset") int offset,
                             @Param("limit") int limit);

    /**
     * 管理后台分页总数，条件与 selectPage 一致
     */
    long countUsers(@Param("keyword") String keyword, @Param("status") Integer status);

    /**
     * 管理员重置密码：新哈希 + 强制改密标记 + 版本 +1，一条 SQL 写完
     *
     * 不能复用 updatePassword：那条会把 must_change_password 清成 0，
     * 刚设的强制改密立刻失效。
     *
     * @param id           用户ID
     * @param passwordHash 临时密码的 BCrypt 哈希
     * @return 影响行数
     */
    int updatePasswordAndForceChange(@Param("id") Long id, @Param("passwordHash") String passwordHash);

    /**
     * 删除用户（注销账号）
     * 调用方负责先删掉该用户名下的任务，这里只管账号本身
     *
     * @param id 用户ID
     * @return 影响行数
     */
    int deleteById(@Param("id") Long id);
}
