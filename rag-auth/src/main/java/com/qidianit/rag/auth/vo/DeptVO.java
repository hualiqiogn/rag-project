package com.qidianit.rag.auth.vo;

import lombok.Data;

/**
 * 部门下拉项（新增/编辑用户时选部门用）
 *
 * <p>只给三个字段：前端下拉只需要"能选什么、叫什么、谁负责"，
 * 把整行部门数据丢给前端属于过度暴露。</p>
 *
 * @author 戴着假发的程序员
 */
@Data
public class DeptVO {

    private Long id;

    private Long parentId;

    private String deptName;

    private String leader;
}
