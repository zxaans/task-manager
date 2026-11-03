package com.example.taskmanager.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.taskmanager.common.PageResult;
import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.entity.Task;
import com.example.taskmanager.exception.BusinessException;
import com.example.taskmanager.mapper.TaskMapper;
import com.example.taskmanager.service.TaskService;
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

    /**
     * 创建任务
     * 
     * 业务规则：
     *   1. 标题不能为空
     *   2. 状态默认待办(0)
     *   3. 优先级默认中(1)
     *   4. 创建时间、更新时间由数据库自动填充
     * 
     * @param task 前端传入的任务对象
     * @return 创建后的任务（含自增 ID、时间戳）
     */
    @Override
    public Task create(Task task) {
        // 1. 参数校验
        validateTaskForCreate(task);

        // 2. 设置默认值
        if (task.getStatus() == null) {
            task.setStatus(Constants.TaskStatus.TODO);  // 默认待办
        }
        if (task.getPriority() == null) {
            task.setPriority(1);  // 默认中优先级
        }

        // 3. 执行插入（MyBatis 会将自增 ID 回填到 task 对象）
        int rows = taskMapper.insert(task);
        if (rows != 1) {
            log.error("创建任务失败，影响行数: {}", rows);
            throw new BusinessException(Constants.ErrorCode.SYSTEM_ERROR, "创建任务失败");
        }

        // 4. 查询完整信息返回（包含数据库生成的 create_time、update_time）
        Task created = taskMapper.selectById(task.getId());
        log.info("创建任务成功: id={}, title={}", created.getId(), created.getTitle());
        return created;
    }

    /**
     * 根据 ID 查询任务
     * 
     * @param id 任务ID
     * @return 任务实体
     * @throws BusinessException 任务不存在
     */
    @Override
    @Transactional(readOnly = true)  // 只读事务，优化数据库性能
    public Task getById(Long id) {
        // 1. 参数校验
        if (id == null || id <= 0) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务ID不能为空");
        }

        // 2. 查询数据库
        Task task = taskMapper.selectById(id);
        if (task == null) {
            log.warn("任务不存在: id={}", id);
            throw new BusinessException(Constants.ErrorCode.TASK_NOT_FOUND, "任务不存在: " + id);
        }

        log.debug("查询任务成功: id={}", id);
        return task;
    }

    /**
     * 更新任务
     * 
     * 业务规则：
     *   1. 任务必须存在
     *   2. 状态若变更，需校验状态流转合法性
     *   3. 仅更新非空字段（动态 SQL）
     * 
     * @param task 任务实体（必须包含 id）
     * @return 更新后的任务实体
     */
    @Override
    public Task update(Task task) {
        // 1. 参数校验
        if (task == null || task.getId() == null) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务ID不能为空");
        }

        // 2. 校验任务存在
        Task exist = getById(task.getId());

        // 3. 状态变更校验
        if (task.getStatus() != null && !task.getStatus().equals(exist.getStatus())) {
            validateStatusTransition(exist.getStatus(), task.getStatus());
        }

        // 4. 执行更新
        int rows = taskMapper.updateById(task);
        if (rows != 1) {
            log.error("更新任务失败: id={}, 影响行数={}", task.getId(), rows);
            throw new BusinessException(Constants.ErrorCode.SYSTEM_ERROR, "更新任务失败");
        }

        // 5. 查询最新数据返回
        Task updated = taskMapper.selectById(task.getId());
        log.info("更新任务成功: id={}", task.getId());
        return updated;
    }

    /**
     * 删除任务
     * 
     * 业务规则：
     *   1. 任务必须存在
     *   2. 仅允许删除待办状态任务（防止误删执行中/已完成任务）
     * 
     * @param id 任务ID
     */
    @Override
    public void delete(Long id) {
        // 1. 参数校验
        if (id == null || id <= 0) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务ID不能为空");
        }

        // 2. 校验任务存在
        Task exist = getById(id);

        // 3. 业务规则：仅允许删除待办状态
        if (!exist.canStart()) {
            log.warn("尝试删除非待办任务: id={}, status={}", id, exist.getStatus());
            throw new BusinessException(Constants.ErrorCode.TASK_STATUS_INVALID, 
                    "仅允许删除待办状态任务，当前状态: " + exist.getStatusDesc());
        }

        // 4. 执行删除
        int rows = taskMapper.deleteById(id);
        if (rows != 1) {
            log.error("删除任务失败: id={}, 影响行数={}", id, rows);
            throw new BusinessException(Constants.ErrorCode.SYSTEM_ERROR, "删除任务失败");
        }

        log.info("删除任务成功: id={}", id);
    }

    /**
     * 分页查询任务列表
     * 
     * @param pageNum 页码（从1开始）
     * @param pageSize 每页条数
     * @param status 状态筛选（可选）
     * @return 分页结果
     */
    @Override
    @Transactional(readOnly = true)
    public PageResult<Task> list(int pageNum, int pageSize, Integer status) {
        // 1. 参数校验与默认值
        if (pageNum < 1) pageNum = Constants.Page.DEFAULT_PAGE_NUM;
        if (pageSize < 1) pageSize = Constants.Page.DEFAULT_PAGE_SIZE;
        if (pageSize > Constants.Page.MAX_PAGE_SIZE) pageSize = Constants.Page.MAX_PAGE_SIZE;

        // 2. 创建 MyBatis-Plus 分页对象
        Page<Task> page = new Page<>(pageNum, pageSize);

        // 3. 查询（MyBatis-Plus 自动处理分页）
        IPage<Task> result = taskMapper.selectPage(page, status);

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
     * 更新任务状态
     * 
     * 专门用于状态流转，单独提供接口便于前端调用
     * 
     * @param id 任务ID
     * @param newStatus 新状态
     * @return 更新后的任务
     */
    @Override
    public Task updateStatus(Long id, Integer newStatus) {
        // 1. 参数校验
        if (id == null || id <= 0) {
            throw new BusinessException(Constants.ErrorCode.PARAM_ERROR, "任务ID不能为空");
        }
        if (newStatus == null || !Constants.TaskStatus.isValid(newStatus)) {
            throw new BusinessException(Constants.ErrorCode.TASK_STATUS_INVALID, "非法的任务状态: " + newStatus);
        }

        // 2. 查询现有任务
        Task exist = getById(id);

        // 3. 校验状态流转合法性
        validateStatusTransition(exist.getStatus(), newStatus);

        // 4. 执行更新
        Task updateTask = Task.builder()
                .id(id)
                .status(newStatus)
                .build();
        
        int rows = taskMapper.updateById(updateTask);
        if (rows != 1) {
            throw new BusinessException(Constants.ErrorCode.SYSTEM_ERROR, "更新任务状态失败");
        }

        // 5. 返回最新数据
        Task updated = taskMapper.selectById(id);
        log.info("更新任务状态成功: id={}, {} -> {}", id, exist.getStatusDesc(), updated.getStatusDesc());
        return updated;
    }

    /**
     * 获取任务状态统计
     * 
     * @return 各状态数量列表
     */
    @Override
    @Transactional(readOnly = true)
    public List<TaskMapper.StatusCount> getStatusStatistics() {
        return taskMapper.countByStatus();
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