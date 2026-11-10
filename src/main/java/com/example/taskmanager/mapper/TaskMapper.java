package com.example.taskmanager.mapper;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.taskmanager.entity.Task;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 任务数据访问接口
 *
 * 由 @MapperScan 自动扫描注册，无需 @Mapper 注解
 *
 * 设计原则：
 *   - 接口只定义方法签名，SQL 写在对应的 XML 文件中
 *   - 所有读写都必须带 userId，越权访问在 SQL 层就被挡掉
 *   - 复杂查询使用 XML，简单增删改可用注解
 *
 * 对应 XML 文件：src/main/resources/mapper/TaskMapper.xml
 */
public interface TaskMapper {

    /**
     * 插入任务
     * userId 由 Service 从当前登录身份写入 task.userId
     *
     * @param task 任务实体（包含 title、description、status、priority、userId）
     * @return 影响行数
     */
    int insert(Task task);

    /**
     * 根据 ID 与所属用户查询任务
     *
     * @param id     任务ID
     * @param userId 当前登录用户ID
     * @return 任务实体，不存在或不属于该用户返回 null
     */
    Task selectById(@Param("id") Long id, @Param("userId") Long userId);

    /**
     * 根据 ID 更新任务，只更新非空字段（动态 SQL）
     * WHERE 条件带 task.userId，只能改自己的任务
     *
     * @param task 任务实体（必须包含 id、userId）
     * @return 影响行数
     */
    int updateById(Task task);

    /**
     * 关闭循环：把周期两列一起置空
     *
     * 为什么不复用 updateById：动态 SQL 的门是"非空才更新"，
     * 表达不了"这一列改成 NULL"，关循环必须走专用语句。
     *
     * @param id     任务ID
     * @param userId 当前登录用户ID
     * @return 影响行数
     */
    int clearRepeat(@Param("id") Long id, @Param("userId") Long userId);

    /**
     * 根据 ID 与所属用户删除任务
     *
     * @param id     任务ID
     * @param userId 当前登录用户ID
     * @return 影响行数
     */
    int deleteById(@Param("id") Long id, @Param("userId") Long userId);

    /**
     * 删除某个用户名下的全部任务
     * 注销账号时用：账号都删了，任务没有归属，留着等于脏数据
     *
     * @param userId 用户ID
     * @return 删除行数
     */
    int deleteByUserId(@Param("userId") Long userId);

    /**
     * 分页查询当前用户的任务列表
     *
     * @param page   MyBatis-Plus 分页对象
     * @param userId 当前登录用户ID
     * @param status 状态筛选（可选，null 表示不筛选）
     * @return 任务列表（自动填充到 Page 对象中）
     */
    <T> IPage<Task> selectPage(IPage<Task> page, @Param("userId") Long userId, @Param("status") Integer status);

    /**
     * 查询当前用户的任务总数（用于分页）
     *
     * @param userId 当前登录用户ID
     * @param status 状态筛选（可选）
     * @return 总记录数
     */
    int selectCount(@Param("userId") Long userId, @Param("status") Integer status);

    /**
     * 按状态统计当前用户的任务数量
     *
     * @param userId 当前登录用户ID
     * @return 状态-数量映射
     */
    List<StatusCount> countByStatus(@Param("userId") Long userId);

    /**
     * 状态统计内部类
     * 用于接收分组统计结果
     */
    public static class StatusCount {
        private Integer status;
        private Long count;

        public Integer getStatus() { return status; }
        public void setStatus(Integer status) { this.status = status; }
        public Long getCount() { return count; }
        public void setCount(Long count) { this.count = count; }
    }
}
