package com.qidianit.rag.auth.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 部门树节点（管理页用，与下拉用的 {@link DeptVO} 是两个粒度）
 *
 * <p>管理页要看到停用的部门（才能重新启用），下拉只给启用的——
 * 同一张表两个视图，合在一个 VO 里只会让调用方自己过滤，容易漏。
 *
 * @author 戴着假发的程序员
 */
@Data
public class DeptNodeVO {

    private Long id;

    private Long parentId;

    /** 部门名称 */
    private String deptName;

    /** 负责人 */
    private String leader;

    /** 联系电话 */
    private String phone;

    /** 邮箱 */
    private String email;

    /** 显示顺序 */
    private Integer sort;

    /** 状态：0 正常 1 停用 */
    private Integer status;

    /** 子部门（按 sort 升序；叶子为空列表） */
    private List<DeptNodeVO> children = new ArrayList<>();
}
