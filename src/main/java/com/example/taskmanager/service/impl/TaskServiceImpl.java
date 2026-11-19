package com.example.taskmanager.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.taskmanager.common.PageResult;
import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.dto.PeriodPreview;
import com.example.taskmanager.dto.TaskStatistics;
import com.example.taskmanager.dto.TaskView;
import com.example.taskmanager.entity.Task;
import com.example.taskmanager.entity.TaskCompletion;
import com.example.taskmanager.exception.BusinessException;
import com.example.taskmanager.mapper.TaskCompletionMapper;
import com.example.taskmanager.mapper.TaskMapper;
import com.example.taskmanager.service.TaskService;
import com.example.taskmanager.service.UserPasswordVerifier;
import com.example.taskmanager.service.NotificationService;
import com.example.taskmanager.util.PeriodCalculator;
import com.example.taskmanager.util.ReminderRules;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 任务业务服务实现类
 * 
 * @Service 标注为 Spring 服务组件，自动注册为 Bean
 * @RequiredArgsConstructor 自动生成 final 字段的构造器注入（替代 @Autowired）
 * @Slf4j 自动生成 log 变量
 * @Transactional 类级别事务：所有 public 方法自动开启事务
 *   - 读操作建议加 @Transactional(readOnly = true) 优化性能
 *   - 写操作默认 rollbackFor = Exception.class
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
public class TaskServiceImpl implements TaskService {

    // 依赖注入：Mapper 接口，Spring 自动注入代理对象
    private final TaskMapper taskMapper;

    // 循环任务的完成记录：一个任务每个窗口最多一条
    private final TaskCompletionMapper taskCompletionMapper;

    // 删除已完成任务时要再验一次登录密码
    private final UserPasswordVerifier userPasswordVerifier;

    // 改提醒时间/清空提醒时，要顺手删掉该任务未读的旧通知
    private final NotificationService notificationService;

    // 提醒时间的"必须晚于当前"按统一时钟判，和扫描任务同一个口径
    private final java.time.Clock clock;

    /**
     * 创建任务
     * 
     * 业务规则：
     *   1. 当前用户必须有效
     *   2. 标题不能为空
     *   3. 状态默认待办(0)
     *   4. 优先级默认中(1)
     *   5. 创建时间、更新时间由数据库自动填充
     * 
     * @param userId 当前登录用户ID
     * @param task 前端传入的任务对象
     * @return 创建后的任务（含自增 ID、时间戳）
     */
    @Override
    public TaskView create(Long userId, Task task) {
        // 1. 参数校验
        validateUserId(userId);
        validateTaskForCreate(task);
        validateRepeatForCreate(task);
        validateRemindForCreate(task);

        // 2. 强制归属当前用户：请求体里传的 userId 一律忽略，防止替别人建任务
        task.setUserId(userId);

        // 3. 设置默认值
        // 新任务一律从待办开始，客户端传 status 也不认：
        // 否则可以直接建一条已完成任务，绕过 待办 -> 进行中 -> 已完成的流转规则
        task.setStatus(Constants.TaskStatus.TODO);
        if (task.getPriority() == null) {
            task.setPriority(1);  // 默认中优先级
        }

        // 4. 执行插入（MyBatis 会将自增 ID 回填到 task 对象）
        int rows = taskMapper.insert(task);
        if (rows != 1) {
            log.error("创建任务失败，影响行数: {}", rows);
            throw new BusinessException(Constants.ErrorCode.SYSTEM_ERROR, "创建任务失败");
        }

        // 5. 查询完整信息返回（包含数据库生成的 create_time、update_time）
        Task created = taskMapper.selectById(task.getId(), userId);
        log.info("创建任务成功: id={}, userId={}, title={}, 周期={}天",
                created.getId(), userId, created.getTitle(), created.getRepeatIntervalDays());
        return viewOf(created, PeriodCalculator.today());
    }

    /**
     * 根据 ID 查询当前用户的任务
     * 
     * @param userId 当前登录用户ID
     * @param id 任务ID
     * @return 任务实体
     * @throws BusinessException 任务不存在或不属于当前用户
     */
    @Override
    @Transactional(readOnly = true)  // 只读事务，优化数据库性能
    public TaskView getById(Long userId, Long id) {
        Task task = requireOwnedTask(userId, id);
        log.debug("查询任务成功: id={}, userId={}", id, userId);
        return viewOf(task, PeriodCalculator.today());
    }

