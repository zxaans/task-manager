package com.example.taskmanager.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.taskmanager.common.PageResult;
import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.entity.Task;
import com.example.taskmanager.exception.BusinessException;
import com.example.taskmanager.mapper.TaskMapper;
import com.example.taskmanager.service.TaskService;
import com.example.taskmanager.service.UserPasswordVerifier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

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

    // 删除已完成任务时要再验一次登录密码
    private final UserPasswordVerifier userPasswordVerifier;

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
    public Task create(Long userId, Task task) {
        // 1. 参数校验
        validateUserId(userId);
        validateTaskForCreate(task);

        // 2. 强制归属当前用户：请求体里传的 userId 一律忽略，防止替别人建任务
        task.setUserId(userId);

        // 3. 设置默认值
        // 新任务一律从待办开始，客户端传 status 也不认：
        // 否则可以直接建一条已完成任务，绕过 待办 -> 进行中 -> 已完成 的流转规则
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
        log.info("创建任务成功: id={}, userId={}, title={}", created.getId(), userId, created.getTitle());
        return created;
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
    public Task getById(Long userId, Long id) {
        // 1. 参数校验
        validateUserId(userId);
        if (id == null || id <= 0) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务ID不能为空");
        }

        // 2. 查询数据库（条件里带 userId，别人的任务在这里就查不到）
        Task task = taskMapper.selectById(id, userId);
        if (task == null) {
            log.warn("任务不存在或无权访问: id={}, userId={}", id, userId);
            throw new BusinessException(Constants.ErrorCode.TASK_NOT_FOUND, "任务不存在: " + id);
        }

        log.debug("查询任务成功: id={}, userId={}", id, userId);
        return task;
    }

    /**
     * 更新当前用户的任务
     * 
     * 业务规则：
     *   1. 任务必须存在且属于当前用户
     *   2. 状态若变更，需校验状态流转合法性
     *   3. 仅更新非空字段（动态 SQL）
     *   4. 高优先级降级要验登录密码：解除一道保护，本身得确认
     * 
     * @param userId 当前登录用户ID
     * @param task 任务实体（必须包含 id）
     * @param password 登录密码，仅在高优先级降级时读取
     * @return 更新后的任务实体
     */
    @Override
    public Task update(Long userId, Task task, String password) {
        // 1. 参数校验
        validateUserId(userId);
        if (task == null || task.getId() == null) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务ID不能为空");
        }
        validateTaskForUpdate(task);

        // 2. 校验任务存在且属于当前用户
        Task exist = getById(userId, task.getId());

        // 3. 高优先级降成低/中要验密码，跟删除高优先级任务是同一把锁。
        //    往上升、低中互改、不动优先级（null）都不需要。
        if (task.getPriority() != null
                && task.getPriority() != Constants.TaskPriority.HIGH
                && Integer.valueOf(Constants.TaskPriority.HIGH).equals(exist.getPriority())) {
            userPasswordVerifier.verify(userId, password);
        }

        // 4. 状态变更校验
        if (task.getStatus() != null && !task.getStatus().equals(exist.getStatus())) {
            validateStatusTransition(exist.getStatus(), task.getStatus());
        }

        // 5. 执行更新（userId 仅用于 WHERE，XML 不会更新它）
        task.setUserId(userId);
        int rows = taskMapper.updateById(task);
        if (rows != 1) {
            log.error("更新任务失败: id={}, userId={}, 影响行数={}", task.getId(), userId, rows);
            throw new BusinessException(Constants.ErrorCode.SYSTEM_ERROR, "更新任务失败");
        }

        // 6. 查询最新数据返回
        Task updated = taskMapper.selectById(task.getId(), userId);
        log.info("更新任务成功: id={}, userId={}", task.getId(), userId);
        return updated;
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
    public PageResult<Task> list(Long userId, int pageNum, int pageSize, Integer status) {
        // 1. 参数校验与默认值
        validateUserId(userId);
        if (pageNum < 1) pageNum = Constants.Page.DEFAULT_PAGE_NUM;
        if (pageSize < 1) pageSize = Constants.Page.DEFAULT_PAGE_SIZE;
        if (pageSize > Constants.Page.MAX_PAGE_SIZE) pageSize = Constants.Page.MAX_PAGE_SIZE;

        // 2. 创建 MyBatis-Plus 分页对象
        Page<Task> page = new Page<>(pageNum, pageSize);

        // 3. 查询（MyBatis-Plus 自动处理分页，SQL 里带 user_id 条件）
        IPage<Task> result = taskMapper.selectPage(page, userId, status);

        // 4. 封装返回
        // 分页元数据统一交给 withTotal 计算：total/totalPages/hasNext/hasPrev 必须同源，
        // 避免 builder 漏算 hasNext/hasPrev 导致前端永远拿不到"下一页"
        PageResult<Task> pageResult = PageResult.<Task>builder()
                .list(result.getRecords())
                .pageNum((int) result.getCurrent())
                .pageSize((int) result.getSize())
                .build();
        return pageResult.withTotal(result.getTotal());
    }

    /**
     * 更新当前用户的任务状态
     * 
     * 专门用于状态流转，单独提供接口便于前端调用
     * 
     * @param userId 当前登录用户ID
     * @param id 任务ID
     * @param newStatus 新状态
     * @return 更新后的任务
     */
    @Override
    public Task updateStatus(Long userId, Long id, Integer newStatus) {
        // 1. 参数校验
        validateUserId(userId);
        if (id == null || id <= 0) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务ID不能为空");
        }
        if (newStatus == null || !Constants.TaskStatus.isValid(newStatus)) {
            throw new BusinessException(Constants.ErrorCode.TASK_STATUS_INVALID, "非法的任务状态: " + newStatus);
        }

        // 2. 查询现有任务（不属于当前用户时会抛 TASK_NOT_FOUND）
        Task exist = getById(userId, id);

        // 3. 校验状态流转合法性
        validateStatusTransition(exist.getStatus(), newStatus);

        // 4. 执行更新
        Task updateTask = Task.builder()
                .id(id)
                .userId(userId)  // WHERE 条件，XML 不会更新该列
                .status(newStatus)
                .build();
        
        int rows = taskMapper.updateById(updateTask);
        if (rows != 1) {
            throw new BusinessException(Constants.ErrorCode.SYSTEM_ERROR, "更新任务状态失败");
        }

        // 5. 返回最新数据
        Task updated = taskMapper.selectById(id, userId);
        log.info("更新任务状态成功: id={}, userId={}, {} -> {}", id, userId, exist.getStatusDesc(), updated.getStatusDesc());
        return updated;
    }

    /**
     * 获取当前用户的任务状态统计
     * 
     * @param userId 当前登录用户ID
     * @return 各状态数量列表
     */
    @Override
    @Transactional(readOnly = true)
    public List<TaskMapper.StatusCount> getStatusStatistics(Long userId) {
        validateUserId(userId);
        return taskMapper.countByStatus(userId);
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
     * 禁止：逆向跳跃、跨级跳跃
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
            case Constants.TaskStatus.DONE -> false;                                        // 已完成不可变更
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