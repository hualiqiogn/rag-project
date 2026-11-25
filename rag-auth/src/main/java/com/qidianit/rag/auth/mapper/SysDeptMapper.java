package com.qidianit.rag.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qidianit.rag.auth.entity.SysDept;
import com.qidianit.rag.auth.vo.DeptVO;
import org.apache.ibatis.annotations.Mapper;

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
}