    /**
     * 取任务并确认归属当前用户
     *
     * 所有写操作都先过这里：查不到就按"不存在"处理，
     * 不区分"没这个 ID"和"是别人的任务"，免得泄露别人有什么。
     */
    private Task requireOwnedTask(Long userId, Long id) {
        validateUserId(userId);
        if (id == null || id <= 0) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务ID不能为空");
        }
        Task task = taskMapper.selectById(id, userId);
        if (task == null) {
            log.warn("任务不存在或无权访问: id={}, userId={}", id, userId);
            throw new BusinessException(Constants.ErrorCode.TASK_NOT_FOUND, "任务不存在: " + id);
        }
        return task;
    }

    /**
     * 更新当前用户的任务
     * 
     * 业务规则：
     *   1. 任务必须存在且属于当前用户
     *   2. 状态若变更，需校验状态流转合法性；编辑接口不接受"已完成"，那要走完成接口
     *   3. 仅更新非空字段（动态 SQL）；关闭循环走专用 SQL
     *   4. 高优先级降级要验登录密码：解除一道保护，本身得确认
     *   5. 周期参数必须成对出现，且和 clearRepeat 互斥
     * 
     * @param userId 当前登录用户ID
     * @param task 任务实体（必须包含 id）
     * @param password 登录密码，仅在高优先级降级时读取
     * @param clearRepeat 是否关闭循环
     * @return 更新后的任务
     */
    @Override
    public TaskView update(Long userId, Task task, String password, boolean clearRepeat,
                           boolean clearRemindAt, boolean clearRemindBefore) {
        validateUpdateInput(userId, task);
        Task exist = requireOwnedTask(userId, task.getId());
        boolean hasInterval = checkRepeatParams(task, clearRepeat);
        checkRemindMutual(task, clearRemindAt, clearRemindBefore);
        checkDowngradePassword(userId, password, task, exist);
        checkStatusEdit(task, exist);
        FinalState state = computeFinalState(task, exist, hasInterval, clearRepeat);
        checkRemindFinal(task, exist, state, hasInterval, clearRemindAt, clearRemindBefore);

        persistUpdate(task, userId, clearRepeat, clearRemindAt, clearRemindBefore, hasInterval, state.remindChanged());

        Task updated = taskMapper.selectById(task.getId(), userId);
        log.info("更新任务成功: id={}, userId={}, 周期={}天, 关闭循环={}, 清空提醒={}",
                task.getId(), userId, updated.getRepeatIntervalDays(), clearRepeat, clearRemindAt);
        return viewOf(updated, PeriodCalculator.today());
    }

    /**
     * 编辑请求的入参校验：Controller 的 DTO 注解已经挡过一层，
     * 这里兜底 Service 被直接调用、或者以后换掉 Controller 的情况。
     */
    private void validateUpdateInput(Long userId, Task task) {
        validateUserId(userId);
        if (task == null || task.getId() == null) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务ID不能为空");
        }
        validateTaskForUpdate(task);
    }

    /**
     * 周期参数：成对出现，且和「关闭循环」互斥。
     *
     * @return 本次请求是否在设置循环
     */
    private boolean checkRepeatParams(Task task, boolean clearRepeat) {
        boolean hasInterval = task.getRepeatIntervalDays() != null;
        boolean hasAnchor = task.getRepeatAnchorDate() != null;
        if (hasInterval != hasAnchor) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "周期起始日和区间天数必须一起给");
        }
        if (clearRepeat && hasInterval) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "关闭循环和设置周期不能同时提交");
        }
        if (hasInterval) {
            validateRepeatValues(task.getRepeatIntervalDays(), task.getRepeatAnchorDate());
        }
        return hasInterval;
    }

    /**
     * 提醒参数自身互斥：一个说设、一个说清，分不清想干什么。
     */
    private void checkRemindMutual(Task task, boolean clearRemindAt, boolean clearRemindBefore) {
        ReminderRules.checkFieldsExclusive(task.getRemindAt(), task.getRemindBeforeMinutes());
        if (clearRemindAt && task.getRemindAt() != null) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "清空提醒和设置提醒不能同时提交");
        }
        if (clearRemindBefore && task.getRemindBeforeMinutes() != null) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "清空提前提醒和设置提前提醒不能同时提交");
        }
    }

    /**
     * 高优先级降成低/中要验密码，跟删除高优先级任务是同一把锁。
     * 往上升、低中互改、不动优先级（null）都不需要。
     */
    private void checkDowngradePassword(Long userId, String password, Task task, Task exist) {
        if (task.getPriority() != null
                && task.getPriority() != Constants.TaskPriority.HIGH
                && Integer.valueOf(Constants.TaskPriority.HIGH).equals(exist.getPriority())) {
            userPasswordVerifier.verify(userId, password);
        }
    }

    /**
     * 状态编辑：编辑是改属性，完成是业务动作。
     * 混在一起会让「改个标题」产生写完成记录的副作用。
     */
    private void checkStatusEdit(Task task, Task exist) {
        if (task.getStatus() != null && task.getStatus() == Constants.TaskStatus.DONE) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "编辑不能直接把任务改成已完成，请用完成操作");
        }
        if (task.getStatus() != null && !task.getStatus().equals(exist.getStatus())) {
            validateStatusTransition(exist.getStatus(), task.getStatus());
        }
    }

    /**
     * 算最终态：本次请求应用完之后，这个任务到底是循环还是一次性、是不是已完成。
     *
     * 互斥校验一律按最终态判，不按请求前的旧态，否则会静默吞掉用户输入。
     */
    private FinalState computeFinalState(Task task, Task exist, boolean hasInterval, boolean clearRepeat) {
        boolean finalRepeat = hasInterval
                || (exist.getRepeatIntervalDays() != null && !clearRepeat);
        int finalIntervalDays = hasInterval
                ? task.getRepeatIntervalDays()
                : (finalRepeat ? exist.getRepeatIntervalDays() : 0);
        Integer finalStatus = task.getStatus();
        if (hasInterval && Integer.valueOf(Constants.TaskStatus.DONE).equals(exist.getStatus())) {
            finalStatus = Constants.TaskStatus.TODO;
            // 循环任务的状态只存 0/1：重开循环时把已完成拉回待办，
            // 写在这里而不是主流程里，保证校验用的最终态和落库写进去的是同一个
            task.setStatus(Constants.TaskStatus.TODO);
        }
        if (finalStatus == null) {
            finalStatus = exist.getStatus();
        }
        boolean remindChanged = !sameInstant(task.getRemindAt(), exist.getRemindAt());
        return new FinalState(finalRepeat, finalIntervalDays, finalStatus, remindChanged);
    }

    /**
     * 提醒按最终态校验：循环任务用提前量、一次性用绝对时间，已完成的不设提醒。
     */
    private void checkRemindFinal(Task task, Task exist, FinalState state, boolean hasInterval,
                                  boolean clearRemindAt, boolean clearRemindBefore) {
        if (!clearRemindAt && task.getRemindAt() != null) {
            ReminderRules.checkAbsoluteTarget(state.repeat(), state.done());
            // 只有时间真的变了才要求晚于当前时刻：与旧值相同就原样保留，
            // 否则改个标题也会被过期的回显值卡死
            if (state.remindChanged()) {
                ReminderRules.checkAbsoluteTime(task.getRemindAt(), LocalDateTime.now(clock));
            }
        }

        if (!clearRemindBefore && task.getRemindBeforeMinutes() != null) {
            ReminderRules.checkBeforeTarget(state.repeat());
            ReminderRules.checkBeforeRange(task.getRemindBeforeMinutes(), state.intervalDays());
        }
        // 改区间让存量提前量越界：没传新值也要拒，静默夹取等于替用户改设置
        if (hasInterval && !clearRemindBefore && task.getRemindBeforeMinutes() == null
                && exist.getRemindBeforeMinutes() != null
                && exist.getRemindBeforeMinutes() > state.intervalDays() * Constants.Reminder.MINUTES_PER_DAY) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "提前提醒时间超过新的周期长度，请先调整");
        }
    }

    /**
     * 落库：先更新任务行（拿行锁），再动通知。
     * 顺序反了会看不见扫描事务未提交的新通知。
     */
    private void persistUpdate(Task task, Long userId, boolean clearRepeat,
                               boolean clearRemindAt, boolean clearRemindBefore, boolean hasInterval,
                               boolean remindChanged) {
        task.setUserId(userId);
        int rows = taskMapper.updateById(task);
        if (rows != 1) {
            log.error("更新任务失败: id={}, userId={}, 影响行数={}", task.getId(), userId, rows);
            throw new BusinessException(Constants.ErrorCode.SYSTEM_ERROR, "更新任务失败");
        }

        // 关循环：动态 SQL 表达不了「置 NULL」，单独一条语句
        if (clearRepeat) {
            int cleared = taskMapper.clearRepeat(task.getId(), userId);
            if (cleared != 1) {
                log.error("关闭循环失败: id={}, userId={}, 影响行数={}", task.getId(), userId, cleared);
                throw new BusinessException(Constants.ErrorCode.SYSTEM_ERROR, "关闭循环失败");
            }
        }

        // 提醒落库
        if (hasInterval || clearRemindAt) {
            // 转循环、用户主动清空：两列一起清，旧提醒作废
            taskMapper.clearReminderAll(task.getId(), userId);
            notificationService.deleteUnreadForTask(userId, task.getId());
        } else if (task.getRemindAt() != null && remindChanged) {
            // 改时间：重新开一张票，旧未读通知一并删掉
            taskMapper.updateReminder(task.getId(), userId, task.getRemindAt());
            notificationService.deleteUnreadForTask(userId, task.getId());
        }
        // 时间没变：不动，也不删通知

        // 循环提前提醒落库
        if (clearRepeat || clearRemindBefore) {
            taskMapper.clearRemindBefore(task.getId(), userId);
            notificationService.deleteUnreadForTask(userId, task.getId());
        } else if (task.getRemindBeforeMinutes() != null) {
            taskMapper.updateRemindBefore(task.getId(), userId, task.getRemindBeforeMinutes());
            // 改档位保留旧通知：它记的是发送那一刻的剩余时间，不是错误信息
        }
    }

    /**
     * 编辑后的最终态，给提醒校验和落库共用。
     *
     * @param intervalDays 最终区间天数；一次性任务用 0 当哨兵值，
     *                     读它之前先确认 repeat 为 true，别直接拿去做除法
     * @param remindChanged 提醒时间相对旧值有没有变；校验和落库都读这一份，避免两处算岔
     */
    private record FinalState(boolean repeat, int intervalDays, Integer status, boolean remindChanged) {
        boolean done() {
            return Integer.valueOf(Constants.TaskStatus.DONE).equals(status);
        }
    }

    /**
     * 删除当前用户的任务
     *
     * 业务规则：
     *   1. 任务必须存在且属于当前用户
     *   2. 任何状态都能删
     *   3. 高优先级任务要再验一次登录密码：删掉的是对外承诺的留痕，补不回来
     *   4. 低/中优先级只靠二次确认，后端不读密码；传了也忽略
     *
     * 这是防误触，不是防越权：能把优先级改成低再删，真正的越权由登录态和 user_id 拦。
     *
     * @param userId 当前登录用户ID
     * @param id 任务ID
     * @param password 登录密码，只有高优先级任务会用到
     */
    @Override
    public void delete(Long userId, Long id, String password) {
        // 1. 参数校验
        validateUserId(userId);
        if (id == null || id <= 0) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务ID不能为空");
        }

        // 2. 校验任务存在且属于当前用户
        Task exist = getById(userId, id);

        // 3. 高优先级任务要求二次输入密码；低/中即使带了密码也不校验
        Integer priority = exist.getPriority();
        // 老数据 priority 为空时按「中」处理，升级后不会突然要密码
        if (priority != null && priority == Constants.TaskPriority.HIGH) {
            userPasswordVerifier.verify(userId, password);
        }

        // 4. 执行删除
        // 先删完成记录：这张表没建外键，删任务不会级联，漏删就是查不到的孤儿行
        taskCompletionMapper.deleteByTaskId(id, userId);
        int rows = taskMapper.deleteById(id, userId);
        if (rows != 1) {
            log.error("删除任务失败: id={}, userId={}, 影响行数={}", id, userId, rows);
            throw new BusinessException(Constants.ErrorCode.SYSTEM_ERROR, "删除任务失败");
        }

        log.info("删除任务成功: id={}, userId={}, status={}, priority={}",
                id, userId, exist.getStatus(), priority);
    }

    /**
     * 分页查询当前用户的任务列表
     * 
     * @param userId 当前登录用户ID
     * @param pageNum 页码（从1开始）
     * @param pageSize 每页条数
     * @param status 状态筛选（可选）
     * @return 分页结果
     */
    @Override
    @Transactional(readOnly = true)
    public PageResult<TaskView> list(Long userId, int pageNum, int pageSize, Integer status) {
        // 1. 参数校验与默认值
        validateUserId(userId);
        if (pageNum < 1) pageNum = Constants.Page.DEFAULT_PAGE_NUM;
        if (pageSize < 1) pageSize = Constants.Page.DEFAULT_PAGE_SIZE;
        if (pageSize > Constants.Page.MAX_PAGE_SIZE) pageSize = Constants.Page.MAX_PAGE_SIZE;

        // 2. 创建 MyBatis-Plus 分页对象
        Page<Task> page = new Page<>(pageNum, pageSize);

        // 3. 查询（MyBatis-Plus 自动处理分页，SQL 里带 user_id 条件）
        //    分桶需要知道哪些循环任务本期已完成，窗口在 Java 算，SQL 只吃 id 集合
        Buckets buckets = computeBuckets(userId);
        IPage<Task> result = taskMapper.selectPage(page, userId, status, buckets.completedIds());

        // 4. 封装返回
        // 分页元数据统一交给 withTotal 计算：total/totalPages/hasNext/hasPrev 必须同源，
        // 避免 builder 漏算 hasNext/hasPrev 导致前端永远拿不到"下一页"
        PageResult<TaskView> pageResult = PageResult.<TaskView>builder()
                .list(enrich(result.getRecords(), buckets.completedIds(), PeriodCalculator.today()))
                .pageNum((int) result.getCurrent())
                .pageSize((int) result.getSize())
                .build();
        return pageResult.withTotal(result.getTotal());
    }

    /**
     * 给整页任务补周期派生字段
     *
     * 完成状态直接用外面算好的 id 集合，不再为这一页单独查一次：
     * 分桶和列表本来就要算同一份数据，重复查只会让两处口径有机会分叉。
     */
    private List<TaskView> enrich(List<Task> tasks, java.util.Collection<Long> completedIds, LocalDate today) {
        List<TaskView> views = new ArrayList<>(tasks.size());
        for (Task task : tasks) {
            Integer interval = task.getRepeatIntervalDays();
            if (interval == null) {
                boolean done = Integer.valueOf(Constants.TaskStatus.DONE).equals(task.getStatus());
                views.add(buildView(task, null, done));
                continue;
            }
            LocalDate periodStart = PeriodCalculator.periodStart(today, task.getRepeatAnchorDate(), interval);
            boolean completed = periodStart != null && completedIds.contains(task.getId());
            views.add(buildView(task, periodStart, completed));
        }
        return views;
    }

    /**
     * 单条任务的出参：派生字段现算，完成状态单独查一次
     */
    private TaskView viewOf(Task task, LocalDate today) {
        Integer interval = task.getRepeatIntervalDays();
        if (interval == null) {
            boolean done = Integer.valueOf(Constants.TaskStatus.DONE).equals(task.getStatus());
            return buildView(task, null, done);
        }

        LocalDate periodStart = PeriodCalculator.periodStart(today, task.getRepeatAnchorDate(), interval);
        boolean completed = periodStart != null
                && taskCompletionMapper.countByTaskAndPeriod(task.getId(), task.getUserId(), periodStart) > 0;
        return buildView(task, periodStart, completed);
    }

    /**
     * 组装派生字段
     *
     * 一次性任务：periodStartDate / startsAt / nextResetAt 全 null，completedThisPeriod 看 status
     * 循环已开始：给出当前窗口起点和下次重置
     * 循环未开始：periodStartDate 为 null，只给 startsAt（锚点 00:00）
     */
    private TaskView buildView(Task task, LocalDate periodStart, boolean completedThisPeriod) {
        TaskView view = TaskView.of(task);
        Integer interval = task.getRepeatIntervalDays();

        if (interval == null) {
            view.setCompletedThisPeriod(completedThisPeriod);
            return view;
        }

        if (periodStart == null) {
            view.setNotStarted(true);
            view.setStartsAt(task.getRepeatAnchorDate().atStartOfDay());
            view.setCompletedThisPeriod(false);
            return view;
        }

        view.setPeriodStartDate(periodStart);
        view.setNextResetAt(PeriodCalculator.periodEnd(periodStart, interval).atStartOfDay());
        view.setCompletedThisPeriod(completedThisPeriod);
        return view;
    }

    /**
     * 更新当前用户的任务状态
     * 
     * 专门用于状态流转，单独提供接口便于前端调用
     * 一次性任务已完成可传 0 撤销回待办；循环任务传 2 只盖本期完成章。
     * 
     * @param userId 当前登录用户ID
     * @param id 任务ID
     * @param newStatus 新状态
     * @return 更新后的任务
     */
    @Override
    public TaskView updateStatus(Long userId, Long id, Integer newStatus) {
        // 1. 参数校验
        validateUserId(userId);
        if (id == null || id <= 0) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务ID不能为空");
        }
        if (newStatus == null || !Constants.TaskStatus.isValid(newStatus)) {
            throw new BusinessException(Constants.ErrorCode.TASK_STATUS_INVALID, "非法的任务状态: " + newStatus);
        }

        // 2. 查询现有任务（不属于当前用户时会抛 TASK_NOT_FOUND）
        Task exist = requireOwnedTask(userId, id);

        // 3. 循环任务的"完成"不是改状态，而是往当前窗口盖章
        if (newStatus == Constants.TaskStatus.DONE && exist.getRepeatIntervalDays() != null) {
            return completeRepeat(userId, exist);
        }

        // 4. 校验状态流转合法性
        validateStatusTransition(exist.getStatus(), newStatus);

        // 5. 执行更新
        Task updateTask = Task.builder()
                .id(id)
                .userId(userId)  // WHERE 条件，XML 不会更新该列
                .status(newStatus)
                .build();
        
        int rows = taskMapper.updateById(updateTask);
        if (rows != 1) {
            throw new BusinessException(Constants.ErrorCode.SYSTEM_ERROR, "更新任务状态失败");
        }

        // 一次性任务完成：提醒作废，reminded_at 保留（它只表示"曾经发过"）
        if (newStatus == Constants.TaskStatus.DONE) {
            taskMapper.clearRemindAt(id, userId);
        }

        // 6. 返回最新数据
        Task updated = taskMapper.selectById(id, userId);
        log.info("更新任务状态成功: id={}, userId={}, {} -> {}", id, userId, exist.getStatusDesc(), updated.getStatusDesc());
        return viewOf(updated, PeriodCalculator.today());
    }

    /**
     * 循环任务打卡：只写当前窗口的完成记录，不动窗口边界
     *
     * 同一窗口重复提交是幂等的（唯一键冲突直接吞掉）；
     * 打卡前是"进行中"的话收回"待办"，因为这一期的动作已经做完了。
     */
    private TaskView completeRepeat(Long userId, Task exist) {
        int interval = exist.getRepeatIntervalDays();
        LocalDate today = PeriodCalculator.today();
        LocalDate periodStart = PeriodCalculator.periodStart(today, exist.getRepeatAnchorDate(), interval);
        if (periodStart == null) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "周期还没开始，" + exist.getRepeatAnchorDate() + " 才能打卡");
        }

        taskCompletionMapper.insertIgnore(TaskCompletion.builder()
                .taskId(exist.getId())
                .userId(userId)
                .periodStartDate(periodStart)
                .completedAt(LocalDateTime.now(Constants.Period.ZONE))
                .build());

        // 不看影响行数、不看是否新插入：只看最终态，重复提交不该失败
        if (Integer.valueOf(Constants.TaskStatus.DOING).equals(exist.getStatus())) {
            taskMapper.updateById(Task.builder()
                    .id(exist.getId())
                    .userId(userId)
                    .status(Constants.TaskStatus.TODO)
                    .build());
        }

        Task latest = taskMapper.selectById(exist.getId(), userId);
        log.info("周期任务打卡成功: id={}, userId={}, 窗口={}", exist.getId(), userId, periodStart);
        return viewOf(latest, today);
    }

    @Override
    public void undoCompletion(Long userId, Long id, LocalDate periodStartDate) {
        Task exist = requireOwnedTask(userId, id);
        Integer interval = exist.getRepeatIntervalDays();
        if (interval == null) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "一次性任务没有周期记录可撤销");
        }

        LocalDate today = PeriodCalculator.today();
        LocalDate currentStart = PeriodCalculator.periodStart(today, exist.getRepeatAnchorDate(), interval);
        if (currentStart == null) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "周期还没开始，没有记录可撤销");
        }

        // 缺省撤销当前窗口；指定日期是跨窗盖错的自救通道，只能用网格上且不晚于当前窗口的点
        LocalDate target = periodStartDate == null ? currentStart : periodStartDate;
        if (!PeriodCalculator.isOnGrid(target, exist.getRepeatAnchorDate(), interval)) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "日期不在这个任务的周期窗口上: " + target);
        }
        if (target.isAfter(currentStart)) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "只能撤销当前或更早的窗口");
        }

        int rows = taskCompletionMapper.deleteByTaskAndPeriod(userId, id, target);
        // 0 行也算成功：撤销是幂等的，重复点一下不该报错
        log.info("撤销周期打卡: id={}, userId={}, 窗口={}, 删除行数={}", id, userId, target, rows);
    }

    @Override
    @Transactional(readOnly = true)
    public PeriodPreview previewPeriod(LocalDate anchor, int intervalDays) {
        validateRepeatValues(intervalDays, anchor);

        LocalDate today = PeriodCalculator.today();
        LocalDate periodStart = PeriodCalculator.periodStart(today, anchor, intervalDays);
        if (periodStart == null) {
            return PeriodPreview.builder()
                    .notStarted(true)
                    .startsAt(anchor.atStartOfDay())
                    .build();
        }
        return PeriodPreview.builder()
                .periodStartDate(periodStart)
                .nextResetAt(PeriodCalculator.periodEnd(periodStart, intervalDays).atStartOfDay())
                .build();
    }

    /**
     * 获取当前用户的任务统计
     *
     * 和列表分桶共用 computeBuckets：卡片上的数字必须和列表里数出来的一致。
     */
    @Override
    @Transactional(readOnly = true)
    public TaskStatistics getStatusStatistics(Long userId) {
        validateUserId(userId);
        return computeBuckets(userId).statistics();
    }

    /**
     * 一次算出分桶需要的全部数据
     *
     * 列表和统计都调它：窗口在 Java 算，SQL 只吃 id 集合，
     * 保证「列表里已完成的条数」和「统计卡的 doneTotal」永远一致。
     */
    private Buckets computeBuckets(Long userId) {
        LocalDate today = PeriodCalculator.today();
        LocalDateTime now = LocalDateTime.now(clock);

        List<Task> repeatTasks = taskMapper.selectRepeatTasks(userId);

        Map<Long, LocalDate> windowByTask = new HashMap<>();
        List<Long> repeatIds = new ArrayList<>();
        List<LocalDate> distinctPeriods = new ArrayList<>();
        for (Task t : repeatTasks) {
            LocalDate ps = PeriodCalculator.periodStart(today, t.getRepeatAnchorDate(), t.getRepeatIntervalDays());
            windowByTask.put(t.getId(), ps);
            if (ps != null) {
                repeatIds.add(t.getId());
                if (!distinctPeriods.contains(ps)) {
                    distinctPeriods.add(ps);
                }
            }
        }

        Set<Long> completedIds = new HashSet<>();
        if (!repeatIds.isEmpty() && !distinctPeriods.isEmpty()) {
            List<TaskCompletion> rows = taskCompletionMapper
                    .selectCompletedInPeriods(userId, repeatIds, distinctPeriods);
            for (TaskCompletion row : rows) {
                LocalDate ps = windowByTask.get(row.getTaskId());
                // 必须按 taskId + periodStart 配对：两个 IN 是叉积，
                // 任务 A 的历史窗口可能正好等于任务 B 的当前窗口
                if (ps != null && ps.equals(row.getPeriodStartDate())) {
                    completedIds.add(row.getTaskId());
                }
            }
        }

        // 一次性：按 status 分组，循环任务的 status 不参与
        int oneOffTodo = 0;
        int oneOffDoing = 0;
        int oneOffDone = 0;
        for (TaskMapper.StatusCount row : taskMapper.countOneOffByStatus(userId)) {
            int count = row.getCount() == null ? 0 : row.getCount().intValue();
            if (Integer.valueOf(Constants.TaskStatus.TODO).equals(row.getStatus())) {
                oneOffTodo += count;
            } else if (Integer.valueOf(Constants.TaskStatus.DOING).equals(row.getStatus())) {
                oneOffDoing += count;
            } else if (Integer.valueOf(Constants.TaskStatus.DONE).equals(row.getStatus())) {
                oneOffDone += count;
            }
        }

        // 循环：未开始进待办；本期完成进已完成；其余按 status 分待办/进行中
        int repeatTodo = 0;
        int repeatDoing = 0;
        int repeatDone = 0;
        LocalDateTime heartbeat = null;
        for (Task t : repeatTasks) {
            LocalDate ps = windowByTask.get(t.getId());
            if (ps == null) {
                repeatTodo++;
                // 未开始的单任务 nextResetAt 是 null，心跳得用锚点，否则锚点到达时前端不会刷新
                heartbeat = earlier(heartbeat, t.getRepeatAnchorDate().atStartOfDay(), now);
                continue;
            }
            if (completedIds.contains(t.getId())) {
                repeatDone++;
            } else if (Integer.valueOf(Constants.TaskStatus.DOING).equals(t.getStatus())) {
                repeatDoing++;
            } else {
                repeatTodo++;
            }
            heartbeat = earlier(heartbeat,
                    PeriodCalculator.periodEnd(ps, t.getRepeatIntervalDays()).atStartOfDay(), now);
        }

        int todo = oneOffTodo + repeatTodo;
        int doing = oneOffDoing + repeatDoing;
        int doneTotal = oneOffDone + repeatDone;
        int total = todo + doing + doneTotal;
        double rate = total == 0 ? 0.0 : Math.round(doneTotal * 10000.0 / total) / 10000.0;

        TaskStatistics statistics = TaskStatistics.builder()
                .todo(todo)
                .doing(doing)
                .doneTotal(doneTotal)
                .oneOffDone(oneOffDone)
                .repeatDoneThisPeriod(repeatDone)
                .completionRate(rate)
                .nextResetAt(heartbeat)
                .build();

        return new Buckets(new ArrayList<>(completedIds), statistics);
    }

    /**
     * 取更早且仍在未来的那个时间点
     *
     * 心跳只关心「下一次窗口切换」，已经过去的时间点没有可比性。
     */
    private LocalDateTime earlier(LocalDateTime current, LocalDateTime candidate, LocalDateTime now) {
        if (candidate == null || !candidate.isAfter(now)) {
            return current;
        }
        return current == null || candidate.isBefore(current) ? candidate : current;
    }

    /**
     * 分桶结果
     *
     * @param completedIds 本期已完成的循环任务 id，分页 SQL 和列表派生字段都用它
     * @param statistics   统计卡数据
     */
    private record Buckets(List<Long> completedIds, TaskStatistics statistics) {
    }

    /**
     * 校验当前登录用户 ID
     *
     * 正常请求由 JwtAuthFilter 写入，走到这里为 null 说明过滤器白名单或调用链有问题，
     * 属于代码缺陷而不是用户输入错误，所以按参数错误挡住，绝不放行成"查全表"。
     */
    private void validateUserId(Long userId) {
        if (userId == null || userId <= 0) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "当前用户信息缺失");
        }
    }

    /**
     * 创建任务参数校验
     * 
     * @param task 任务对象
     * @throws BusinessException 校验失败
     */
    private void validateTaskForCreate(Task task) {
        if (task == null) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务对象不能为空");
        }
        if (task.getTitle() == null || task.getTitle().trim().isEmpty()) {
            throw new BusinessException(Constants.ErrorCode.TASK_TITLE_EMPTY, "任务标题不能为空");
        }
        if (task.getTitle().length() > 100) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务标题长度不能超过100字符");
        }
        if (task.getDescription() != null && task.getDescription().length() > 500) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务描述长度不能超过500字符");
        }
        if (task.getStatus() != null && !Constants.TaskStatus.isValid(task.getStatus())) {
            throw new BusinessException(Constants.ErrorCode.TASK_STATUS_INVALID, "非法的初始状态: " + task.getStatus());
        }
        if (task.getPriority() != null && (task.getPriority() < 0 || task.getPriority() > 2)) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "优先级必须在 0-2 之间");
        }
    }

    /**
     * 创建时的周期参数校验
     *
     * 两个字段必须成对出现：只给天数不知道从哪天起算，只给日期不知道多长，
     * 都算不出来，别让库里出现半套配置。
     */
    private void validateRepeatForCreate(Task task) {
        boolean hasInterval = task.getRepeatIntervalDays() != null;
        boolean hasAnchor = task.getRepeatAnchorDate() != null;
        if (hasInterval != hasAnchor) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "周期起始日和区间天数必须一起给");
        }
        if (hasInterval) {
            validateRepeatValues(task.getRepeatIntervalDays(), task.getRepeatAnchorDate());
        }
    }

    /**
     * 周期参数取值范围
     *
     * @param intervalDays 窗口长度
     * @param anchor       锚点
     */
    private void validateRepeatValues(int intervalDays, LocalDate anchor) {
        if (intervalDays < Constants.Period.MIN_INTERVAL_DAYS
                || intervalDays > Constants.Period.MAX_INTERVAL_DAYS) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "区间天数必须在 1-365 之间");
        }
        if (anchor == null) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "周期起始日不能为空");
        }
        if (anchor.isBefore(Constants.Period.MIN_ANCHOR) || anchor.isAfter(Constants.Period.MAX_ANCHOR)) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR,
                    "周期起始日必须在 2000-01-01 到 2099-12-31 之间");
        }
    }

    /**
     * 创建时的提醒校验
     *
     * 一次性用 remindAt（绝对时间），循环用 remindBeforeMinutes（提前量）。
     * 两者互斥，给错类型直接拒，不能静默忽略。
     */
    private void validateRemindForCreate(Task task) {
        ReminderRules.checkFieldsExclusive(task.getRemindAt(), task.getRemindBeforeMinutes());
        boolean hasRepeat = task.getRepeatIntervalDays() != null;

        if (task.getRemindAt() != null) {
            ReminderRules.checkAbsoluteTarget(hasRepeat, false);
            ReminderRules.checkAbsoluteTime(task.getRemindAt(), LocalDateTime.now(clock));
        }

        if (task.getRemindBeforeMinutes() != null) {
            ReminderRules.checkBeforeTarget(hasRepeat);
            ReminderRules.checkBeforeRange(task.getRemindBeforeMinutes(), task.getRepeatIntervalDays());
        }
    }

    /**
     * 两个时刻是不是同一秒
     *
     * 按解析后的时刻比，不按字符串比：15:00 和 15:00:00 是同一个时间，
     * 不能因为序列化精度不同就判成"改了"，把改标题的请求也卡在 > now 校验上。
     */
    private boolean sameInstant(LocalDateTime a, LocalDateTime b) {
        if (a == null || b == null) {
            return a == null && b == null;
        }
        return a.truncatedTo(ChronoUnit.SECONDS).equals(b.truncatedTo(ChronoUnit.SECONDS));
    }

    /**
     * 更新任务参数校验
     *
     * 字段为 null 表示本次不改（Mapper 动态 SQL 会跳过），传了就必须合法。
     * Controller 的 DTO 注解已经挡住了大部分，这里再兜一层：
     * Service 被直接调用、或者以后换掉 Controller，都不能把脏数据写进库。
     */
    private void validateTaskForUpdate(Task task) {
        if (task.getTitle() != null) {
            if (task.getTitle().trim().isEmpty()) {
                throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务标题不能为空");
            }
            if (task.getTitle().length() > 100) {
                throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务标题长度不能超过100字符");
            }
        }
        if (task.getDescription() != null && task.getDescription().length() > 500) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务描述长度不能超过500字符");
        }
        if (task.getStatus() != null && !Constants.TaskStatus.isValid(task.getStatus())) {
            throw new BusinessException(Constants.ErrorCode.TASK_STATUS_INVALID, "非法的目标状态: " + task.getStatus());
        }
        if (task.getPriority() != null && (task.getPriority() < 0 || task.getPriority() > 2)) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "优先级必须在 0-2 之间");
        }
    }

    /**
     * 状态流转合法性校验
     * 
     * 规则：待办(0) → 进行中(1) → 已完成(2)
     * 允许：已完成撤销回待办；禁止：已完成直接回进行中、跨级跳跃
     * 
     * @param currentStatus 当前状态
     * @param newStatus 目标状态
     * @throws BusinessException 流转非法
     */
    private void validateStatusTransition(int currentStatus, int newStatus) {
        // 相同状态无需流转
        if (currentStatus == newStatus) {
            throw new BusinessException(Constants.ErrorCode.TASK_STATUS_INVALID, "任务已经是该状态: " + Constants.TaskStatus.getDesc(newStatus));
        }

        // 定义合法流转：当前状态 -> 允许的目标状态列表
        boolean valid = switch (currentStatus) {
            case Constants.TaskStatus.TODO -> newStatus == Constants.TaskStatus.DOING;      // 待办只能变进行中
            case Constants.TaskStatus.DOING -> newStatus == Constants.TaskStatus.DONE;      // 进行中只能变已完成
            case Constants.TaskStatus.DONE -> newStatus == Constants.TaskStatus.TODO;       // 允许撤销回待办
            default -> false;
        };

        if (!valid) {
            throw new BusinessException(Constants.ErrorCode.TASK_STATUS_INVALID, 
                    String.format("非法状态流转: %s -> %s", 
                            Constants.TaskStatus.getDesc(currentStatus), 
                            Constants.TaskStatus.getDesc(newStatus)));
        }
    }
}