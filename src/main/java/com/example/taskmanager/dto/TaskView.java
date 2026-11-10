package com.example.taskmanager.dto;

import com.example.taskmanager.entity.Task;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.springframework.beans.BeanUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 任务出参
 *
 * 在实体字段之外补一组"派生字段"，前端不用自己算窗口：
 *   periodStartDate     当前窗口起点；一次性任务或还没开始为 null
 *   startsAt            还没开始时给出锚点 00:00
 *   nextResetAt         下一窗口起点 00:00
 *   notStarted          周期还没开始
 *   completedThisPeriod 本窗口有没有完成记录（一次性任务看 status == 2）
 *
 * 这五个字段一律返回、不省略：前端少一层"字段在不在"的判断。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class TaskView extends Task {

    private LocalDate periodStartDate;

    private LocalDateTime startsAt;

    private LocalDateTime nextResetAt;

    private boolean notStarted;

    private boolean completedThisPeriod;

    /**
     * 复制实体字段，派生字段由 Service 按当前时间填
     *
     * @param task 任务实体
     * @return 出参对象
     */
    public static TaskView of(Task task) {
        TaskView view = new TaskView();
        BeanUtils.copyProperties(task, view);
        return view;
    }
}
