package com.qidianit.rag.api.common;

import java.io.Serializable;
import java.util.Collections;
import java.util.List;

/**
 * 分页结果 —— 跨服务统一的分页返回结构
 *
 * <p>为什么不用 MyBatis-Plus 的 {@code IPage}？因为它是持久层对象，
 * 带着 current/size/orders/optimizeCountSql 等一堆和 HTTP 无关的字段。
 * 跨服务传输应该用"纯数据"结构，别把 ORM 的模型泄露到接口上。
 *
 * @param <T> 列表元素类型
 * @author 戴着假发的程序员
 */
public class PageResult<T> implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 当前页码，从 1 开始 */
    private long pageNum;

    /** 每页条数 */
    private long pageSize;

    /** 总记录数 */
    private long total;

    /** 总页数 */
    private long pages;

    /** 当前页数据 */
    private List<T> records;

    public PageResult() {
    }

    public PageResult(long pageNum, long pageSize, long total, List<T> records) {
        this.pageNum = pageNum;
        this.pageSize = pageSize;
        this.total = total;
        this.pages = pageSize == 0 ? 0 : (total + pageSize - 1) / pageSize;
        this.records = records == null ? Collections.emptyList() : records;
    }

    public static <T> PageResult<T> empty(long pageNum, long pageSize) {
        return new PageResult<>(pageNum, pageSize, 0, Collections.emptyList());
    }

    public long getPageNum() {
        return pageNum;
    }

    public void setPageNum(long pageNum) {
        this.pageNum = pageNum;
    }

    public long getPageSize() {
        return pageSize;
    }

    public void setPageSize(long pageSize) {
        this.pageSize = pageSize;
    }

    public long getTotal() {
        return total;
    }

    public void setTotal(long total) {
        this.total = total;
    }

    public long getPages() {
        return pages;
    }

    public void setPages(long pages) {
        this.pages = pages;
    }

    public List<T> getRecords() {
        return records;
    }

    public void setRecords(List<T> records) {
        this.records = records;
    }
}
