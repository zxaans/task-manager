package com.example.taskmanager;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.taskmanager.entity.Task;
import com.example.taskmanager.dto.TaskStatistics;
import com.example.taskmanager.mapper.TaskMapper;
import com.example.taskmanager.service.TaskService;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import com.example.taskmanager.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.Rollback;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Spring Boot 集成测试基类
 * 
 * @SpringBootTest 启动完整 Spring Boot 上下文
 * @Transactional 测试方法默认回滚，保持数据库干净
 * @Rollback(true) 显式声明回滚（默认就是 true）
 * 
 * 测试原则：
 *   - 每个测试方法独立，不依赖执行顺序
 *   - 测试数据自清理，不污染数据库
 *   - 测试业务逻辑而非框架功能
 */
@SpringBootTest
@Transactional
@Rollback
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=test-only-secret-key-0123456789abcdef")
class TaskManagerApplicationTests {

    /** 测试库里的 admin 用户ID；测试方法都在事务里回滚，不会污染真实数据 */
    private static final Long TEST_USER_ID = 1L;

    @Autowired
    private TaskService taskService;

    @Autowired
    private TaskMapper taskMapper;

    /**
     * 测试创建任务
     */
    @Test
    void testCreateTask() {
        // Given: 准备测试数据
        Task task = Task.builder()
                .title("测试任务")
                .description("这是一个测试任务")
                .priority(1)
                .build();

        // When: 执行创建
        Task created = taskService.create(TEST_USER_ID, task);

        // Then: 验证结果
        assert created != null : "创建结果不应为空";
        assert created.getId() != null : "自增ID应已回填";
        assert "测试任务".equals(created.getTitle()) : "标题应匹配";
        assert created.getStatus() == 0 : "默认状态应为待办(0)";
        
        System.out.println("创建任务成功: " + created);
    }

    /**
     * 测试查询任务
     */
    @Test
    void testGetTaskById() {
        // Given: 先创建一个任务
        Task task = Task.builder()
                .title("查询测试任务")
                .build();
        Task created = taskService.create(TEST_USER_ID, task);

        // When: 根据 ID 查询
        Task found = taskService.getById(TEST_USER_ID, created.getId());

        // Then: 验证结果
        assert found != null : "查询结果不应为空";
        assert created.getId().equals(found.getId()) : "ID应匹配";
        assert created.getTitle().equals(found.getTitle()) : "标题应匹配";
        
        System.out.println("查询任务成功: " + found);
    }

    /**
     * 测试更新任务
     */
    @Test
    void testUpdateTask() {
        // Given: 创建任务
        Task task = Task.builder()
                .title("原标题")
                .description("原描述")
                .build();
        Task created = taskService.create(TEST_USER_ID, task);

        // When: 更新标题和描述
        Task updateTask = Task.builder()
                .id(created.getId())
                .title("新标题")
                .description("新描述")
                .build();
        Task updated = taskService.update(TEST_USER_ID, updateTask, null, false, false, false);

        // Then: 验证更新结果
        assert "新标题".equals(updated.getTitle()) : "标题应已更新";
        assert "新描述".equals(updated.getDescription()) : "描述应已更新";
        assert created.getId().equals(updated.getId()) : "ID不应变化";
        
        System.out.println("更新任务成功: " + updated);
    }

    /**
     * 测试状态流转
     */
    @Test
    void testStatusTransition() {
        // Given: 创建待办任务
        Task task = Task.builder()
                .title("状态流转测试")
                .build();
        Task created = taskService.create(TEST_USER_ID, task);
        assertEquals(0, created.getStatus(), "初始状态应为待办");

        // When: 待办 -> 进行中
        Task doing = taskService.updateStatus(TEST_USER_ID, created.getId(), 1);
        assertEquals(1, doing.getStatus(), "状态应变为进行中");

        // When: 进行中 -> 已完成
        Task done = taskService.updateStatus(TEST_USER_ID, doing.getId(), 2);
        assertEquals(2, done.getStatus(), "状态应变为已完成");

        // Then: 不可逆向跳到进行中
        assertThrows(BusinessException.class,
                () -> taskService.updateStatus(TEST_USER_ID, done.getId(), 1));

        // Then: 允许撤销完成，回到待办
        Task undone = taskService.updateStatus(TEST_USER_ID, done.getId(), 0);
        assertEquals(0, undone.getStatus(), "撤销完成后应回到待办");
    }

