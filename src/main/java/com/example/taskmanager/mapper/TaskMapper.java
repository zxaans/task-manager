package com.example.taskmanager.mapper;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.taskmanager.entity.Task;
import com.example.taskmanager.common.PageResult;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 任务数据访问接口
 * 
 * 由 @MapperScan 自动扫描注册，无需 @Mapper 注解
 * 
 * 设计原则：
 *   - 接口只定义方法签名，SQL 写在对应的 XML 文件中
 *   - 方法名语义化：select/insert/update/delete + 业务动作
 *   - 复杂查询使用 XML，简单增删改可用注解
 * 
 * 对应 XML 文件：src/main/resources/mapper/TaskMapper.xml
 */
public interface TaskMapper {

    /**
     * 插入任务
     * 使用 useGeneratedKeys 获取自增主键回填到实体对象
     * 
     * @param task 任务实体（包含 title、description、status、priority）
     * @return 影响行数
     */
    int insert(Task task);

    /**
     * 根据 ID 查询任务
     * 
     * @param id 任务ID
     * @return 任务实体，不存在返回 null
     */
    Task selectById(@Param("id") Long id);

    /**
     * 根据 ID 更新任务
     * 只更新非空字段（动态 SQL）
     * 
     * @param task 任务实体（必须包含 id）
     * @return 影响行数
     */
    int updateById(Task task);

    /**
     * 根据 ID 删除任务
     * 
     * @param id 任务ID
     * @return 影响行数
     */
    int deleteById(@Param("id") Long id);

    /**
     * 分页查询任务列表
     * 
     * @param page MyBatis-Plus 分页对象
     * @param status 状态筛选（可选，null 表示不筛选）
     * @return 任务列表（自动填充到 Page 对象中）
     */
    <T> IPage<Task> selectPage(IPage<Task> page, @Param("status") Integer status);

    /**
     * 查询总记录数（用于分页）
     * 
     * @param status 状态筛选（可选）
     * @return 总记录数
     */
    int selectCount(@Param("status") Integer status);

    /**
     * 根据状态统计数量
     * 用于仪表盘展示
     * 
     * @return 状态-数量映射
     */
    List<StatusCount> countByStatus();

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