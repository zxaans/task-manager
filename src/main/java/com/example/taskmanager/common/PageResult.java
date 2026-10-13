package com.example.taskmanager.common;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.List;

/**
 * 分页结果通用封装
 * 
 * 所有分页查询统一返回此格式
 * 前端可直接用于表格展示、分页组件
 * 
 * @param <T> 列表元素泛型
 * 
 * 字段说明：
 *   list: 当前页数据列表
 *   pageNum: 当前页码（从1开始）
 *   pageSize: 每页条数
 *   total: 总记录数
 *   totalPages: 总页数
 *   hasNext: 是否有下一页
 *   hasPrev: 是否有上一页
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PageResult<T> {

    /**
     * 当前页数据列表
     * 空列表而非 null，避免前端判空
     */
    private List<T> list;

    /**
     * 当前页码（从1开始）
     */
    private int pageNum;

    /**
     * 每页条数
     */
    private int pageSize;

    /**
     * 总记录数
     */
    private long total;

    /**
     * 总页数
     */
    private int totalPages;

    /**
     * 是否有下一页
     */
    private boolean hasNext;

    /**
     * 是否有上一页
     */
    private boolean hasPrev;

    /**
     * 构建空分页结果（避免 null）
     * 
     * @param <T> 泛型
     * @return 空分页结果
     */
    public static <T> PageResult<T> empty() {
        return PageResult.<T>builder()
                .list(Collections.emptyList())
                .pageNum(1)
                .pageSize(10)
                .total(0)
                .totalPages(0)
                .hasNext(false)
                .hasPrev(false)
                .build();
    }

    /**
     * 手动设置分页元数据（Builder 模式无法自动计算）
     * 
     * @param total 总记录数
     * @return this
     */
    public PageResult<T> withTotal(long total) {
        this.total = total;
        this.totalPages = (int) Math.ceil((double) total / this.pageSize);
        this.hasNext = this.pageNum < this.totalPages;
        this.hasPrev = this.pageNum > 1;
        return this;
    }
}