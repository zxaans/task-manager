package com.example.taskmanager.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 任务实体类
 * 对应数据库表 task
 * 
 * 使用 Lombok 注解自动生成：
 *   @Data: getter/setter/toString/equals/hashCode
 *   @Builder: 建造者模式，链式调用创建对象
 *   @NoArgsConstructor: 无参构造器（MyBatis 反序列化需要）
 *   @AllArgsConstructor: 全参构造器
 * 
 * MyBatis-Plus 注解：
 *   @TableName: 指定表名
 *   @TableId: 指定主键策略
 *   @TableField: 指定字段映射（非主键字段）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("task")  // 映射数据库表名
public class Task {

    /**
     * 任务ID - 主键
     * AUTO 表示数据库自增主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 所属用户 ID
     * 由 Service 从当前登录身份写入，前端传入的值一律被覆盖；
     * 查询、更新、删除都带这个条件，防止越权操作别人的任务
     */
    @TableField("user_id")
    private Long userId;

    /**
     * 任务标题
     * 必填，最大长度 100
     */
    @TableField("title")
    private String title;

    /**
     * 任务描述
     * 选填，最大长度 500
     */
    @TableField("description")
    private String description;

    /**
     * 任务状态
     * 0=待办, 1=进行中, 2=已完成
     * 对应 Constants.TaskStatus 常量
     */
    @TableField("status")
    private Integer status;

    /**
     * 优先级
     * 0=低, 1=中, 2=高
     * 预留扩展字段
     */
    @TableField("priority")
    private Integer priority;

    /**
     * 周期窗口天数：null = 不循环（一次性任务），1-365
     * 1 = 每天，7 = 每周；循环任务的状态只存 0/1，永不写 2，完成记录进 task_completion
     */
    @TableField("repeat_interval_days")
    private Integer repeatIntervalDays;

    /**
     * 周期起始日（锚点）：第一个窗口的第一天
     * 窗口由 anchor + interval 实时算，不存"下一次到期时间"
     */
    @TableField("repeat_anchor_date")
    private java.time.LocalDate repeatAnchorDate;

    /**
     * 提醒时刻；NULL 表示没有提醒
     * 只有一次性任务能设。已发出（remindedAt 非空）后这里不清，
     * 留着给编辑弹窗回显，清空走专用 SQL
     */
    @TableField("remind_at")
    private LocalDateTime remindAt;

    /**
     * 已经发出提醒的时刻；NULL 表示还没发
     * 只表示"发过"，过期作废靠清 remindAt，一列只有一种语义
     */
    @TableField("reminded_at")
    private LocalDateTime remindedAt;

    /**
     * 循环任务在「下次重置前多少分钟」提醒；NULL 表示不提醒
     * 只对循环有效，和 remindAt 互斥；上限 7 天且不能超过任务区间长度
     */
    @TableField("remind_before_minutes")
    private Integer remindBeforeMinutes;

    /**
     * 创建时间
     * 插入时自动填充，不手动设置
     */
    @TableField("create_time")
    private LocalDateTime createTime;

    /**
     * 更新时间
     * 更新时自动填充
     */
    @TableField("update_time")
    private LocalDateTime updateTime;

    /**
     * 获取状态中文描述
     * 方便前端直接展示，不需要知道状态码含义
     * 
     * @return 状态中文描述
     */
    public String getStatusDesc() {
        return com.example.taskmanager.constant.Constants.TaskStatus.getDesc(this.status);
    }

    /**
     * 判断任务是否可开始（待办状态）
     * 
     * @return true=可开始 false=不可开始
     */
    public boolean canStart() {
        return this.status != null && this.status == com.example.taskmanager.constant.Constants.TaskStatus.TODO;
    }

    /**
     * 判断任务是否进行中
     * 
     * @return true=进行中 false=非进行中
     */
    public boolean isDoing() {
        return this.status != null && this.status == com.example.taskmanager.constant.Constants.TaskStatus.DOING;
    }
}