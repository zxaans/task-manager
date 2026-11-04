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
}
