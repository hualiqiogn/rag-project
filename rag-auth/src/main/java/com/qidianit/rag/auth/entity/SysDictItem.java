package com.qidianit.rag.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 字典项实体（对应 rag_auth.sys_dict_item）
 *
 * <p>注意字段名 {@code isDefault}：MyBatis-Plus 按驼峰转下划线会得到
 * {@code is_default}，正好和建表语句一致，不用额外加 {@code @TableField}。
 * 如果哪天把字段改成 {@code defaultFlag}，列名就成了 {@code default_flag}，
 * 那时要么改表、要么加注解——<b>命名对齐能让映射零配置</b>。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("sys_dict_item")
public class SysDictItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属字典编码（逻辑关联 sys_dict_type.dict_type） */
    private String dictType;

    /** 显示名称，如 男 */
    private String itemLabel;

    /** 实际值，如 1 */
    private String itemValue;

    /** 前端 el-tag 配色：success/info/warning/danger/primary */
    private String tagType;

    private Integer sort;

    /** 0否 1是：是否该类型的默认选中项 */
    private Integer isDefault;

    /** 0正常 1停用 */
    private Integer status;

    private String remark;

    private Integer deleted;

    private Long createBy;

    private LocalDateTime createTime;

    private Long updateBy;

    private LocalDateTime updateTime;
}
