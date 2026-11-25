package com.qidianit.rag.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 字典类型实体（对应 rag_auth.sys_dict_type）
 *
 * <p>{@code dictType} 是这张表的业务主键：代码里引用枚举时写的是它，
 * 不是自增 {@code id}。所以它必须有唯一索引，且创建后不允许修改——
 * 改了等于把引用它的代码全部打断。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("sys_dict_type")
public class SysDictType {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 字典名称，如 用户性别 */
    private String dictName;

    /** 字典编码，如 sys_user_gender */
    private String dictType;

    /** 0正常 1停用 */
    private Integer status;

    private String remark;

    private Integer deleted;

    private Long createBy;

    private LocalDateTime createTime;

    private Long updateBy;

    private LocalDateTime updateTime;
}
