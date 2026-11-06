package com.example.taskmanager.mapper;

import com.example.taskmanager.entity.SysUser;
import org.apache.ibatis.annotations.Param;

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
     * 删除用户（注销账号）
     * 调用方负责先删掉该用户名下的任务，这里只管账号本身
     *
     * @param id 用户ID
     * @return 影响行数
     */
    int deleteById(@Param("id") Long id);
}
