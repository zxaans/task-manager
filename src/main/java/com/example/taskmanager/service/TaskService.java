package com.example.taskmanager.service;

import com.example.taskmanager.common.PageResult;
import com.example.taskmanager.dto.PeriodPreview;
import com.example.taskmanager.dto.TaskStatistics;
import com.example.taskmanager.dto.TaskView;
import com.example.taskmanager.entity.Task;
import com.example.taskmanager.mapper.TaskMapper;

import java.time.LocalDate;
import java.util.List;

/**
 * 任务服务接口
 *
 * 业务规则概览：
 *   1. 任务创建：状态默认待办(0)，优先级默认中(1)；可带周期参数（锚点 + 区间天数）
 *   2. 状态流转：待办(0)→进行中(1)→已完成(2)，不可逆向跳跃；循环任务永不写 2
 *   3. 完成：一次性任务置 2；循环任务只往 task_completion 盖当前窗口的章
 *   4. 删除：任何状态都能删；高优先级任务要再校验一次登录密码；高降级同锁
 *   5. 分页：默认每页10条，最大100条；循环任务的窗口与完成状态随列表一次带出
 *
 * 出参统一是 TaskView（实体字段 + 5 个派生字段），不让前端自己算窗口。
 */
public interface TaskService {

    /**
     * 创建任务
     *
     * @param userId 当前登录用户ID
     * @param task   任务实体（需包含 title，可选 description、priority、周期参数）
     * @return 创建后的任务
     * @throws com.example.taskmanager.exception.BusinessException 标题为空、状态非法、周期参数不配套等
     */
    TaskView create(Long userId, Task task);

    /**
     * 根据 ID 查询当前用户的任务
     *
     * @param userId 当前登录用户ID
     * @param id     任务ID
     * @return 任务详情（带周期派生字段）
     * @throws com.example.taskmanager.exception.BusinessException 任务不存在或不属于当前用户
     */
    TaskView getById(Long userId, Long id);

    /**
     * 更新当前用户的任务
     *
     * @param userId        当前登录用户ID
     * @param task          任务实体（必须包含 id，其他字段选填）
     * @param password      登录密码；仅当把高优先级降成低/中时校验
     * @param clearRepeat   是否关闭循环；true 时周期两列一起置空
     * @param clearRemindAt 是否清空提醒；true 时 remind_at / reminded_at 一起置空
     * @param clearRemindBefore 是否清空循环提前提醒；true 时 remind_before_minutes 置空
     * @return 更新后的任务
     * @throws com.example.taskmanager.exception.BusinessException 任务不存在、状态非法、周期参数不配套、提醒与周期/状态冲突、降级未带密码等
     */
    TaskView update(Long userId, Task task, String password, boolean clearRepeat,
                    boolean clearRemindAt, boolean clearRemindBefore);

    /**
     * 删除当前用户的任务
     *
     * @param userId   当前登录用户ID
     * @param id       任务ID
     * @param password 登录密码；只有删除高优先级任务时才校验，低/中可为 null
     * @throws com.example.taskmanager.exception.BusinessException 任务不存在、高优先级任务未带密码或密码不正确
     */
    void delete(Long userId, Long id, String password);

    /**
     * 分页查询当前用户的任务列表
     *
     * @param userId   当前登录用户ID
     * @param pageNum  页码（从1开始，默认1）
     * @param pageSize 每页条数（默认10，最大100）
     * @param status   状态筛选（可选，null表示查询所有）
     * @return 分页结果对象
     */
    PageResult<TaskView> list(Long userId, int pageNum, int pageSize, Integer status);

    /**
     * 更新当前用户的任务状态
     *
     * 循环任务传 2 会走"本期完成"逻辑，不会把 status 写成 2。
     *
     * @param userId    当前登录用户ID
     * @param id        任务ID
     * @param newStatus 新状态（0=待办, 1=进行中, 2=已完成/本期完成）
     * @return 更新后的任务
     * @throws com.example.taskmanager.exception.BusinessException 任务不存在、状态非法、状态流转非法、周期未开始
     */
    TaskView updateStatus(Long userId, Long id, Integer newStatus);

    /**
     * 撤销循环任务某个窗口的完成记录
     *
     * @param userId          当前登录用户ID
     * @param id              任务ID
     * @param periodStartDate 要撤销的窗口起点；null 表示当前窗口
     * @throws com.example.taskmanager.exception.BusinessException 不是循环任务、周期未开始、日期不在窗口网格上
     */
    void undoCompletion(Long userId, Long id, LocalDate periodStartDate);

    /**
     * 周期试算：只读，不查库
     *
     * @param anchor       锚点
     * @param intervalDays 区间天数
     * @return 当前窗口与下次重置时间
     * @throws com.example.taskmanager.exception.BusinessException 参数越界
     */
    PeriodPreview previewPeriod(LocalDate anchor, int intervalDays);

    /**
     * 获取当前用户的任务统计
     *
     * 口径与列表分桶一致：一次性已完成 + 循环本期已完成都算「已完成」。
     *
     * @param userId 当前登录用户ID
     * @return 统计数字、扇形图分段数据和跨零点心跳
     */
    TaskStatistics getStatusStatistics(Long userId);
}
