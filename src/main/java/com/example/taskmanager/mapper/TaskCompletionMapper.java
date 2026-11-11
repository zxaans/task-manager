package com.example.taskmanager.mapper;

import com.example.taskmanager.entity.TaskCompletion;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/**
 * 周期任务完成记录访问接口
 * 对应 XML：src/main/resources/mapper/TaskCompletionMapper.xml
 */
public interface TaskCompletionMapper {

    /**
     * 盖一个窗口的章
     *
     * 用 ON DUPLICATE KEY UPDATE id = id 只吞唯一键冲突：同一窗口重复提交是幂等的，
     * 不能因为第二次提交就报错，也不能把第一次的时间覆盖掉。
     *
     * @param completion 完成记录（taskId、userId、periodStartDate、completedAt）
     * @return 影响行数（重复提交时为 0）
     */
    int insertIgnore(TaskCompletion completion);

    /**
     * 某个任务某个窗口有没有记录
     *
     * @param taskId         任务ID
     * @param periodStartDate 窗口起始日
     * @return 记录条数（0 或 1）
     */
    int countByTaskAndPeriod(@Param("taskId") Long taskId,
                             @Param("userId") Long userId,
                             @Param("periodStartDate") LocalDate periodStartDate);

    /**
     * 列表页批量查完成状态：一次 IN 查询解决整页，不在循环里查
     *
     * @param userId       当前用户
     * @param taskIds      本页循环任务的ID
     * @param periodStarts 本页出现过的窗口起始日（去重）
     * @return 命中的完成记录（只取 task_id 和 period_start_date）
     */
    List<TaskCompletion> selectCompletedInPeriods(@Param("userId") Long userId,
                                                  @Param("taskIds") List<Long> taskIds,
                                                  @Param("periodStarts") List<LocalDate> periodStarts);

    /**
     * 撤销某个窗口的完成记录
     *
     * @param userId          当前用户，防止越权删别人的记录
     * @param taskId          任务ID
     * @param periodStartDate 窗口起始日
     * @return 影响行数，0 行也算成功（本来就没有）
     */
    int deleteByTaskAndPeriod(@Param("userId") Long userId,
                              @Param("taskId") Long taskId,
                              @Param("periodStartDate") LocalDate periodStartDate);

    /**
     * 删掉某个任务的全部完成记录
     *
     * 这张表没有建外键（应用账号没有 REFERENCES 权限），
     * 所以删任务前必须先删这里，否则会留下永远查不到的孤儿行。
     *
     * @param taskId 任务ID
     * @param userId 当前登录用户ID
     * @return 删除行数
     */
    int deleteByTaskId(@Param("taskId") Long taskId, @Param("userId") Long userId);

    /**
     * 删掉某个用户的全部完成记录（注销账号时用）
     *
     * @param userId 用户ID
     * @return 删除行数
     */
    int deleteByUserId(@Param("userId") Long userId);
}
