package com.example.taskmanager.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 周期试算结果
 *
 * 只读：不查库、不写库，用来给弹窗实时显示"当前窗口 / 下次重置"。
 * 前端不本地算日期——时区和月末边界交给服务端一处处理。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "周期试算结果")
public class PeriodPreview {

    @Schema(description = "当前窗口起始日；还没到锚点为 null", example = "2026-11-09")
    private LocalDate periodStartDate;

    @Schema(description = "周期开始时间（锚点 00:00）；已开始为 null", example = "2026-12-01T00:00:00")
    private LocalDateTime startsAt;

    @Schema(description = "下次重置时间（下一窗口起点 00:00）；还没开始为 null", example = "2026-11-16T00:00:00")
    private LocalDateTime nextResetAt;

    @Schema(description = "周期还没开始", example = "false")
    private boolean notStarted;
}