    /**
     * 测试删除任务
     */
    @Test
    void testDeleteTask() {
        // Given: 创建任务
        Task task = Task.builder()
                .title("待删除任务")
                .build();
        Task created = taskService.create(TEST_USER_ID, task);

        // When: 删除任务（待办状态不需要密码）
        taskService.delete(TEST_USER_ID, created.getId(), null);

        // Then: 验证已删除
        assertThrows(BusinessException.class,
                () -> taskService.getById(TEST_USER_ID, created.getId()));
    }

    /**
     * 测试分页查询
     */
    @Test
    void testPageQuery() {
        // Given: 创建多个任务
        for (int i = 0; i < 5; i++) {
            Task task = Task.builder()
                    .title("分页测试任务 " + i)
                    .status(i % 3)  // 0,1,2 循环
                    .build();
            taskService.create(TEST_USER_ID, task);
        }

        // When: 分页查询
        var page = taskService.list(TEST_USER_ID, 1, 2, null);

        // Then: 验证分页结果
        assert page.getList().size() == 2 : "每页应为2条";
        assert page.getTotal() >= 5 : "总数应至少为5";
        assert page.getTotalPages() >= 3 : "总页数应至少3页";
        assert page.isHasNext() : "应有下一页";
        assert !page.isHasPrev() : "第一页不应有上一页";
        
        System.out.println("分页查询结果: " + page);
    }

    /**
     * 测试状态统计
     */
    @Test
    void testStatusStatistics() {
        // create 会强制把状态写成待办，状态必须靠 updateStatus 流转；直接传 status 是死参数
        taskService.create(TEST_USER_ID, Task.builder().title("待办1").build());
        taskService.create(TEST_USER_ID, Task.builder().title("待办2").build());
        Task doing = taskService.create(TEST_USER_ID, Task.builder().title("进行中1").build());
        taskService.updateStatus(TEST_USER_ID, doing.getId(), 1);
        Task done = taskService.create(TEST_USER_ID, Task.builder().title("已完成1").build());
        taskService.updateStatus(TEST_USER_ID, done.getId(), 1);
        taskService.updateStatus(TEST_USER_ID, done.getId(), 2);

        // When: 查询统计
        TaskStatistics stats = taskService.getStatusStatistics(TEST_USER_ID);

        // Then: 验证统计结果
        assertNotNull(stats, "统计结果不应为空");
        assertTrue(stats.getTodo() >= 2, "待办数量应至少为2");
        assertTrue(stats.getDoing() >= 1, "进行中数量应至少为1");
        assertTrue(stats.getDoneTotal() >= 1, "已完成数量应至少为1");

        System.out.println("状态统计: " + stats);
    }

    /**
     * 测试 Mapper 直接查询
     */
    @Test
    void testMapperDirect() {
        // Given: 创建任务
        Task task = Task.builder()
                .title("Mapper直接测试")
                .userId(TEST_USER_ID)
                .build();
        taskMapper.insert(task);

        // When: Mapper 直接查询
        Task found = taskMapper.selectById(task.getId(), TEST_USER_ID);

        // Then: 验证
        assert found != null : "Mapper查询结果不应为空";
        assert task.getTitle().equals(found.getTitle()) : "标题应匹配";
        
        // 测试分页查询（MyBatis-Plus 分页）
        IPage<Task> page = new Page<>(1, 10);
        IPage<Task> result = taskMapper.selectPage(page, TEST_USER_ID, null, null);
        assert !result.getRecords().isEmpty() : "分页查询结果不应为空";
        
        // 测试总数查询
        int count = taskMapper.selectCount(TEST_USER_ID, null);
        assert count > 0 : "总数应大于0";
        
        System.out.println("Mapper直接查询测试通过");
    }
}