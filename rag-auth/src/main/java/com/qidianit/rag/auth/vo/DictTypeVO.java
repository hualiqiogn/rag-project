package com.qidianit.rag.auth.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 字典类型展示对象
 *
 * <p>比实体多一个 {@code itemCount}：列表页要显示"这类字典下有几个选项"，
 * 删类型前也要靠它判断"是否还有字典项"。这个数由 SQL 子查询算出，
 * 不要在 Service 里循环查——那就是典型的 N+1。
 *
 * @author 戴着假发的程序员
 */
@Data
public class DictTypeVO {

    private Long id;

    private String dictName;

    private String dictType;

    private Integer status;

    private String remark;

    /** 该字典下的字典项数量 */
    private Long itemCount;

    private LocalDateTime createTime;
}
