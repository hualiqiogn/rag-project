package com.qidianit.rag.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qidianit.rag.auth.entity.SysDept;
import com.qidianit.rag.auth.vo.DeptVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 部门 Mapper
 *
 * <p>本阶段只需要一个"启用中的部门列表"，SQL 写在
 * {@code resources/mapper/SysDeptMapper.xml}。
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface SysDeptMapper extends BaseMapper<SysDept> {

    /**
     * 启用中的部门（前台用户选部门、列表页显示部门名都用它）
     *
     * <p>按 sort、id 排序，保证下拉框顺序稳定——顺序乱跳的下拉框
     * 会让人以为选错了。
     */
    List<DeptVO> selectEnabled();

    /**
     * 全部未删除部门（含停用，管理树用），按 sort、id 升序
     *
     * @return 平铺列表，树由 Service 组装
     */
    List<SysDept> selectAllDepts();

    /**
     * 统计部门下的未删除用户数（删除/停用前置校验用）
     *
     * @param deptId 部门 ID
     * @return 用户数
     */
    long countUsersByDept(@Param("deptId") Long deptId);

    /**
     * 部门移动后批量修正子孙的祖级路径：
     * 旧前缀（含尾部逗号）整体替换为新前缀，一条 UPDATE 完成
     *
     * @param oldPrefix 旧祖级前缀，如 "0,100,"
     * @param newPrefix 新祖级前缀，如 "0,200,"
     * @param deptId    移动的部门 ID（排除自己）
     */
    void updateChildAncestors(@Param("oldPrefix") String oldPrefix,
                              @Param("newPrefix") String newPrefix,
                              @Param("deptId") Long deptId);
}
