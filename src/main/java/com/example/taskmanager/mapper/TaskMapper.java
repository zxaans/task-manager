package com.example.taskmanager.mapper;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.taskmanager.entity.Task;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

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
     * 设置新提醒并清掉"已发"标记
     *
     * 改过提醒时间就等于重新开一张票：旧的那个 reminded_at 不再代表新时间。
     *
     * @param id       任务ID
     * @param userId   当前登录用户ID
     * @param remindAt 新的提醒时刻
     * @return 影响行数
     */
    int updateReminder(@Param("id") Long id,
                       @Param("userId") Long userId,
                       @Param("remindAt") java.time.LocalDateTime remindAt);

    /**
     * 清掉提醒时间，保留 reminded_at
     *
     * 一次性任务完成时用：提醒没了，但"曾经发过"这件事留着不影响什么。
     */
    int clearRemindAt(@Param("id") Long id, @Param("userId") Long userId);

    /**
     * 两列一起清：用户主动清空提醒、任务转成循环
     */
    int clearReminderAll(@Param("id") Long id, @Param("userId") Long userId);

    /** 设置循环任务提前提醒 */
    int updateRemindBefore(@Param("id") Long id,
                           @Param("userId") Long userId,
                           @Param("minutes") Integer minutes);

    /** 清掉循环任务提前提醒（转一次性、用户主动清空） */
    int clearRemindBefore(@Param("id") Long id, @Param("userId") Long userId);

    /**
     * 扫描：所有设置了提前提醒的循环任务
     *
     * 窗口是滚动的，提醒点必须现算，所以整批捞出来在 Java 里判断。
     */
    java.util.List<Task> selectRepeatReminders();

    /**
     * 扫描：超过 24 小时还没发出的陈旧提醒
     *
     * 只取作废需要的最小列，别把整行读出来。
     */
    java.util.List<Task> selectExpiredReminders(@Param("cutoff") java.time.LocalDateTime cutoff,
                                                @Param("limit") int limit);

    /**
     * 扫描：到点该发的提醒
     */
    java.util.List<Task> selectDueReminders(@Param("now") java.time.LocalDateTime now,
                                            @Param("limit") int limit);

    /**
     * 占位作废：把 remind_at 清掉
     *
     * 条件带 remindAt 防止批处理间隙用户改了时间；带 reminded_at IS NULL 与
     * status / repeat 条件防止期间被完成或转成循环。影响 0 行说明这条已经不该处理。
     */
    int claimExpired(@Param("id") Long id, @Param("remindAt") java.time.LocalDateTime remindAt);

    /**
     * 占位发行：把 reminded_at 打上
     *
     * 与 claimExpired 共用同一组条件，0 行就跳过。
     */
    int claimDue(@Param("id") Long id,
                 @Param("remindAt") java.time.LocalDateTime remindAt,
                 @Param("now") java.time.LocalDateTime now);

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
     * @param page         MyBatis-Plus 分页对象
     * @param userId       当前登录用户ID
     * @param status       状态筛选（可选，null 表示不筛选）
     * @param completedIds 本期已完成的循环任务 id；分桶用，null 或空表示没有
     * @return 任务列表（自动填充到 Page 对象中）
     */
    <T> IPage<Task> selectPage(IPage<Task> page,
                               @Param("userId") Long userId,
                               @Param("status") Integer status,
                               @Param("completedIds") java.util.List<Long> completedIds);

    /**
     * 查当前用户所有循环任务（id、状态、锚点、区间）
     *
     * 分桶与统计都要现算窗口，所以把整批捞出来在 Java 里算，不在 SQL 里复写 PeriodCalculator。
     */
    java.util.List<Task> selectRepeatTasks(@Param("userId") Long userId);

    /**
     * 查询当前用户的任务总数（用于分页）
     *
     * @param userId 当前登录用户ID
     * @param status 状态筛选（可选）
     * @return 总记录数
     */
    int selectCount(@Param("userId") Long userId, @Param("status") Integer status);

    /**
     * 按状态统计当前用户的一次性任务数量
     *
     * 循环任务的 status 不代表完成（本期完成靠 task_completion），
     * 所以统计卡的一次性部分单独走这条，不和循环混在一起。
     */
    List<StatusCount> countOneOffByStatus(@Param("userId") Long userId);

    /**
     * 管理后台：批量统计多个用户的任务数量
     *
     * 一次 SQL 拿完，不在列表里逐行查（N+1）。
     * 调用方负责：空集合直接跳过（IN () 是语法错误）、没出现在结果里的 id 补 0。
     *
     * @param userIds 用户ID集合，调用方保证非空
     * @return 每行 { userId, taskCount }
     */
    List<Map<String, Object>> countByUserIds(@Param("userIds") List<Long> userIds);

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
