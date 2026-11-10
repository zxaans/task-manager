package com.example.taskmanager.util;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 周期窗口计算
 *
 * 设计文档 6.4 那张推演表直接抄成用例：这类纯函数一旦算错，
 * 表现是"打卡打到别的窗口"，从页面上很难看出来，只能靠测试钉住。
 */
class PeriodCalculatorTest {

    @Test
    void weeklyWindowShouldRollOnTheAnchorWeekday() {
        LocalDate anchor = LocalDate.of(2026, 11, 2); // 周一

        assertEquals(LocalDate.of(2026, 11, 2), PeriodCalculator.periodStart(LocalDate.of(2026, 11, 8), anchor, 7));
        assertEquals(LocalDate.of(2026, 11, 9), PeriodCalculator.periodStart(LocalDate.of(2026, 11, 9), anchor, 7));
        assertEquals(LocalDate.of(2026, 11, 9), PeriodCalculator.periodStart(LocalDate.of(2026, 11, 15), anchor, 7));
        assertEquals(LocalDate.of(2026, 11, 16), PeriodCalculator.periodStart(LocalDate.of(2026, 11, 16), anchor, 7));
    }

    @Test
    void tenDayWindowShouldNotAlignWithWeeks() {
        LocalDate anchor = LocalDate.of(2026, 11, 3);
        int n = 10;

        assertEquals(LocalDate.of(2026, 11, 3), PeriodCalculator.periodStart(LocalDate.of(2026, 11, 8), anchor, n));
        assertEquals(LocalDate.of(2026, 11, 3), PeriodCalculator.periodStart(LocalDate.of(2026, 11, 12), anchor, n));
        assertEquals(LocalDate.of(2026, 11, 13), PeriodCalculator.periodStart(LocalDate.of(2026, 11, 13), anchor, n));
        assertEquals(LocalDate.of(2026, 11, 13), PeriodCalculator.periodStart(LocalDate.of(2026, 11, 14), anchor, n));
    }

    @Test
    void threeDayWindowAnchoredBeforeTodayShouldLandOnTheLatestGridPoint() {
        LocalDate anchor = LocalDate.of(2026, 11, 1);

        assertEquals(LocalDate.of(2026, 11, 7), PeriodCalculator.periodStart(LocalDate.of(2026, 11, 8), anchor, 3));
    }

    @Test
    void anchorEqualToTodayShouldStartTheFirstWindow() {
        LocalDate anchor = LocalDate.of(2026, 11, 5);

        assertEquals(anchor, PeriodCalculator.periodStart(anchor, anchor, 4));
    }

    @Test
    void futureAnchorShouldReturnNull() {
        LocalDate anchor = LocalDate.of(2026, 12, 1);

        assertNull(PeriodCalculator.periodStart(LocalDate.of(2026, 11, 8), anchor, 7));
        assertTrue(PeriodCalculator.periodStart(LocalDate.of(2026, 11, 8), anchor, 7) == null);
    }

    @Test
    void periodEndShouldBeStartPlusInterval() {
        assertEquals(LocalDate.of(2026, 11, 9), PeriodCalculator.periodEnd(LocalDate.of(2026, 11, 2), 7));
        assertEquals(LocalDate.of(2026, 11, 13), PeriodCalculator.periodEnd(LocalDate.of(2026, 11, 3), 10));
    }

    @Test
    void gridCheckShouldOnlyAcceptAnchorAlignedDates() {
        LocalDate anchor = LocalDate.of(2026, 11, 3);

        assertTrue(PeriodCalculator.isOnGrid(LocalDate.of(2026, 11, 3), anchor, 10));
        assertTrue(PeriodCalculator.isOnGrid(LocalDate.of(2026, 11, 13), anchor, 10));
        assertFalse(PeriodCalculator.isOnGrid(LocalDate.of(2026, 11, 12), anchor, 10));
        // 锚点之前的日期不在网格上
        assertFalse(PeriodCalculator.isOnGrid(LocalDate.of(2026, 10, 24), anchor, 10));
    }

    @Test
    void intervalOutOfRangeShouldBeRejected() {
        LocalDate anchor = LocalDate.of(2026, 11, 1);
        LocalDate today = LocalDate.of(2026, 11, 8);

        assertThrows(IllegalArgumentException.class, () -> PeriodCalculator.periodStart(today, anchor, 0));
        assertThrows(IllegalArgumentException.class, () -> PeriodCalculator.periodStart(today, anchor, 366));
        assertThrows(IllegalArgumentException.class, () -> PeriodCalculator.periodStart(today, null, 7));
    }
}
