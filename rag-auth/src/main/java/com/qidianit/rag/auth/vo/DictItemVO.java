package com.qidianit.rag.auth.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 字典项展示对象
 *
 * @author 戴着假发的程序员
 */
@Data
public class DictItemVO {

    private Long id;

    private String dictType;

    private String itemLabel;

    private String itemValue;

    /** el-tag 配色，前端直接绑 :type */
    private String tagType;

    private Integer sort;

    private Integer isDefault;

    private Integer status;

    private String remark;

    private LocalDateTime createTime;
}
